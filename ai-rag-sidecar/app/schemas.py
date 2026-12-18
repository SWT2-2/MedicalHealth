"""HTTP contract of the RAG sidecar (mirrors the Java ``RagSidecarClient`` DTOs).

Field names stay camelCase so the Java records deserialize without a naming strategy. Request
validation rejects blank queries and empty citation lists with a 422 before any retrieval work;
business-level misses (unknown herb, variant or section) are raised by the service and mapped to
explicit 4xx responses in :mod:`app.main` rather than surfacing as 500s.
"""

from __future__ import annotations

import re
from typing import Literal

from pydantic import BaseModel, Field, field_validator

RetrievalMode = Literal["BM25_ONLY", "HYBRID_RRF"]
Severity = Literal["CRITICAL", "HIGH", "MEDIUM"]

_SEARCHABLE = re.compile(r"[0-9A-Za-z\u3400-\u4dbf\u4e00-\u9fff]")


class SearchRequest(BaseModel):
    query: str = Field(..., min_length=1, max_length=500)
    sections: list[str] | None = Field(default=None, max_length=20)
    topK: int = Field(default=5, ge=1, le=50)
    herbFilter: list[str] | None = Field(default=None, max_length=50)

    @field_validator("query")
    @classmethod
    def queryMustBeSearchable(cls, value: str) -> str:
        stripped = value.strip()
        if not stripped:
            raise ValueError("query must not be blank")
        if not _SEARCHABLE.search(stripped):
            raise ValueError("query must contain at least one searchable character")
        return stripped


class SearchHit(BaseModel):
    citationId: str
    source: str
    herbName: str
    variant: str | None = None
    part: str
    section: str
    page: int
    snippet: str
    score: float


class SearchResponse(BaseModel):
    retrievalMode: RetrievalMode
    elapsedMs: int
    hits: list[SearchHit] = Field(default_factory=list)


class HerbSectionsRequest(BaseModel):
    herbName: str = Field(..., min_length=1, max_length=100)
    variant: str | None = Field(default=None, max_length=50)
    sections: list[str] | None = Field(default=None, max_length=20)

    @field_validator("herbName")
    @classmethod
    def herbNameMustNotBeBlank(cls, value: str) -> str:
        stripped = value.strip()
        if not stripped:
            raise ValueError("herbName must not be blank")
        return stripped


class SectionItem(BaseModel):
    citationId: str
    source: str
    herbName: str
    variant: str | None = None
    part: str
    section: str
    page: int
    snippet: str


class HerbSectionsResponse(BaseModel):
    herbName: str
    variant: str | None = None
    retrievalMode: RetrievalMode
    elapsedMs: int
    items: list[SectionItem] = Field(default_factory=list)


class CompatibilityRequest(BaseModel):
    herbs: list[str] = Field(default_factory=list, max_length=50)

    @field_validator("herbs")
    @classmethod
    def dropBlankHerbs(cls, value: list[str]) -> list[str]:
        return [herb for herb in value if herb and herb.strip()]


class CompatibilityPair(BaseModel):
    herbA: str
    herbB: str
    severity: Severity
    citationId: str
    source: str
    section: str
    page: int
    snippet: str


class CompatibilityResponse(BaseModel):
    retrievalMode: RetrievalMode
    elapsedMs: int
    pairs: list[CompatibilityPair] = Field(default_factory=list)


class VerifyCitationsRequest(BaseModel):
    citationIds: list[str] = Field(..., min_length=1, max_length=100)
    recalledIds: list[str] = Field(default_factory=list, max_length=500)

    @field_validator("citationIds", "recalledIds")
    @classmethod
    def stripIds(cls, value: list[str]) -> list[str]:
        return [item.strip() for item in value]


class VerifyCitationsResponse(BaseModel):
    validIds: list[str] = Field(default_factory=list)
    invalidIds: list[str] = Field(default_factory=list)
    allValid: bool = False


class HealthResponse(BaseModel):
    status: Literal["UP"] = "UP"
    retrievalMode: RetrievalMode
    corpusVersion: str
    herbCount: int
    sectionCount: int
    bgeLoaded: bool
