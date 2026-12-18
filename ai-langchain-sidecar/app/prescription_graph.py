"""Four-node LangGraph prescription safety orchestration with an optional DeepSeek review.

    collect_context -> ddi_allergy_screen -> dosage_llm_review -> risk_gate -> END

The graph is read-only and stateless: it never receives a ``patientId``, never persists a draft and
calls no internal service. The ai-service keeps owning the actor envelope, the pending action and
the audit record; this sidecar only contributes the deterministic screening result, the optional
LLM review and the four-node trace the Java thin client stores under ``structuredData.langGraphTrace``.

Safety contract:

* The deterministic screen (DDI pairs, allergy cross-reactivity, duplicate therapy, excessive
  quantity / duration) always runs and the ``risk_gate`` node never lowers its verdict - the LLM may
  only enrich the narration.
* ``dosage_llm_review`` has a hard time budget (``PRESCRIPTION_LLM_TIMEOUT_SECONDS``, default 2.8 s),
  enforced with a ``ThreadPoolExecutor`` + ``future.result(timeout=...)`` so a slow provider can
  never make the Java 5000 ms HTTP read timeout fire. A missing key is *not* a failure: it is
  reported as ``llm=not_configured`` with ``status="OK"``; only a configured-but-failing / timed-out
  round degrades the node.
* Empty ``items`` is a valid request: the graph still returns the four unique nodes, ``LOW`` risk
  and at least one general counseling point.
"""

from __future__ import annotations

import os
import time
from concurrent.futures import ThreadPoolExecutor
from typing import Any, TypedDict

from langgraph.graph import END, StateGraph

from .clinical_text import ALLERGY_LABELS, CROSS_REACTIVITY, detect_allergies, drug_categories
from .schemas import (
    EngineMode,
    NodeTrace,
    PrescriptionGraphRequest,
    PrescriptionGraphResponse,
)

PRESCRIPTION_GRAPH_NODE_ORDER: tuple[str, ...] = (
    "collect_context",
    "ddi_allergy_screen",
    "dosage_llm_review",
    "risk_gate",
)

ORCHESTRATION_ENGINE = "langgraph"

#: Hard per-node LLM budget. Deliberately far below the Java 5000 ms sidecar read timeout.
PRESCRIPTION_LLM_TIMEOUT_SECONDS = 2.8
LLM_TIMEOUT_ENV = "PRESCRIPTION_LLM_TIMEOUT_SECONDS"

MAX_DIAGNOSIS_SUMMARY_LENGTH = 2000
MAX_NARRATIVE_LENGTH = 4000
MAX_DRUG_NAME_LENGTH = 200
MAX_COUNSELING_POINTS = 5
MAX_LLM_REVIEW_LENGTH = 300
MAX_COUNSELING_DETAIL_LENGTH = 160

HIGH_QUANTITY_THRESHOLD = 30
LONG_DURATION_THRESHOLD_DAYS = 90

#: High-risk drug pairs: (flag code, first-drug tokens, second-drug tokens, clinical message).
DDI_RULES: tuple[tuple[str, tuple[str, ...], tuple[str, ...], str], ...] = (
    ("DDI:WARFARIN_NSAID",
     ("华法林",),
     ("阿司匹林", "布洛芬", "双氯芬酸", "吲哚美辛", "塞来昔布", "萘普生"),
     "华法林与阿司匹林类 NSAIDs 联用会显著增加消化道及颅内出血风险，建议改用其他抗血小板/镇痛方案并加强 INR 监测"),
    ("DDI:WARFARIN_METRONIDAZOLE",
     ("华法林",),
     ("甲硝唑",),
     "甲硝唑抑制华法林代谢可致 INR 骤升，出血风险高，建议加强 INR 监测并下调华法林剂量"),
    ("DDI:CLOPIDOGREL_PPI",
     ("氯吡格雷",),
     ("奥美拉唑", "埃索美拉唑"),
     "奥美拉唑/埃索美拉唑抑制 CYP2C19 可能削弱氯吡格雷抗血小板作用，建议换用泮托拉唑"),
    ("DDI:CLARITHROMYCIN_STATIN",
     ("克拉霉素",),
     ("辛伐他汀", "洛伐他汀"),
     "克拉霉素抑制 CYP3A4 可升高他汀血药浓度，存在横纹肌溶解风险，建议暂停他汀或换用阿奇霉素"),
    ("DDI:METRONIDAZOLE_CEPHALOSPORIN",
     ("甲硝唑",),
     ("头孢",),
     "甲硝唑与头孢类联用可致双硫仑样反应，用药期间及停药后 7 天内须禁酒"),
)

#: Codes that always force ``riskLevel = HIGH``; kept explicit so the gate never depends on string
#: prefixes alone.
HIGH_RISK_DDI_CODES: frozenset[str] = frozenset(code for code, _a, _b, _msg in DDI_RULES)
MEDIUM_RISK_FLAGS: frozenset[str] = frozenset({"DUPLICATE_THERAPY", "HIGH_QUANTITY"})

LLM_SYSTEM_PROMPT = (
    "你是三甲医院门诊处方安全复核药师。基于给定诊断、过敏史与处方药品清单，"
    "用不超过 120 字中文指出用法用量或监测要点，只作用药提示，不得给出诊断结论，"
    "不得降低任何已检出的过敏或相互作用风险等级。"
)


class PrescriptionGraphState(TypedDict, total=False):
    """Mutable state threaded through the four prescription nodes (no reducers, by design)."""

    diagnosis_summary: str
    doctor_intent: str
    allergy_history: str
    past_medical_history: str
    items: list[dict[str, Any]]
    trace_id: str
    item_count: int
    allergy_findings: dict[str, list[str]]
    risk_flags: list[str]
    ddi_alerts: list[str]
    allergy_alerts: list[str]
    duplicate_alerts: list[str]
    quantity_alerts: list[str]
    llm_review: str
    mode: EngineMode
    risk_level: str
    counseling_points: list[str]
    summary: str
    graph_trace: list[dict[str, Any]]


def _elapsed_ms(started: float) -> int:
    return int((time.perf_counter() - started) * 1000)


def _append_trace(state: PrescriptionGraphState, node: str, status: str, detail: str,
                  started: float) -> list[dict[str, Any]]:
    trace = list(state.get("graph_trace") or [])
    trace.append({
        "node": node,
        "status": status,
        "detail": detail,
        "elapsedMs": _elapsed_ms(started),
    })
    return trace


def _clean(value: str | None, limit: int) -> str:
    if not value:
        return ""
    return value.strip()[:limit]


def _truncate(value: str, limit: int) -> str:
    return value if len(value) <= limit else value[:limit] + "…"


def _llm_timeout_budget() -> float:
    """Resolve the per-node budget; a malformed override falls back to the safe default."""
    raw = (os.getenv(LLM_TIMEOUT_ENV) or "").strip()
    if raw:
        try:
            value = float(raw)
        except ValueError:
            value = 0.0
        if 0 < value <= 30:
            return value
    return PRESCRIPTION_LLM_TIMEOUT_SECONDS


def _llm_client() -> Any | None:
    """Build the optional DeepSeek client, capped by the node budget; ``None`` when not configured."""
    from .sidecar_llm import build_deepseek_llm

    return build_deepseek_llm(timeout_seconds=_llm_timeout_budget())


def _invoke_with_budget(llm: Any, messages: list[tuple[str, str]], budget: float) -> Any:
    """Call the provider under a hard timeout: the worker thread is never awaited on timeout."""
    executor = ThreadPoolExecutor(max_workers=1, thread_name_prefix="prescription-llm")
    try:
        future = executor.submit(llm.invoke, messages)
        return future.result(timeout=budget)
    finally:
        executor.shutdown(wait=False)


# --------------------------------------------------------------------------- matching helpers


def _item_text(item: dict[str, Any]) -> str:
    return " ".join(part for part in (
        str(item.get("drugName") or ""),
        str(item.get("genericName") or ""),
    ) if part)


def _item_name(item: dict[str, Any]) -> str:
    return str(item.get("drugName") or "").strip() or "(未命名药品)"


def _find_ddi_pair(items: list[dict[str, Any]], tokens_a: tuple[str, ...],
                   tokens_b: tuple[str, ...]) -> tuple[int, int] | None:
    texts = [_item_text(item) for item in items]
    for index_a, text_a in enumerate(texts):
        if not any(token in text_a for token in tokens_a):
            continue
        for index_b, text_b in enumerate(texts):
            if index_a == index_b:
                continue
            if any(token in text_b for token in tokens_b):
                return index_a, index_b
    return None


def _identity_keys(item: dict[str, Any]) -> set[str]:
    keys: set[str] = set()
    drug_name = str(item.get("drugName") or "").strip().lower()
    if drug_name:
        keys.add(drug_name)
    generic_name = str(item.get("genericName") or "").strip().lower()
    if generic_name:
        keys.add(generic_name)
    return keys


# --------------------------------------------------------------------------- nodes


def collect_context(state: PrescriptionGraphState) -> PrescriptionGraphState:
    started = time.perf_counter()
    items = [dict(item) for item in (state.get("items") or [])]
    diagnosis_summary = _clean(state.get("diagnosis_summary"), MAX_DIAGNOSIS_SUMMARY_LENGTH)
    detail = (f"items={len(items)}"
              + f"; diagnosis={_truncate(diagnosis_summary, 40) or '(empty)'}"
              + f"; drugs={','.join(_item_name(item) for item in items) or '(none)'}")
    return {
        "items": items,
        "item_count": len(items),
        "diagnosis_summary": diagnosis_summary,
        "doctor_intent": _clean(state.get("doctor_intent"), MAX_NARRATIVE_LENGTH),
        "allergy_history": _clean(state.get("allergy_history"), MAX_NARRATIVE_LENGTH),
        "past_medical_history": _clean(state.get("past_medical_history"), MAX_NARRATIVE_LENGTH),
        "graph_trace": _append_trace(state, "collect_context", "OK", detail, started),
    }


def ddi_allergy_screen(state: PrescriptionGraphState) -> PrescriptionGraphState:
    started = time.perf_counter()
    items = list(state.get("items") or [])

    # --- deterministic DDI screen (matches on drugName **and** genericName) ---------------------------------
    risk_flags: list[str] = []
    ddi_alerts: list[str] = []
    for code, tokens_a, tokens_b, message in DDI_RULES:
        pair = _find_ddi_pair(items, tokens_a, tokens_b)
        if pair is None:
            continue
        name_a = _item_name(items[pair[0]])
        name_b = _item_name(items[pair[1]])
        risk_flags.append(code)
        ddi_alerts.append(f"{code}:{name_a} + {name_b}：{message}")

    # --- allergy cross-reactivity screen -------------------------------------------------------------------
    allergy_findings = detect_allergies(state.get("allergy_history"))
    allergy_alerts: list[str] = []
    for allergy_category, keywords in allergy_findings.items():
        cross_categories = CROSS_REACTIVITY.get(allergy_category, (allergy_category,))
        for item in items:
            item_categories = drug_categories(_item_text(item))
            overlap = item_categories.intersection(cross_categories)
            if not overlap:
                continue
            flag = f"ALLERGY:{allergy_category}"
            if flag not in risk_flags:
                risk_flags.append(flag)
            label = ALLERGY_LABELS.get(allergy_category, allergy_category)
            alert = (f"ALLERGY:{allergy_category}:{_item_name(item)}：患者过敏史检出"
                     f"「{_truncate('、'.join(keywords), 40)}」（{label}），本次处方含"
                     f"{'、'.join(sorted(overlap))} 同类/交叉过敏风险药物，建议禁用并更换方案")
            if alert not in allergy_alerts:
                allergy_alerts.append(alert)

    # --- duplicate therapy screen --------------------------------------------------------------------------
    occurrences: dict[str, list[int]] = {}
    for index, item in enumerate(items):
        for key in _identity_keys(item):
            occurrences.setdefault(key, []).append(index)
    duplicate_alerts: list[str] = []
    duplicate_names: list[str] = []
    for key, indexes in occurrences.items():
        unique_indexes = sorted(set(indexes))
        if len(unique_indexes) < 2:
            continue
        for index in unique_indexes:
            name = _item_name(items[index])
            if name not in duplicate_names:
                duplicate_names.append(name)
        duplicate_alerts.append(
            f"DUPLICATE_THERAPY:{_truncate(key, 60)}：同一通用名/药品在处方中出现 "
            f"{len(unique_indexes)} 次，存在重复用药风险")
    if duplicate_alerts and "DUPLICATE_THERAPY" not in risk_flags:
        risk_flags.append("DUPLICATE_THERAPY")

    # --- excessive quantity / duration screen --------------------------------------------------------------
    quantity_alerts: list[str] = []
    for item in items:
        quantity = item.get("quantity")
        duration_days = item.get("durationDays")
        quantity_hit = isinstance(quantity, int) and quantity > HIGH_QUANTITY_THRESHOLD
        duration_hit = isinstance(duration_days, int) and duration_days > LONG_DURATION_THRESHOLD_DAYS
        if not (quantity_hit or duration_hit):
            continue
        quantity_alerts.append(
            f"HIGH_QUANTITY:{_item_name(item)}：quantity={quantity}; "
            f"durationDays={duration_days}；超过常规单品数量/疗程上限，请复核是否超量")
    if quantity_alerts and "HIGH_QUANTITY" not in risk_flags:
        risk_flags.append("HIGH_QUANTITY")

    detail = (f"ddi={','.join(code for code in risk_flags if code.startswith('DDI:')) or '(none)'}"
              + f"; allergy={','.join(allergy_findings) or '(none)'}"
              + f"; duplicate={'yes' if duplicate_alerts else 'none'}"
              + f"; quantity={'yes' if quantity_alerts else 'none'}"
              + f"; riskFlags={len(risk_flags)}")

    return {
        "allergy_findings": allergy_findings,
        "risk_flags": risk_flags,
        "ddi_alerts": ddi_alerts,
        "allergy_alerts": allergy_alerts,
        "duplicate_alerts": duplicate_alerts,
        "quantity_alerts": quantity_alerts,
        "graph_trace": _append_trace(state, "ddi_allergy_screen", "OK", detail, started),
    }


def _llm_review_payload(state: PrescriptionGraphState) -> list[tuple[str, str]]:
    items = list(state.get("items") or [])
    lines: list[str] = []
    for index, item in enumerate(items, start=1):
        lines.append(
            f"{index}. {_item_name(item)}；通用名={item.get('genericName') or '(未提供)'}；"
            f"用法={item.get('dosage') or '(未提供)'}；频次={item.get('frequency') or '(未提供)'}；"
            f"疗程={item.get('durationDays') if item.get('durationDays') is not None else '(未提供)'}天；"
            f"数量={item.get('quantity') if item.get('quantity') is not None else '(未提供)'}"
        )
    human = "\n".join((
        f"诊断摘要：{state.get('diagnosis_summary') or '(未提供)'}",
        f"医生意图：{state.get('doctor_intent') or '(未提供)'}",
        f"过敏史：{state.get('allergy_history') or '(未提供)'}",
        f"既往史：{state.get('past_medical_history') or '(未提供)'}",
        "处方药品：" + ("\n" + "\n".join(lines) if lines else "（空清单，仅做通用核对提示）"),
        "已检出风险：" + ("、".join(state.get("risk_flags") or []) or "无"),
    ))
    return [("system", LLM_SYSTEM_PROMPT), ("human", human)]


def dosage_llm_review(state: PrescriptionGraphState) -> PrescriptionGraphState:
    started = time.perf_counter()
    mode: EngineMode = "DETERMINISTIC"
    review = ""
    status = "OK"
    detail = "llm=not_configured; mode=DETERMINISTIC"

    try:
        llm = _llm_client()
    except Exception as exc:  # noqa: BLE001 - a factory failure must never break the graph
        llm = None
        status = "DEGRADED"
        detail = f"llmFallback={type(exc).__name__}; mode=DETERMINISTIC"

    if llm is not None:
        budget = _llm_timeout_budget()
        try:
            content = _invoke_with_budget(llm, _llm_review_payload(state), budget)
            review = _truncate(str(getattr(content, "content", "")).strip(), MAX_LLM_REVIEW_LENGTH)
            if review:
                mode = "LLM"
                status = "OK"
                detail = f"llm=deepseek; mode=LLM; reviewLength={len(review)}"
            else:
                status = "OK"
                detail = "llm=empty_response; mode=DETERMINISTIC"
        except Exception as exc:  # noqa: BLE001 - degrade, never fail the prescription request
            status = "DEGRADED"
            detail = f"llmFallback={type(exc).__name__}; mode=DETERMINISTIC"

    return {
        "llm_review": review,
        "mode": mode,
        "graph_trace": _append_trace(state, "dosage_llm_review", status, detail, started),
    }


def _risk_level(risk_flags: list[str]) -> str:
    if not risk_flags:
        return "LOW"
    if any(flag in HIGH_RISK_DDI_CODES or flag.startswith("ALLERGY:") for flag in risk_flags):
        return "HIGH"
    if any(flag in MEDIUM_RISK_FLAGS for flag in risk_flags):
        return "MEDIUM"
    return "LOW"


def _counseling_points(state: PrescriptionGraphState, risk_level: str) -> list[str]:
    points: list[str] = []
    allergy_alerts = list(state.get("allergy_alerts") or [])
    ddi_alerts = list(state.get("ddi_alerts") or [])
    risk_flags = list(state.get("risk_flags") or [])

    for alert in allergy_alerts[:2]:
        points.append("过敏警示：" + _truncate(alert, MAX_COUNSELING_DETAIL_LENGTH))
    for alert in ddi_alerts[:2]:
        points.append("相互作用警示：" + _truncate(alert, MAX_COUNSELING_DETAIL_LENGTH))
    if "DUPLICATE_THERAPY" in risk_flags:
        points.append("重复用药提示：处方存在同通用名/同药品重复条目，请合并同类药品后重新开具。")
    if "HIGH_QUANTITY" in risk_flags:
        points.append("超量提示：单品数量或疗程已超常规上限，请复核是否超量并说明理由。")

    review = (state.get("llm_review") or "").strip()
    if review and len(points) < MAX_COUNSELING_POINTS:
        points.append("AI 复核建议：" + _truncate(review, MAX_COUNSELING_DETAIL_LENGTH))

    if not state.get("items"):
        points.append("当前处方清单为空，请核对诊断结论与拟开药品是否一致后再开具。")
        points.append("开具前请再次复核患者药物与食物过敏史，有过敏史者须禁用相关药物。")
    elif len(points) < MAX_COUNSELING_POINTS:
        points.append("请告知患者严格按医嘱用法用量服用，出现皮疹、呼吸困难、黑便等不适应立即停药就诊。")

    if not points:
        points.append("请核对处方药品、用法用量与诊断是否一致，并复核患者过敏史。")

    if risk_level == "HIGH" and len(points) < MAX_COUNSELING_POINTS:
        points.append("高风险处方：建议开具前与上级医师复核，必要时与患者沟通替代方案。")

    return points[:MAX_COUNSELING_POINTS]


def _summary(state: PrescriptionGraphState, risk_level: str) -> str:
    items = list(state.get("items") or [])
    risk_flags = list(state.get("risk_flags") or [])
    parts = [f"LangGraph 处方安全评估：共 {len(items)} 项药品，风险等级 {risk_level}"]
    if risk_flags:
        parts.append("风险标记：" + "、".join(risk_flags))
    else:
        parts.append("未检出处方安全风险标记")
    if not items:
        parts.append("处方清单为空，本次仅返回通用核对与过敏复核提示")
    allergy_alerts = list(state.get("allergy_alerts") or [])
    if allergy_alerts:
        parts.append(f"过敏冲突 {len(allergy_alerts)} 条")
    ddi_alerts = list(state.get("ddi_alerts") or [])
    if ddi_alerts:
        parts.append(f"相互作用 {len(ddi_alerts)} 条")
    review = (state.get("llm_review") or "").strip()
    if review:
        parts.append("LLM 复核：" + _truncate(review, 120))
    return "；".join(parts) + "。"


def risk_gate(state: PrescriptionGraphState) -> PrescriptionGraphState:
    started = time.perf_counter()
    risk_flags = list(state.get("risk_flags") or [])
    risk_level = _risk_level(risk_flags)
    counseling_points = _counseling_points(state, risk_level)
    summary = _summary(state, risk_level)
    detail = (f"riskLevel={risk_level}"
              + f"; riskFlags={','.join(risk_flags) or '(none)'}"
              + f"; counselingPoints={len(counseling_points)}")
    return {
        "risk_level": risk_level,
        "counseling_points": counseling_points,
        "summary": summary,
        "graph_trace": _append_trace(state, "risk_gate", "OK", detail, started),
    }


# --------------------------------------------------------------------------- graph


def build_prescription_graph() -> Any:
    """Compile the 4-node prescription graph. A function so tests can rebuild it on demand."""
    builder = StateGraph(PrescriptionGraphState)
    builder.add_node("collect_context", collect_context)
    builder.add_node("ddi_allergy_screen", ddi_allergy_screen)
    builder.add_node("dosage_llm_review", dosage_llm_review)
    builder.add_node("risk_gate", risk_gate)
    builder.set_entry_point("collect_context")
    builder.add_edge("collect_context", "ddi_allergy_screen")
    builder.add_edge("ddi_allergy_screen", "dosage_llm_review")
    builder.add_edge("dosage_llm_review", "risk_gate")
    builder.add_edge("risk_gate", END)
    return builder.compile()


PRESCRIPTION_GRAPH = build_prescription_graph()


def run_prescription_graph(request: PrescriptionGraphRequest) -> PrescriptionGraphResponse:
    """Execute the compiled graph and project the final state onto the HTTP response model."""
    final_state: dict[str, Any] = PRESCRIPTION_GRAPH.invoke({
        "diagnosis_summary": request.diagnosisSummary or "",
        "doctor_intent": request.doctorIntent or "",
        "allergy_history": request.allergyHistory or "",
        "past_medical_history": request.pastMedicalHistory or "",
        "items": [item.model_dump() for item in request.items],
        "trace_id": request.traceId or "",
        "graph_trace": [],
    })

    return PrescriptionGraphResponse(
        engine=ORCHESTRATION_ENGINE,
        mode=final_state.get("mode", "DETERMINISTIC"),
        riskLevel=final_state.get("risk_level", "LOW"),
        riskFlags=list(final_state.get("risk_flags") or []),
        ddiAlerts=list(final_state.get("ddi_alerts") or []),
        allergyAlerts=list(final_state.get("allergy_alerts") or []),
        counselingPoints=list(final_state.get("counseling_points") or []),
        summary=final_state.get("summary") or "",
        graphTrace=[NodeTrace(**entry) for entry in final_state.get("graph_trace") or []],
    )
