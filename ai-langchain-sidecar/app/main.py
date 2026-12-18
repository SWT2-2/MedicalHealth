"""FastAPI entrypoint for the optional LangGraph triage and prescription sidecar.

Three routes are exposed:

* ``GET /health`` - liveness probe used by the compose healthcheck.
* ``POST /v1/langchain/triage-graph`` - the four-node LangGraph orchestration consumed by the
  ai-service ``LangChainSidecarClient``.
* ``POST /v1/langchain/prescription-graph`` - the four-node LangGraph prescription safety
  orchestration consumed by the same thin client (T4-2).

The sidecar is internal infrastructure: it is published on the loopback interface only, carries no
authentication of its own (the ai-service holds the ServiceToken boundary) and deliberately does
not expose OpenAPI docs.
"""

from __future__ import annotations

import logging
import os

from fastapi import FastAPI

from .graph import ORCHESTRATION_ENGINE, run_triage_graph
from .prescription_graph import run_prescription_graph
from .schemas import (
    PrescriptionGraphRequest,
    PrescriptionGraphResponse,
    TriageGraphRequest,
    TriageGraphResponse,
)

logger = logging.getLogger("cloudclinic.ai.langchain_sidecar")

app = FastAPI(
    title="CloudClinic LangGraph triage sidecar",
    version="0.1.0",
    description="Read-only LangGraph triage orchestration used by ai-service.",
    docs_url=None,
    redoc_url=None,
    openapi_url=None,
)


@app.get("/health")
def health() -> dict[str, object]:
    """Liveness probe; also reports whether the optional LLM round is configured."""
    return {
        "status": "UP",
        "engine": ORCHESTRATION_ENGINE,
        "llmEnabled": bool((os.getenv("DEEPSEEK_API_KEY") or "").strip()),
    }


@app.post("/v1/langchain/triage-graph", response_model=TriageGraphResponse)
def triage_graph(request: TriageGraphRequest) -> TriageGraphResponse:
    """Run the four-node triage graph and return the projected orchestration result."""
    response = run_triage_graph(request)
    logger.info(
        "langgraph triage completed traceId=%s mode=%s departments=%s riskFlags=%s nodes=%s",
        request.traceId,
        response.mode,
        ",".join(response.recommendedDepartments),
        ",".join(response.riskFlags) or "none",
        ",".join(node.node for node in response.graphTrace),
    )
    return response


@app.post("/v1/langchain/prescription-graph", response_model=PrescriptionGraphResponse)
def prescription_graph(request: PrescriptionGraphRequest) -> PrescriptionGraphResponse:
    """Run the four-node prescription safety graph and return the projected result."""
    response = run_prescription_graph(request)
    logger.info(
        "langgraph prescription completed traceId=%s mode=%s riskLevel=%s items=%s "
        "riskFlags=%s nodes=%s",
        request.traceId,
        response.mode,
        response.riskLevel,
        len(request.items),
        ",".join(response.riskFlags) or "none",
        ",".join(node.node for node in response.graphTrace),
    )
    return response
