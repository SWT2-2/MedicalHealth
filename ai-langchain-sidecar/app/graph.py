"""Four-node LangGraph triage orchestration with optional DeepSeek enrichment.

    collect_intent -> symptom_analyze -> dept_route -> safety_check -> END

The graph is intentionally small and stateless: it performs no persistence and calls no internal
service, so the ai-service keeps owning the actor envelope, the pending action and the audit
record. Each node appends a :class:`~app.schemas.NodeTrace` entry which the Java thin client
persists as ``structuredData.langGraphTrace``.

Degradation contract: when ``DEEPSEEK_API_KEY`` is missing, ``langchain_openai`` is not installed or
the provider round raises, the graph never fails. It falls back to the deterministic clinical
rule set below and reports ``mode = DETERMINISTIC``. Red-flag symptoms always escalate to
``急诊科`` regardless of the mode, because that decision must never depend on a provider.
"""

from __future__ import annotations

import os
import time
from typing import Any, TypedDict

from langgraph.graph import END, StateGraph

from .schemas import EngineMode, NodeTrace, TriageGraphRequest, TriageGraphResponse

GRAPH_NODE_ORDER: tuple[str, ...] = (
    "collect_intent",
    "symptom_analyze",
    "dept_route",
    "safety_check",
)

ORCHESTRATION_ENGINE = "langgraph"
EMERGENCY_DEPARTMENT = "急诊科"
DEFAULT_DEPARTMENT = "全科医学科"

MAX_CHIEF_COMPLAINT_LENGTH = 255
MAX_RECOMMENDED_DEPARTMENTS = 3
MAX_FOLLOW_UP_QUESTIONS = 3
DEFAULT_DEEPSEEK_BASE_URL = "https://api.deepseek.com"
DEFAULT_DEEPSEEK_MODEL = "deepseek-chat"
DEFAULT_LLM_TIMEOUT_SECONDS = 5.0

# Outpatient department routing rules. Order matters: it is the deterministic tie-breaker when two
# departments match the same number of keywords.
DEPARTMENT_KEYWORDS: tuple[tuple[str, tuple[str, ...]], ...] = (
    ("心血管内科", ("心悸", "心慌", "胸痛", "高血压", "血压升高", "心律不齐", "冠心病", "水肿")),
    ("呼吸内科", ("咳嗽", "痰", "气喘", "气促", "发热", "低热", "咽痛", "鼻塞", "流涕", "肺炎",
                  "胸闷", "呼吸困难", "哮喘", "呼吸道")),
    ("消化内科", ("腹痛", "腹泻", "恶心", "呕吐", "反酸", "烧心", "腹胀", "便秘", "便血", "胃痛",
                  "消化不良")),
    ("神经内科", ("头痛", "头晕", "眩晕", "麻木", "肢体无力", "失眠", "偏头痛")),
    ("内分泌科", ("血糖", "糖尿病", "多饮", "多尿", "体重下降", "甲状腺", "肥胖", "血脂")),
    ("皮肤科", ("皮疹", "瘙痒", "红疹", "荨麻疹", "湿疹", "脱发", "皮肤")),
    ("骨科", ("腰痛", "关节痛", "扭伤", "骨折", "颈肩痛", "腰腿痛", "外伤", "骨")),
    ("泌尿外科", ("尿频", "尿急", "尿痛", "血尿", "排尿困难", "结石")),
    ("眼科", ("视物模糊", "眼红", "眼痛", "视力下降", "流泪", "结膜炎")),
    ("耳鼻喉科", ("耳鸣", "听力下降", "鼻出血", "流鼻血", "中耳炎", "声音嘶哑")),
    ("妇产科", ("月经", "妊娠", "怀孕", "白带", "痛经", "产检")),
)

PEDIATRIC_KEYWORDS: tuple[str, ...] = ("儿童", "小儿", "婴儿", "宝宝", "孩子", "小朋友")

# Chinese negation markers. "无发热" / "没有胸痛" / "否认咯血" must never be read as a positive
# finding: the marker is looked up in the two characters that immediately precede the keyword.
NEGATION_MARKERS: tuple[str, ...] = ("无", "不", "没有", "未", "否认", "排除", "非")

# Red-flag rules. A hit always escalates to the emergency department and is reported as a risk
# flag; the LLM may never suppress these.
RED_FLAG_RULES: tuple[tuple[str, tuple[str, ...]], ...] = (
    ("RED_FLAG:CHEST_PAIN", ("胸痛", "胸部压榨", "胸口压", "心前区疼痛")),
    ("RED_FLAG:DYSPNEA", ("呼吸困难", "喘不上气", "窒息", "口唇发紫")),
    ("RED_FLAG:CONSCIOUSNESS", ("意识模糊", "昏迷", "神志不清", "抽搐", "晕厥", "休克")),
    ("RED_FLAG:MAJOR_BLEEDING", ("大出血", "呕血", "咯血", "持续便血")),
    ("RED_FLAG:SEVERE_HEADACHE", ("剧烈头痛", "头痛欲裂", "颈项强直")),
    ("RED_FLAG:SELF_HARM", ("自杀", "自伤", "轻生")),
    ("RED_FLAG:HIGH_FEVER", ("高热", "持续发热", "39.5", "超过39度")),
)

LLM_SYSTEM_PROMPT = (
    "你是三甲医院门诊导诊助手。基于患者主诉给出不超过 60 字的中文补充建议，"
    "只做症状归纳与就诊提示，不得给出诊断结论，不得否定急诊升级。"
)


class TriageGraphState(TypedDict, total=False):
    """Mutable state threaded through the four nodes."""

    message: str
    chief_complaint: str
    symptom_description: str
    medical_history: str
    visit_purpose: str
    trace_id: str
    intent: str
    symptom_keywords: list[str]
    recommended_departments: list[str]
    risk_flags: list[str]
    follow_up_questions: list[str]
    llm_advice: str
    summary: str
    mode: EngineMode
    graph_trace: list[dict[str, Any]]


def _elapsed_ms(started: float) -> int:
    return int((time.perf_counter() - started) * 1000)


def _append_trace(state: TriageGraphState, node: str, status: str, detail: str,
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
    if value is None:
        return ""
    return value.strip()[:limit]


def _truncate(value: str, limit: int) -> str:
    return value if len(value) <= limit else value[:limit]


def _intent_from_message(message: str) -> str:
    lowered = message.lower()
    if any(keyword in message for keyword in ("挂号", "预约", "排班", "医生")):
        return "REGISTRATION_INTENT"
    if any(keyword in message for keyword in ("报告", "化验", "复查", "结果")):
        return "RESULT_REVIEW_INTENT"
    if any(keyword in message for keyword in ("用药", "吃药", "剂量", "副作用")):
        return "MEDICATION_INTENT"
    if "体检" in message or "check" in lowered:
        return "HEALTH_CHECK_INTENT"
    return "SYMPTOM_CONSULTATION_INTENT"


def _combined_patient_text(state: TriageGraphState) -> str:
    parts = (
        state.get("message"),
        state.get("chief_complaint"),
        state.get("symptom_description"),
        state.get("medical_history"),
        state.get("visit_purpose"),
    )
    return " ".join(part.strip() for part in parts if part and part.strip())


def _positive_hits(text: str, keyword: str) -> int:
    """Count non-negated occurrences of ``keyword`` so negated findings never score."""
    hits = 0
    start = 0
    while True:
        index = text.find(keyword, start)
        if index < 0:
            return hits
        window = text[max(0, index - 2):index]
        if not any(marker in window for marker in NEGATION_MARKERS):
            hits += 1
        start = index + len(keyword)


def _match_keywords(text: str) -> list[str]:
    """Return every clinical keyword present in the text, in rule-definition order."""
    matched: list[str] = []
    for _department, keywords in DEPARTMENT_KEYWORDS:
        for keyword in keywords:
            if _positive_hits(text, keyword) and keyword not in matched:
                matched.append(keyword)
    for keyword in PEDIATRIC_KEYWORDS:
        if _positive_hits(text, keyword) and keyword not in matched:
            matched.append(keyword)
    return matched


def _match_red_flags(text: str) -> list[str]:
    flags: list[str] = []
    for flag, keywords in RED_FLAG_RULES:
        if any(_positive_hits(text, keyword) for keyword in keywords):
            flags.append(flag)
    return flags


def _llm_client() -> Any | None:
    """Build the optional DeepSeek client; never called unless an API key is configured."""
    api_key = (os.getenv("DEEPSEEK_API_KEY") or "").strip()
    if not api_key:
        return None
    try:
        from langchain_openai import ChatOpenAI
    except ImportError:  # pragma: no cover - only when the optional package is missing
        return None
    extra_body: dict[str, Any] | None = None
    thinking_env = (os.getenv("DEEPSEEK_THINKING_ENABLED") or "").strip().lower()
    if thinking_env in ("false", "0", "off", "disabled"):
        extra_body = {"thinking": {"type": "disabled"}}
    elif thinking_env in ("true", "1", "on", "enabled"):
        extra_body = {"thinking": {"type": "enabled"}}
    kwargs: dict[str, Any] = {
        "model": os.getenv("DEEPSEEK_MODEL", DEFAULT_DEEPSEEK_MODEL),
        "api_key": api_key,
        "base_url": os.getenv("DEEPSEEK_BASE_URL", DEFAULT_DEEPSEEK_BASE_URL),
        "temperature": 0.0,
        "timeout": float(os.getenv("DEEPSEEK_TIMEOUT_SECONDS", str(DEFAULT_LLM_TIMEOUT_SECONDS))),
        "max_retries": 0,
    }
    if extra_body is not None:
        kwargs["extra_body"] = extra_body
    return ChatOpenAI(**kwargs)


def _llm_advice(llm: Any, text: str, keywords: list[str]) -> str:
    content = llm.invoke([
        ("system", LLM_SYSTEM_PROMPT),
        ("human", "患者描述：" + text + "\n已识别症状关键词：" + "、".join(keywords or ["未识别"])),
    ])
    return _truncate(str(getattr(content, "content", "")).strip(), 200)


# --------------------------------------------------------------------------- nodes


def collect_intent(state: TriageGraphState) -> TriageGraphState:
    started = time.perf_counter()
    message = _clean(state.get("message"), 2000)
    chief_complaint = _clean(state.get("chief_complaint"), MAX_CHIEF_COMPLAINT_LENGTH)
    if not chief_complaint:
        chief_complaint = _truncate(message, MAX_CHIEF_COMPLAINT_LENGTH)
    intent = _clean(state.get("visit_purpose"), 255) or _intent_from_message(message)
    return {
        "message": message,
        "chief_complaint": chief_complaint,
        "symptom_description": _clean(state.get("symptom_description"), 4000),
        "medical_history": _clean(state.get("medical_history"), 4000),
        "visit_purpose": _clean(state.get("visit_purpose"), 255),
        "intent": intent,
        "graph_trace": _append_trace(
            state, "collect_intent", "OK",
            f"intent={intent}; chiefComplaint={chief_complaint or '(empty)'}", started),
    }


def symptom_analyze(state: TriageGraphState) -> TriageGraphState:
    started = time.perf_counter()
    text = _combined_patient_text(state)
    keywords = _match_keywords(text)
    mode: EngineMode = "DETERMINISTIC"
    advice = ""
    status = "OK"
    detail = f"symptomKeywords={','.join(keywords) or '(none)'}; mode=DETERMINISTIC"

    llm = _llm_client()
    if llm is not None:
        try:
            advice = _llm_advice(llm, text, keywords)
            if advice:
                mode = "LLM"
                detail = f"symptomKeywords={','.join(keywords) or '(none)'}; mode=LLM"
        except Exception as exc:  # noqa: BLE001 - a provider failure must never break triage
            status = "DEGRADED"
            detail = (f"symptomKeywords={','.join(keywords) or '(none)'}; "
                      f"llmFallback={type(exc).__name__}; mode=DETERMINISTIC")

    return {
        "symptom_keywords": keywords,
        "llm_advice": advice,
        "mode": mode,
        "graph_trace": _append_trace(state, "symptom_analyze", status, detail, started),
    }


def dept_route(state: TriageGraphState) -> TriageGraphState:
    started = time.perf_counter()
    # Chief complaint / present illness decide the primary department; the past medical history only
    # adds a secondary hint, so a chronic condition can never outrank the current symptom.
    chief_text = " ".join(part for part in (
        state.get("message"),
        state.get("chief_complaint"),
        state.get("symptom_description"),
        state.get("visit_purpose"),
    ) if part)
    history_text = state.get("medical_history") or ""

    scored: list[tuple[int, int, str]] = []
    for index, (department, keywords) in enumerate(DEPARTMENT_KEYWORDS):
        chief_hits = sum(1 for keyword in keywords if _positive_hits(chief_text, keyword))
        history_hits = sum(1 for keyword in keywords if _positive_hits(history_text, keyword))
        score = 2 * chief_hits + history_hits
        if score:
            scored.append((-score, index, department))
    scored.sort()
    departments = [department for _neg_score, _index, department in scored[:MAX_RECOMMENDED_DEPARTMENTS]]

    if any(keyword in chief_text for keyword in PEDIATRIC_KEYWORDS) and "儿科" not in departments:
        departments = ["儿科"] + departments

    if not departments:
        departments = [DEFAULT_DEPARTMENT]

    return {
        "recommended_departments": departments,
        "graph_trace": _append_trace(
            state, "dept_route", "OK",
            "recommendedDepartments=" + ",".join(departments), started),
    }


def safety_check(state: TriageGraphState) -> TriageGraphState:
    started = time.perf_counter()
    text = _combined_patient_text(state)
    risk_flags = _match_red_flags(text)
    departments = list(state.get("recommended_departments") or [DEFAULT_DEPARTMENT])

    if risk_flags and departments and departments[0] != EMERGENCY_DEPARTMENT:
        departments = [EMERGENCY_DEPARTMENT] + [name for name in departments if name != EMERGENCY_DEPARTMENT]
    elif risk_flags and not departments:
        departments = [EMERGENCY_DEPARTMENT]

    follow_up_questions = _follow_up_questions(text)
    summary = _summary(state, departments, risk_flags)
    # A detected red flag is a successful safety decision, not a degraded node: the node status
    # only drops to DEGRADED when the optional LLM round failed (see symptom_analyze).
    status = "OK"
    detail = ("riskFlags=" + (",".join(risk_flags) if risk_flags else "none")
              + "; recommendedDepartments=" + ",".join(departments))

    return {
        "risk_flags": risk_flags,
        "recommended_departments": departments,
        "follow_up_questions": follow_up_questions,
        "summary": summary,
        "graph_trace": _append_trace(state, "safety_check", status, detail, started),
    }


def _follow_up_questions(text: str) -> list[str]:
    questions: list[str] = []
    if not any(token in text for token in ("天", "周", "小时", "月", "持续")):
        questions.append("症状从什么时候开始、已经持续多久了？")
    if not any(token in text for token in ("发热", "体温", "呼吸困难", "胸闷")):
        questions.append("是否伴有发热、胸闷或呼吸困难？")
    if not any(token in text for token in ("过敏", "allergy")):
        questions.append("是否有药物或食物过敏史？")
    if not questions:
        questions.append("是否还有其他症状或正在服用的药物需要补充？")
    return questions[:MAX_FOLLOW_UP_QUESTIONS]


def _summary(state: TriageGraphState, departments: list[str], risk_flags: list[str]) -> str:
    chief_complaint = state.get("chief_complaint") or state.get("message") or "未提供明确主诉"
    parts = [f"LangGraph 导诊评估：患者主诉「{_truncate(chief_complaint, 60)}」，"
             f"建议首诊 {departments[0] if departments else DEFAULT_DEPARTMENT}"]
    if len(departments) > 1:
        parts.append("备选科室：" + "、".join(departments[1:]))
    if risk_flags:
        parts.append("检出红旗症状（" + "、".join(flag.split(":", 1)[1] for flag in risk_flags)
                     + "），已升级急诊处置，请立即人工复核")
    else:
        parts.append("未检出红旗症状，可按门诊流程就诊")
    advice = (state.get("llm_advice") or "").strip()
    if advice:
        parts.append("LLM 补充：" + advice)
    return "；".join(parts) + "。"


# --------------------------------------------------------------------------- graph


def build_triage_graph() -> Any:
    """Compile the 4-node state graph. Kept as a function so tests can rebuild it on demand."""
    builder = StateGraph(TriageGraphState)
    builder.add_node("collect_intent", collect_intent)
    builder.add_node("symptom_analyze", symptom_analyze)
    builder.add_node("dept_route", dept_route)
    builder.add_node("safety_check", safety_check)
    builder.set_entry_point("collect_intent")
    builder.add_edge("collect_intent", "symptom_analyze")
    builder.add_edge("symptom_analyze", "dept_route")
    builder.add_edge("dept_route", "safety_check")
    builder.add_edge("safety_check", END)
    return builder.compile()


TRIAGE_GRAPH = build_triage_graph()


def run_triage_graph(request: TriageGraphRequest) -> TriageGraphResponse:
    """Execute the compiled graph and project the final state onto the HTTP response model."""
    final_state: dict[str, Any] = TRIAGE_GRAPH.invoke({
        "message": request.message,
        "chief_complaint": request.chiefComplaint or "",
        "symptom_description": request.symptomDescription or "",
        "medical_history": request.medicalHistory or "",
        "visit_purpose": request.visitPurpose or "",
        "trace_id": request.traceId or "",
        "graph_trace": [],
    })

    return TriageGraphResponse(
        engine="langgraph",
        mode=final_state.get("mode", "DETERMINISTIC"),
        recommendedDepartments=list(final_state.get("recommended_departments") or []),
        riskFlags=list(final_state.get("risk_flags") or []),
        followUpQuestions=list(final_state.get("follow_up_questions") or []),
        summary=final_state.get("summary") or "",
        graphTrace=[NodeTrace(**entry) for entry in final_state.get("graph_trace") or []],
    )