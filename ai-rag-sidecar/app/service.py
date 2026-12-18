"""Business layer behind the five REST endpoints.

The service owns the citation-id contract: every hit/evidence carries the corpus ``chunk_id`` so
the Java side can recall it and later ask ``/v1/rag/verify-citations`` to reject hallucinated ids.
Compatibility evidence is derived only from the Pharmacopoeia ``注意``/``禁忌`` sections, and each
unordered herb pair is emitted at most once even though both monographs may name each other.
"""

from __future__ import annotations

import logging
import time

from .corpus import (
    SOURCE,
    CorpusStore,
    HerbResolution,
    Section,
    normalize_name,
    normalize_section,
)
from .retrieval import RetrievalEngine
from .schemas import (
    CompatibilityPair,
    CompatibilityRequest,
    CompatibilityResponse,
    HerbSectionsRequest,
    HerbSectionsResponse,
    SearchHit,
    SearchRequest,
    SearchResponse,
    SectionItem,
    VerifyCitationsRequest,
    VerifyCitationsResponse,
)

logger = logging.getLogger(__name__)

_SNIPPET_LIMIT = 500


class RagError(Exception):
    """Base class for safe, client-facing 4xx failures."""

    status_code = 400


class HerbNotFoundError(RagError):
    status_code = 404


class VariantNotFoundError(RagError):
    status_code = 404


class SectionNotFoundError(RagError):
    status_code = 422


_ACONITE = frozenset({"川乌", "草乌", "附子"})
_ACONITE_OPPOSED = frozenset(
    {
        "半夏",
        "法半夏",
        "姜半夏",
        "清半夏",
        "川贝母",
        "浙贝母",
        "平贝母",
        "伊贝母",
        "湖北贝母",
        "土贝母",
        "瓜蒌",
        "瓜蒌子",
        "瓜蒌皮",
        "炒瓜蒌子",
        "天花粉",
        "白蔹",
        "白及",
    }
)
_GLYCYRRHIZA = frozenset({"甘草"})
_GLYCYRRHIZA_OPPOSED = frozenset({"甘遂", "大戟", "海藻", "芫花"})
_VERATRUM = frozenset({"藜芦"})
_VERATRUM_OPPOSED = frozenset(
    {"人参", "沙参", "丹参", "玄参", "细辛", "芍药", "赤芍", "白芍"}
)


def _snippet(text: str, limit: int = _SNIPPET_LIMIT) -> str:
    cleaned = text.strip()
    if len(cleaned) <= limit:
        return cleaned
    return cleaned[:limit].rstrip() + "…"


def _severity(herb_a: str, herb_b: str, text: str) -> str:
    pair = {herb_a, herb_b}
    if (herb_a in _ACONITE and herb_b in _ACONITE_OPPOSED) or (
        herb_b in _ACONITE and herb_a in _ACONITE_OPPOSED
    ):
        return "CRITICAL"
    if pair & _GLYCYRRHIZA and pair & _GLYCYRRHIZA_OPPOSED:
        return "CRITICAL"
    if pair & _VERATRUM and pair & _VERATRUM_OPPOSED:
        return "CRITICAL"
    if any(marker in text for marker in ("不宜", "忌", "禁")):
        return "HIGH"
    return "MEDIUM"


class RagService:
    def __init__(self, store: CorpusStore, engine: RetrievalEngine):
        self.store = store
        self.engine = engine

    # ------------------------------------------------------------------ helpers
    def _normalise_sections(self, raw: list[str] | None) -> frozenset[str] | None:
        if not raw:
            return None
        names: list[str] = []
        for value in raw:
            name = normalize_section(value)
            if not name:
                continue
            if not self.store.is_section_name(name):
                raise SectionNotFoundError(f"药典未收录小节：{value}")
            names.append(name)
        return frozenset(names) or None

    def _require_herb(self, raw: str | None) -> HerbResolution:
        resolution = self.store.resolve(raw)
        if resolution is None:
            raise HerbNotFoundError(f"药典未收录药材：{raw}")
        return resolution

    def _hit(self, section: Section, score: float) -> SearchHit:
        return SearchHit(
            citationId=section.citation_id,
            source=SOURCE,
            herbName=section.herb_name,
            variant=section.variant,
            part=section.part,
            section=section.section,
            page=section.page,
            snippet=_snippet(section.text),
            score=round(score, 6),
        )

    # ------------------------------------------------------------------ health
    def health(self) -> dict[str, object]:
        return {
            "status": "UP",
            "retrievalMode": self.engine.retrieval_mode,
            "corpusVersion": SOURCE,
            "herbCount": self.store.herb_count,
            "sectionCount": self.store.section_count,
            "bgeLoaded": self.engine.bge_loaded,
        }

    # ------------------------------------------------------------------ search
    def search(self, request: SearchRequest) -> SearchResponse:
        started = time.perf_counter()
        sections = self._normalise_sections(request.sections)
        herbs = None
        if request.herbFilter:
            herbs = frozenset(
                self._require_herb(name).herb_name for name in request.herbFilter
            )
        ranked = self.engine.search(request.query, sections, herbs, request.topK)
        return SearchResponse(
            retrievalMode=self.engine.retrieval_mode,
            elapsedMs=int((time.perf_counter() - started) * 1000),
            hits=[self._hit(section, score) for section, score in ranked],
        )

    # ------------------------------------------------------------------ herb sections
    def herb_sections(self, request: HerbSectionsRequest) -> HerbSectionsResponse:
        started = time.perf_counter()
        resolution = self._require_herb(request.herbName)
        variant = normalize_name(request.variant) or None
        if variant is not None:
            if variant not in self.store.variants_for(resolution.herb_name):
                available = "、".join(self.store.variants_for(resolution.herb_name)) or "无"
                raise VariantNotFoundError(
                    f"药材{resolution.herb_name}未收录炮制规格：{variant}（可选：{available}）"
                )
        else:
            # A mapped processed name (``炮附片``) carries its variant; a plain monograph name
            # falls back to every section of that herb, including processed variants.
            variant = resolution.variant

        sections = self.store.sections_for(resolution.herb_name)
        if variant is not None:
            sections = tuple(
                section for section in sections if section.variant == variant
            )
        requested_sections = self._normalise_sections(request.sections)
        if requested_sections:
            sections = tuple(
                section for section in sections if section.section in requested_sections
            )

        items = [
            SectionItem(
                citationId=section.citation_id,
                source=SOURCE,
                herbName=section.herb_name,
                variant=section.variant,
                part=section.part,
                section=section.section,
                page=section.page,
                snippet=_snippet(section.text),
            )
            for section in sorted(sections, key=lambda item: item.order)
        ]
        return HerbSectionsResponse(
            herbName=resolution.herb_name,
            variant=variant,
            retrievalMode=self.engine.retrieval_mode,
            elapsedMs=int((time.perf_counter() - started) * 1000),
            items=items,
        )

    # ------------------------------------------------------------------ compatibility
    def compatibility(self, request: CompatibilityRequest) -> CompatibilityResponse:
        started = time.perf_counter()
        canonical: list[str] = []
        for raw in request.herbs:
            resolution = self.store.resolve(raw)
            if resolution is not None and resolution.herb_name not in canonical:
                canonical.append(resolution.herb_name)

        pairs: list[CompatibilityPair] = []
        for first in range(len(canonical)):
            for second in range(first + 1, len(canonical)):
                herb_a, herb_b = canonical[first], canonical[second]
                evidence = self._pair_evidence(herb_a, herb_b)
                if evidence is None:
                    continue
                section, severity = evidence
                pairs.append(
                    CompatibilityPair(
                        herbA=herb_a,
                        herbB=herb_b,
                        severity=severity,
                        citationId=section.citation_id,
                        source=SOURCE,
                        section=section.section,
                        page=section.page,
                        snippet=_snippet(section.text),
                    )
                )
        return CompatibilityResponse(
            retrievalMode=self.engine.retrieval_mode,
            elapsedMs=int((time.perf_counter() - started) * 1000),
            pairs=pairs,
        )

    def _pair_evidence(self, herb_a: str, herb_b: str) -> tuple[Section, str] | None:
        """Find one authoritative note proving the pair; each direction is checked once."""
        for section in self.store.note_sections(herb_a):
            if herb_b in self.store.matcher.find(section.text):
                return section, _severity(herb_a, herb_b, section.text)
        for section in self.store.note_sections(herb_b):
            if herb_a in self.store.matcher.find(section.text):
                return section, _severity(herb_a, herb_b, section.text)
        return None

    # ------------------------------------------------------------------ citations
    def verify_citations(self, request: VerifyCitationsRequest) -> VerifyCitationsResponse:
        recalled = frozenset(request.recalledIds)
        citation_ids = list(dict.fromkeys(request.citationIds))
        valid = [
            citation_id
            for citation_id in citation_ids
            if citation_id in self.store.citation_ids and citation_id in recalled
        ]
        valid_set = frozenset(valid)
        invalid = [citation_id for citation_id in citation_ids if citation_id not in valid_set]
        return VerifyCitationsResponse(
            validIds=valid,
            invalidIds=invalid,
            allValid=bool(citation_ids) and not invalid,
        )
