"""HTTP contract of the LangGraph sidecars.

The request model is a strict mirror of the conversational fields that the Java
``TriageChatRequest`` exposes to the ai-service triage agent, plus ``traceId`` for end-to-end
request correlation. Server-side concerns that never leave the Java service (session id, actor
envelope, selected schedule id, department id) are deliberately absent: this sidecar is a pure
read-only orchestration step and must stay stateless.

Field lengths match the Bean Validation constraints on ``TriageChatRequest`` so a payload that the
Java gateway accepts can never be rejected here for a length reason.

The prescription contract (``PrescriptionGraphRequest`` / ``PrescriptionGraphResponse``) mirrors the
ai-service ``LangChainPrescriptionRequest`` and honours the Java ``PrescriptionItemRequest`` legal
ranges: ``drugName`` 1..200, ``quantity`` 1..10000 and ``durationDays`` 1..3650. The upper quantity
bound is intentionally the Java maximum so the ``HIGH_QUANTITY`` rule keeps firing over the whole
legal ``31..10000`` range instead of being short-circuited by a 422 validation error.
"""

from __future__ import annotations

from typing import Literal

from pydantic import BaseModel, Field, field_validator

EngineMode = Literal["LLM", "DETERMINISTIC"]
NodeStatus = Literal["OK", "DEGRADED"]


class TriageGraphRequest(BaseModel):
    """Triage turn forwarded by ``LangChainSidecarClient``."""

    message: str = Field(..., min_length=1, max_length=2000)
    chiefComplaint: str | None = Field(default=None, max_length=255)
    symptomDescription: str | None = Field(default=None, max_length=4000)
    medicalHistory: str | None = Field(default=None, max_length=4000)
    visitPurpose: str | None = Field(default=None, max_length=255)
    traceId: str | None = Field(default=None, max_length=128)

    @field_validator("message")
    @classmethod
    def messageMustNotBeBlank(cls, value: str) -> str:
        """Mirror the Java ``@NotBlank`` constraint: whitespace-only messages are rejected."""
        stripped = value.strip()
        if not stripped:
            raise ValueError("message must not be blank")
        return stripped


class NodeTrace(BaseModel):
    """One executed graph node, persisted by the Java side under ``structuredData.langGraphTrace``."""

    node: str
    status: NodeStatus = "OK"
    detail: str = ""
    elapsedMs: int = 0


class TriageGraphResponse(BaseModel):
    engine: Literal["langgraph"] = "langgraph"
    mode: EngineMode = "DETERMINISTIC"
    recommendedDepartments: list[str] = Field(default_factory=list)
    riskFlags: list[str] = Field(default_factory=list)
    followUpQuestions: list[str] = Field(default_factory=list)
    summary: str = ""
    graphTrace: list[NodeTrace] = Field(default_factory=list)


class PrescriptionDraftItemInput(BaseModel):
    """One draft prescription line, aligned with the Java ``PrescriptionItemRequest`` ranges."""

    drugName: str = Field(..., min_length=1, max_length=200)
    genericName: str | None = Field(default=None, max_length=200)
    medicineCode: str | None = Field(default=None, max_length=64)
    dosage: str | None = Field(default=None, max_length=100)
    frequency: str | None = Field(default=None, max_length=100)
    durationDays: int | None = Field(default=None, ge=1, le=3650)
    quantity: int | None = Field(default=None, ge=1, le=10000)

    @field_validator("drugName")
    @classmethod
    def drugNameMustNotBeBlank(cls, value: str) -> str:
        """Mirror the Java ``@NotBlank`` constraint: whitespace-only names are rejected."""
        stripped = value.strip()
        if not stripped:
            raise ValueError("drugName must not be blank")
        return stripped


class PrescriptionGraphRequest(BaseModel):
    """Prescription draft forwarded by the ai-service ``LangChainSidecarClient``.

    The sidecar is read-only and stateless: it never receives ``patientId`` and never persists a
    draft. Every optional field is explicitly defaulted to ``None`` so an omitted field is
    distinguishable from an empty string.
    """

    diagnosisSummary: str | None = Field(default=None, max_length=2000)
    doctorIntent: str | None = Field(default=None, max_length=4000)
    allergyHistory: str | None = Field(default=None, max_length=4000)
    pastMedicalHistory: str | None = Field(default=None, max_length=4000)
    items: list[PrescriptionDraftItemInput] = Field(default_factory=list, max_length=50)
    traceId: str | None = Field(default=None, max_length=128)


class PrescriptionGraphResponse(BaseModel):
    """Result of the four-node prescription graph, persisted under ``structuredData`` by Java."""

    engine: Literal["langgraph"] = "langgraph"
    mode: EngineMode = "DETERMINISTIC"
    riskLevel: Literal["LOW", "MEDIUM", "HIGH"] = "LOW"
    riskFlags: list[str] = Field(default_factory=list)
    ddiAlerts: list[str] = Field(default_factory=list)
    allergyAlerts: list[str] = Field(default_factory=list)
    counselingPoints: list[str] = Field(default_factory=list, min_length=1, max_length=5)
    summary: str = ""
    graphTrace: list[NodeTrace] = Field(default_factory=list)
