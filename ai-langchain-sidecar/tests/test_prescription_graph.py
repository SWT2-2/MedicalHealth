"""Offline unit tests for the LangGraph prescription safety sidecar.

Every test runs without any network access: no ``DEEPSEEK_API_KEY`` is present, and the optional LLM
review round is exercised through in-process stubs instead of a real provider. The FastAPI contract
is driven through ``TestClient`` so request validation, response projection and the four-node
``graphTrace`` ordering are all covered by the real HTTP schema.
"""

from __future__ import annotations

import sys
import time
from pathlib import Path
from types import SimpleNamespace

import pytest
from fastapi.testclient import TestClient

# ``python -m pytest`` already puts the project root first, but the explicit insert keeps the
# ``app`` package importable when the suite is launched from another working directory.
sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from app import prescription_graph as prescription_graph_module  # noqa: E402
from app.clinical_text import detect_allergies  # noqa: E402
from app.main import app  # noqa: E402
from app.prescription_graph import PRESCRIPTION_GRAPH_NODE_ORDER  # noqa: E402

PRESCRIPTION_PATH = "/v1/langchain/prescription-graph"

client = TestClient(app)


@pytest.fixture(autouse=True)
def offline_provider(monkeypatch: pytest.MonkeyPatch) -> None:
    """Force the deterministic contract: no provider key and no budget override by default."""
    monkeypatch.delenv("DEEPSEEK_API_KEY", raising=False)
    monkeypatch.delenv("PRESCRIPTION_LLM_TIMEOUT_SECONDS", raising=False)


def item(drug_name: str, **overrides: object) -> dict[str, object]:
    payload: dict[str, object] = {"drugName": drug_name}
    payload.update(overrides)
    return payload


def prescription_payload(**overrides: object) -> dict[str, object]:
    payload: dict[str, object] = {
        "diagnosisSummary": "急性上呼吸道感染",
        "doctorIntent": "对症治疗，观察疗效",
        "allergyHistory": "无药物过敏史",
        "pastMedicalHistory": "高血压 5 年",
        "items": [item("阿莫西林胶囊", genericName="阿莫西林", dosage="0.5g",
                        frequency="每日三次", durationDays=5, quantity=15)],
        "traceId": "trace-prescription-offline-1",
    }
    payload.update(overrides)
    return payload


def trace_of(body: dict[str, object], node_name: str) -> dict[str, object]:
    return next(node for node in body["graphTrace"] if node["node"] == node_name)


def test_health_endpoint_still_reports_langgraph_engine() -> None:
    response = client.get("/health")

    assert response.status_code == 200
    body = response.json()
    assert body["status"] == "UP"
    assert body["engine"] == "langgraph"
    assert body["llmEnabled"] is False


def test_deterministic_low_risk_prescription_review_without_api_key() -> None:
    response = client.post(PRESCRIPTION_PATH, json=prescription_payload())

    assert response.status_code == 200
    body = response.json()
    assert body["engine"] == "langgraph"
    assert body["mode"] == "DETERMINISTIC"
    assert body["riskLevel"] == "LOW"
    assert body["riskFlags"] == []
    assert body["ddiAlerts"] == []
    assert body["allergyAlerts"] == []
    assert 1 <= len(body["counselingPoints"]) <= 5
    assert "风险等级 LOW" in body["summary"]

    trace = body["graphTrace"]
    assert [node["node"] for node in trace] == list(PRESCRIPTION_GRAPH_NODE_ORDER)
    assert all(node["status"] == "OK" for node in trace)
    assert all(node["elapsedMs"] >= 0 for node in trace)
    assert trace[0]["detail"].startswith("items=1")
    review = trace_of(body, "dosage_llm_review")
    assert review["detail"] == "llm=not_configured; mode=DETERMINISTIC"
    assert "riskLevel=LOW" in trace_of(body, "risk_gate")["detail"]


def test_empty_items_still_returns_four_nodes_and_general_counseling() -> None:
    response = client.post(PRESCRIPTION_PATH, json=prescription_payload(
        items=[],
        diagnosisSummary="",
        allergyHistory="",
    ))

    assert response.status_code == 200
    body = response.json()
    assert body["riskLevel"] == "LOW"
    assert 1 <= len(body["counselingPoints"]) <= 5
    assert any("为空" in point for point in body["counselingPoints"])
    assert "处方清单为空" in body["summary"]
    assert [node["node"] for node in body["graphTrace"]] == list(PRESCRIPTION_GRAPH_NODE_ORDER)
    assert trace_of(body, "collect_context")["detail"].startswith("items=0")


def test_high_risk_ddi_pair_is_blocked_with_high_risk_level() -> None:
    response = client.post(PRESCRIPTION_PATH, json=prescription_payload(
        allergyHistory="无药物过敏史",
        items=[
            item("华法林钠片", genericName="华法林", dosage="2.5mg", frequency="每日一次",
                 durationDays=30, quantity=30),
            item("拜阿司匹林肠溶片", genericName="阿司匹林", dosage="100mg", frequency="每日一次",
                 durationDays=30, quantity=30),
        ],
    ))

    assert response.status_code == 200
    body = response.json()
    assert body["riskLevel"] == "HIGH"
    assert "DDI:WARFARIN_NSAID" in body["riskFlags"]
    assert body["ddiAlerts"]
    assert "华法林" in body["ddiAlerts"][0]
    assert 1 <= len(body["counselingPoints"]) <= 5
    assert "DDI:WARFARIN_NSAID" in trace_of(body, "ddi_allergy_screen")["detail"]


def test_penicillin_allergy_conflict_with_amoxicillin_triggers_allergy_alert() -> None:
    response = client.post(PRESCRIPTION_PATH, json=prescription_payload(
        allergyHistory="青霉素过敏",
    ))

    assert response.status_code == 200
    body = response.json()
    assert body["riskLevel"] == "HIGH"
    assert "ALLERGY:PENICILLIN" in body["riskFlags"]
    assert body["allergyAlerts"]
    assert "阿莫西林" in body["allergyAlerts"][0]
    assert any("过敏" in point for point in body["counselingPoints"])


@pytest.mark.parametrize(
    ("allergy_history", "expect_positive"),
    [
        # Uncertainty / double negation -> clinically conservative POSITIVE.
        ("不排除青霉素过敏", True),
        ("未排除青霉素过敏", True),
        ("不能排除青霉素过敏", True),
        ("疑似青霉素过敏", True),
        ("可能青霉素过敏", True),
        ("待排青霉素过敏", True),
        # Explicit negation -> NEGATIVE.
        ("无药物过敏史", False),
        ("否认有青霉素过敏", False),
        ("无青霉素过敏", False),
        ("未见青霉素过敏", False),
        ("未发现青霉素过敏", False),
        ("没有青霉素过敏", False),
        ("青霉素不过敏", False),
        # Cross-clause mixed writing: the negation must not leak into the next clause.
        ("无食物过敏，青霉素过敏", True),
    ],
)
def test_chinese_clinical_negation_boundaries(allergy_history: str,
                                              expect_positive: bool) -> None:
    response = client.post(PRESCRIPTION_PATH, json=prescription_payload(
        allergyHistory=allergy_history,
    ))

    assert response.status_code == 200
    body = response.json()
    has_alert = "ALLERGY:PENICILLIN" in body["riskFlags"]
    assert has_alert is expect_positive, body["riskFlags"]
    assert (body["riskLevel"] == "HIGH") is expect_positive
    assert bool(body["allergyAlerts"]) is expect_positive


def test_clinical_text_parser_reports_only_positive_categories() -> None:
    assert detect_allergies("无药物过敏史") == {}
    assert detect_allergies("无食物过敏，青霉素过敏") == {"PENICILLIN": ["青霉素"]}
    assert detect_allergies("不排除青霉素过敏") == {"PENICILLIN": ["青霉素"]}
    assert detect_allergies("青霉素、磺胺过敏") == {
        "PENICILLIN": ["青霉素"],
        "SULFONAMIDE": ["磺胺"],
    }
    assert detect_allergies(None) == {}


def test_duplicate_therapy_and_high_quantity_is_medium_risk() -> None:
    response = client.post(PRESCRIPTION_PATH, json=prescription_payload(
        allergyHistory="无药物过敏史",
        items=[
            item("阿莫西林胶囊", genericName="阿莫西林", dosage="0.5g", frequency="每日三次",
                 durationDays=30, quantity=10000),
            item("阿莫西林胶囊", genericName="阿莫西林", dosage="0.5g", frequency="每日三次",
                 durationDays=30, quantity=20),
        ],
    ))

    assert response.status_code == 200
    body = response.json()
    assert body["riskLevel"] == "MEDIUM"
    assert "DUPLICATE_THERAPY" in body["riskFlags"]
    assert "HIGH_QUANTITY" in body["riskFlags"]
    screen = trace_of(body, "ddi_allergy_screen")
    assert "duplicate=yes" in screen["detail"]
    assert "quantity=yes" in screen["detail"]
    assert any("超量" in point or "重复用药" in point for point in body["counselingPoints"])


def test_slow_llm_degrades_within_hard_timeout_budget(monkeypatch: pytest.MonkeyPatch) -> None:
    class SlowLlm:
        def invoke(self, messages: list[tuple[str, str]]) -> SimpleNamespace:
            time.sleep(4.0)
            return SimpleNamespace(content="迟到的复核建议")

    monkeypatch.setattr(prescription_graph_module, "_llm_client", lambda: SlowLlm())

    started = time.perf_counter()
    response = client.post(PRESCRIPTION_PATH, json=prescription_payload())
    elapsed = time.perf_counter() - started

    assert response.status_code == 200
    assert elapsed < 3.5, f"prescription graph took {elapsed:.2f}s, budget not enforced"
    body = response.json()
    assert body["mode"] == "DETERMINISTIC"
    assert body["riskLevel"] == "LOW"
    review = trace_of(body, "dosage_llm_review")
    assert review["status"] == "DEGRADED"
    assert "llmFallback=TimeoutError" in review["detail"]


def test_failing_llm_degrades_to_deterministic_without_breaking_the_request(
        monkeypatch: pytest.MonkeyPatch) -> None:
    class FailingLlm:
        def invoke(self, messages: list[tuple[str, str]]) -> SimpleNamespace:
            raise RuntimeError("provider unreachable")

    monkeypatch.setattr(prescription_graph_module, "_llm_client", lambda: FailingLlm())

    response = client.post(PRESCRIPTION_PATH, json=prescription_payload())

    assert response.status_code == 200
    body = response.json()
    assert body["mode"] == "DETERMINISTIC"
    review = trace_of(body, "dosage_llm_review")
    assert review["status"] == "DEGRADED"
    assert "llmFallback=RuntimeError" in review["detail"]


def test_llm_success_marks_mode_llm_and_keeps_deterministic_risk_floor(
        monkeypatch: pytest.MonkeyPatch) -> None:
    class StubLlm:
        def invoke(self, messages: list[tuple[str, str]]) -> SimpleNamespace:
            assert messages[0][0] == "system"
            assert "华法林" in messages[1][1]
            return SimpleNamespace(content="建议餐后服用并观察皮疹。")

    monkeypatch.setattr(prescription_graph_module, "_llm_client", lambda: StubLlm())

    response = client.post(PRESCRIPTION_PATH, json=prescription_payload(
        items=[
            item("华法林钠片", genericName="华法林", dosage="2.5mg", durationDays=30, quantity=30),
            item("拜阿司匹林肠溶片", genericName="阿司匹林", dosage="100mg",
                 durationDays=30, quantity=30),
        ],
    ))

    assert response.status_code == 200
    body = response.json()
    assert body["mode"] == "LLM"
    review = trace_of(body, "dosage_llm_review")
    assert review["status"] == "OK"
    assert "mode=LLM" in review["detail"]
    # The LLM may never lower a deterministic DDI verdict.
    assert body["riskLevel"] == "HIGH"
    assert "DDI:WARFARIN_NSAID" in body["riskFlags"]
    assert "LLM 复核：建议餐后服用" in body["summary"]
    assert any("AI 复核建议" in point for point in body["counselingPoints"])


@pytest.mark.parametrize("quantity", [0, 10001])
def test_out_of_range_quantity_is_rejected_with_422(quantity: int) -> None:
    response = client.post(PRESCRIPTION_PATH, json=prescription_payload(
        items=[item("阿莫西林胶囊", quantity=quantity)],
    ))

    assert response.status_code == 422, response.text
    assert response.json()["detail"][0]["loc"][-1] == "quantity"


@pytest.mark.parametrize("duration_days", [0, 3651])
def test_out_of_range_duration_days_is_rejected_with_422(duration_days: int) -> None:
    response = client.post(PRESCRIPTION_PATH, json=prescription_payload(
        items=[item("阿莫西林胶囊", durationDays=duration_days)],
    ))

    assert response.status_code == 422, response.text
    assert response.json()["detail"][0]["loc"][-1] == "durationDays"


@pytest.mark.parametrize("drug_name", ["", "   ", "药" * 201])
def test_invalid_drug_name_is_rejected_with_422(drug_name: str) -> None:
    response = client.post(PRESCRIPTION_PATH, json=prescription_payload(
        items=[item(drug_name, quantity=10)],
    ))

    assert response.status_code == 422, response.text
    assert response.json()["detail"][0]["loc"][-1] == "drugName"


def test_missing_drug_name_is_rejected_with_422() -> None:
    payload = prescription_payload(items=[{"quantity": 10, "dosage": "0.5g"}])

    response = client.post(PRESCRIPTION_PATH, json=payload)

    assert response.status_code == 422, response.text
    assert response.json()["detail"][0]["type"] == "missing"
    assert response.json()["detail"][0]["loc"][-1] == "drugName"


def test_more_than_fifty_items_is_rejected_with_422() -> None:
    response = client.post(PRESCRIPTION_PATH, json=prescription_payload(
        items=[item(f"测试药品{index}", quantity=1) for index in range(51)],
    ))

    assert response.status_code == 422, response.text
    assert response.json()["detail"][0]["loc"][-1] == "items"


def test_overlong_diagnosis_summary_is_rejected_with_422() -> None:
    response = client.post(PRESCRIPTION_PATH, json=prescription_payload(
        diagnosisSummary="诊" * 2001,
    ))

    assert response.status_code == 422, response.text
    assert response.json()["detail"][0]["loc"][-1] == "diagnosisSummary"
