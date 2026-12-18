"""Offline unit tests for the LangGraph triage sidecar.

Every test runs without any network access: no ``DEEPSEEK_API_KEY`` is present, and the optional
LLM round is exercised through in-process stubs instead of a real provider. The FastAPI contract is
driven through ``TestClient`` so the request validation, the response projection and the four-node
``graphTrace`` ordering are all covered by the real HTTP schema.
"""

from __future__ import annotations

import sys
from pathlib import Path
from types import SimpleNamespace

import pytest
from fastapi.testclient import TestClient

# ``python -m pytest`` already puts the project root first, but the explicit insert keeps the
# ``app`` package importable when the suite is launched from another working directory.
sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from app import graph as graph_module  # noqa: E402
from app.graph import GRAPH_NODE_ORDER  # noqa: E402
from app.main import app  # noqa: E402

TRIAGE_PATH = "/v1/langchain/triage-graph"

client = TestClient(app)


@pytest.fixture(autouse=True)
def offline_provider(monkeypatch: pytest.MonkeyPatch) -> None:
    """Force the deterministic contract: no provider key is visible to any test by default."""
    monkeypatch.delenv("DEEPSEEK_API_KEY", raising=False)


def triage_payload(**overrides: object) -> dict[str, object]:
    payload: dict[str, object] = {
        "message": "咳嗽三天，早上有痰，伴低热",
        "chiefComplaint": "咳嗽",
        "symptomDescription": "干咳三天，晨起黄痰，夜间加重",
        "medicalHistory": "高血压 5 年",
        "visitPurpose": "门诊就诊",
        "traceId": "trace-sidecar-offline-1",
    }
    payload.update(overrides)
    return payload


def test_health_endpoint_reports_langgraph_engine() -> None:
    response = client.get("/health")

    assert response.status_code == 200
    body = response.json()
    assert body["status"] == "UP"
    assert body["engine"] == "langgraph"
    assert body["llmEnabled"] is False


def test_normal_triage_routes_to_respiratory_department_with_deterministic_mode() -> None:
    response = client.post(TRIAGE_PATH, json=triage_payload())

    assert response.status_code == 200
    body = response.json()
    assert body["engine"] == "langgraph"
    assert body["mode"] == "DETERMINISTIC"
    assert body["recommendedDepartments"][0] == "呼吸内科"
    assert body["riskFlags"] == []
    assert body["followUpQuestions"]
    assert "呼吸内科" in body["summary"]
    assert "红旗症状" in body["summary"]


def test_graph_trace_contains_the_four_nodes_in_pipeline_order() -> None:
    response = client.post(TRIAGE_PATH, json=triage_payload(message="咳嗽伴咽痛两天"))

    assert response.status_code == 200
    trace = response.json()["graphTrace"]

    assert [node["node"] for node in trace] == list(GRAPH_NODE_ORDER)
    assert all(node["status"] == "OK" for node in trace)
    assert all(node["elapsedMs"] >= 0 for node in trace)
    assert trace[0]["detail"].startswith("intent=")
    assert "recommendedDepartments=" in trace[2]["detail"]


def test_red_flag_symptoms_raise_risk_flags_and_escalate_to_emergency() -> None:
    response = client.post(TRIAGE_PATH, json=triage_payload(
        message="突发胸痛伴呼吸困难半小时，出冷汗",
        chiefComplaint="胸痛",
        symptomDescription="胸前区压榨样疼痛，呼吸困难",
        visitPurpose="急诊",
        traceId="trace-sidecar-red-flag-1",
    ))

    assert response.status_code == 200
    body = response.json()
    assert "RED_FLAG:CHEST_PAIN" in body["riskFlags"]
    assert "RED_FLAG:DYSPNEA" in body["riskFlags"]
    assert body["recommendedDepartments"][0] == "急诊科"
    assert "升级急诊" in body["summary"]


def test_history_only_condition_never_outranks_the_chief_complaint() -> None:
    response = client.post(TRIAGE_PATH, json=triage_payload(
        message="腹泻两天，每日三次水样便",
        chiefComplaint="腹泻",
        symptomDescription="水样便，无发热",
        medicalHistory="糖尿病 10 年",
    ))

    assert response.status_code == 200
    body = response.json()
    assert body["recommendedDepartments"][0] == "消化内科"
    assert "内分泌科" in body["recommendedDepartments"]


def test_llm_success_path_marks_mode_llm_and_appends_advice(
        monkeypatch: pytest.MonkeyPatch) -> None:
    class StubLlm:
        def invoke(self, messages: list[tuple[str, str]]) -> SimpleNamespace:
            assert messages[0][0] == "system"
            return SimpleNamespace(content="建议呼吸内科门诊就诊，注意休息并多饮水。")

    monkeypatch.setattr(graph_module, "_llm_client", lambda: StubLlm())

    response = client.post(TRIAGE_PATH, json=triage_payload())

    assert response.status_code == 200
    body = response.json()
    assert body["mode"] == "LLM"
    assert "LLM 补充：建议呼吸内科门诊就诊" in body["summary"]
    assert all(node["status"] == "OK" for node in body["graphTrace"])


def test_llm_failure_degrades_to_deterministic_without_breaking_triage(
        monkeypatch: pytest.MonkeyPatch) -> None:
    class FailingLlm:
        def invoke(self, messages: list[tuple[str, str]]) -> SimpleNamespace:
            raise RuntimeError("provider unreachable")

    monkeypatch.setattr(graph_module, "_llm_client", lambda: FailingLlm())

    response = client.post(TRIAGE_PATH, json=triage_payload())

    assert response.status_code == 200
    body = response.json()
    assert body["mode"] == "DETERMINISTIC"
    assert body["recommendedDepartments"][0] == "呼吸内科"
    assert "LLM 补充" not in body["summary"]
    analyze = next(node for node in body["graphTrace"] if node["node"] == "symptom_analyze")
    assert analyze["status"] == "DEGRADED"
    assert "llmFallback=RuntimeError" in analyze["detail"]


@pytest.mark.parametrize("message", ["", "   ", "咳" * 2001])
def test_invalid_message_is_rejected_with_422(message: str) -> None:
    response = client.post(TRIAGE_PATH, json=triage_payload(message=message))

    assert response.status_code == 422, response.text
    assert response.json()["detail"][0]["loc"][-1] == "message"


def test_missing_message_is_rejected_with_422() -> None:
    persistence = triage_payload()
    persistence.pop("message")

    response = client.post(TRIAGE_PATH, json=persistence)

    assert response.status_code == 422, response.text
    assert response.json()["detail"][0]["type"] == "missing"