"""FastAPI entrypoint for the read-only Traditional Chinese Medicine RAG sidecar.

Five routes are exposed on port 8121:

* ``GET /health`` - liveness plus the loaded corpus counters and retrieval mode.
* ``POST /v1/rag/search`` - BM25 (or BGE/RRF hybrid) section retrieval.
* ``POST /v1/rag/herb-sections`` - exact monograph / processed-variant / section lookup.
* ``POST /v1/rag/compatibility-evidence`` - deduplicated pairing evidence from 注意/禁忌 sections.
* ``POST /v1/rag/verify-citations`` - recall-scoped citation-id verification.

The sidecar is internal infrastructure: it carries no authentication of its own (the Java
ai-service owns the ServiceToken boundary), never writes to the corpus and deliberately exposes
no OpenAPI docs. OpenAPI is disabled so the route set stays exactly the five documented endpoints.
"""

from __future__ import annotations

import logging
import os
from pathlib import Path

from fastapi import FastAPI, Request
from fastapi.responses import JSONResponse

from .corpus import CorpusStore
from .retrieval import RetrievalEngine
from .schemas import (
    CompatibilityRequest,
    CompatibilityResponse,
    HealthResponse,
    HerbSectionsRequest,
    HerbSectionsResponse,
    SearchRequest,
    SearchResponse,
    VerifyCitationsRequest,
    VerifyCitationsResponse,
)
from .service import RagError, RagService

logger = logging.getLogger("cloudclinic.ai.rag_sidecar")


def _build_service() -> RagService:
    """Load the immutable corpus once per process and build the retrieval index."""
    data_dir = Path(
        os.getenv("RAG_DATA_DIR")
        or (Path(__file__).resolve().parent.parent / "data")
    )
    store = CorpusStore(
        corpus_dir=data_dir / "corpus",
        mapping_path=data_dir / "tcm_catalog_mapping.json",
    )
    engine = RetrievalEngine(store, os.getenv("RAG_BGE_MODEL_PATH"))
    return RagService(store, engine)


service: RagService = _build_service()

app = FastAPI(
    title="CloudClinic TCM Pharmacopoeia RAG sidecar",
    version="0.1.0",
    description="Read-only Pharmacopoeia 2025 retrieval used by the ai-service.",
    docs_url=None,
    redoc_url=None,
    openapi_url=None,
)
app.state.rag_service = service


@app.exception_handler(RagError)
async def rag_error_handler(_request: Request, exc: RagError) -> JSONResponse:
    """Map business misses to explicit 4xx responses instead of leaking a 500."""
    return JSONResponse(status_code=exc.status_code, content={"detail": str(exc)})


@app.get("/health", response_model=HealthResponse)
def health() -> dict[str, object]:
    return service.health()


@app.post("/v1/rag/search", response_model=SearchResponse)
def search(request: SearchRequest) -> SearchResponse:
    response = service.search(request)
    logger.info(
        "rag search mode=%s hits=%d elapsedMs=%d query=%r",
        response.retrievalMode,
        len(response.hits),
        response.elapsedMs,
        request.query,
    )
    return response


@app.post("/v1/rag/herb-sections", response_model=HerbSectionsResponse)
def herb_sections(request: HerbSectionsRequest) -> HerbSectionsResponse:
    response = service.herb_sections(request)
    logger.info(
        "rag herb-sections herb=%s variant=%s items=%d",
        response.herbName,
        response.variant,
        len(response.items),
    )
    return response


@app.post("/v1/rag/compatibility-evidence", response_model=CompatibilityResponse)
def compatibility_evidence(request: CompatibilityRequest) -> CompatibilityResponse:
    response = service.compatibility(request)
    logger.info(
        "rag compatibility herbs=%d pairs=%d",
        len(request.herbs),
        len(response.pairs),
    )
    return response


@app.post("/v1/rag/verify-citations", response_model=VerifyCitationsResponse)
def verify_citations(request: VerifyCitationsRequest) -> VerifyCitationsResponse:
    response = service.verify_citations(request)
    logger.info(
        "rag verify-citations requested=%d valid=%d invalid=%d allValid=%s",
        len(request.citationIds),
        len(response.validIds),
        len(response.invalidIds),
        response.allValid,
    )
    return response
