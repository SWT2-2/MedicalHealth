"""HTTP contract of the LangGraph triage sidecar.

The request model is a strict mirror of the conversational fields that the Java
``TriageChatRequest`` exposes to the ai-service triage agent, plus ``traceId`` for end-to-end
request correlation. Server-side concerns that never leave the Java service (session id, actor
envelope, selected schedule id, department id) are deliberately absent: this sidecar is a pure
read-only orchestration step and must stay stateless.

Field lengths match the Bean Validation constraints on ``TriageChatRequest`` so a payload that the
Java gateway accepts can never be rejected here for a length reason.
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