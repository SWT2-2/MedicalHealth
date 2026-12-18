"""BM25 retrieval with an optional local BGE encoder fused through reciprocal-rank fusion.

BM25 is the always-available path and needs no model download. When ``RAG_BGE_MODEL_PATH`` points
at a non-empty local directory *and* ``sentence-transformers`` is importable, the engine encodes
the sections once at startup and exposes ``HYBRID_RRF``; every other failure mode degrades to
``BM25_ONLY`` with a warning instead of failing startup. That keeps the container usable offline
and makes the optional model strictly additive.
"""

from __future__ import annotations

import collections
import importlib
import importlib.util
import logging
import math
from pathlib import Path
from typing import Iterable, Sequence

from .corpus import CorpusStore, Section
from .tokenizer import ChineseTokenizer

logger = logging.getLogger(__name__)


class BM25Index:
    """Small Okapi BM25 index over pre-tokenised documents."""

    def __init__(self, token_lists: Sequence[Sequence[str]], k1: float = 1.5, b: float = 0.75):
        self._k1 = k1
        self._b = b
        self._documents = len(token_lists)
        self._lengths = [len(tokens) for tokens in token_lists]
        total = sum(self._lengths)
        self._average_length = total / self._documents if self._documents else 1.0
        self._term_frequencies = [collections.Counter(tokens) for tokens in token_lists]

        document_frequency: collections.Counter[str] = collections.Counter()
        postings: dict[str, list[tuple[int, int]]] = collections.defaultdict(list)
        for document, frequencies in enumerate(self._term_frequencies):
            for term, frequency in frequencies.items():
                document_frequency[term] += 1
                postings[term].append((document, frequency))

        self._postings = dict(postings)
        self._idf = {
            term: math.log(
                1.0 + (self._documents - frequency + 0.5) / (frequency + 0.5)
            )
            for term, frequency in document_frequency.items()
        }

    def search(self, tokens: Iterable[str]) -> list[tuple[int, float]]:
        """Return ``(document_index, score)`` pairs for every positive-scoring document."""
        scores: dict[int, float] = collections.defaultdict(float)
        for term in set(tokens):
            idf = self._idf.get(term)
            if idf is None:
                continue
            for document, frequency in self._postings[term]:
                length_ratio = self._lengths[document] / self._average_length
                denominator = frequency + self._k1 * (1.0 - self._b + self._b * length_ratio)
                scores[document] += idf * frequency * (self._k1 + 1.0) / denominator
        return sorted(scores.items(), key=lambda item: (-item[1], item[0]))


class BgeEncoder:
    """Thin wrapper around a local sentence-transformers model."""

    def __init__(self, model_path: str):
        # Imported lazily: the BM25-only path must not touch PyTorch imports.
        sentence_transformers = importlib.import_module("sentence_transformers")
        self._numpy = importlib.import_module("numpy")
        self._model = sentence_transformers.SentenceTransformer(model_path, device="cpu")

    def encode_matrix(self, texts: Sequence[str]):
        vectors = self._model.encode(
            list(texts),
            batch_size=32,
            normalize_embeddings=True,
            show_progress_bar=False,
        )
        return self._numpy.asarray(vectors, dtype="float32")

    def encode_query(self, text: str):
        vector = self._model.encode(
            [text],
            batch_size=1,
            normalize_embeddings=True,
            show_progress_bar=False,
        )
        return self._numpy.asarray(vector[0], dtype="float32")

    def argsort_desc(self, similarities):
        """Indices ordered by descending cosine similarity."""
        return self._numpy.argsort(-similarities)


class RetrievalEngine:
    """Section retrieval over the immutable corpus."""

    def __init__(self, store: CorpusStore, bge_model_path: str | None = None):
        self.store = store
        self.tokenizer = ChineseTokenizer(store.dictionary_names)
        self._index = BM25Index(
            [self.tokenizer.tokenize(section.text) for section in store.sections]
        )
        self._encoder: BgeEncoder | None = None
        self._vectors = None
        self.retrieval_mode = "BM25_ONLY"
        self.bge_loaded = False
        self._enable_bge(bge_model_path)

    # ------------------------------------------------------------------ optional BGE
    def _enable_bge(self, bge_model_path: str | None) -> None:
        raw_path = (bge_model_path or "").strip()
        if not raw_path:
            return
        model_dir = Path(raw_path).expanduser()
        if not model_dir.is_dir():
            logger.warning(
                "RAG_BGE_MODEL_PATH=%s is not a local directory; staying on BM25_ONLY",
                raw_path,
            )
            return
        if not any(model_dir.iterdir()):
            logger.warning(
                "RAG_BGE_MODEL_PATH=%s is empty; staying on BM25_ONLY",
                raw_path,
            )
            return
        if importlib.util.find_spec("sentence_transformers") is None:
            logger.warning(
                "sentence-transformers is not installed; staying on BM25_ONLY for %s",
                raw_path,
            )
            return
        try:
            encoder = BgeEncoder(str(model_dir))
            vectors = encoder.encode_matrix([section.text for section in self.store.sections])
        except Exception as exc:  # degradation must never take the sidecar down
            logger.warning("BGE initialisation failed (%s); staying on BM25_ONLY", exc)
            return
        self._encoder = encoder
        self._vectors = vectors
        self.bge_loaded = True
        self.retrieval_mode = "HYBRID_RRF"
        logger.info("BGE encoder loaded from %s; retrieval mode HYBRID_RRF", model_dir)

    # ------------------------------------------------------------------ search
    def search(
        self,
        query: str,
        sections: frozenset[str] | None,
        herbs: frozenset[str] | None,
        top_k: int,
    ) -> list[tuple[Section, float]]:
        allowed = self._allowed_indexes(sections, herbs)
        tokens = self.tokenizer.tokenize(query)
        bm25_ranking = [
            (document, score)
            for document, score in self._index.search(tokens)
            if score > 0 and (allowed is None or document in allowed)
        ]
        if not self.bge_loaded:
            return [
                (self.store.sections[document], score)
                for document, score in bm25_ranking[:top_k]
            ]

        vector_order = self._vector_order(query, allowed)
        fused = self._fuse(
            [[document for document, _score in bm25_ranking], vector_order], top_k
        )
        return [(self.store.sections[document], score) for document, score in fused]

    def _allowed_indexes(
        self, sections: frozenset[str] | None, herbs: frozenset[str] | None
    ) -> set[int] | None:
        if not sections and not herbs:
            return None
        return {
            section.order
            for section in self.store.sections
            if (not sections or section.section in sections)
            and (not herbs or section.herb_name in herbs)
        }

    def _vector_order(self, query: str, allowed: set[int] | None) -> list[int]:
        if self._encoder is None or self._vectors is None:
            return []
        query_vector = self._encoder.encode_query(query)
        similarities = self._vectors @ query_vector
        order = self._encoder.argsort_desc(similarities)
        return [
            int(document)
            for document in order
            if allowed is None or int(document) in allowed
        ]

    def _fuse(self, rankings: Sequence[Sequence[int]], top_k: int, k: int = 60) -> list[tuple[int, float]]:
        scores: dict[int, float] = collections.defaultdict(float)
        for ranking in rankings:
            for rank, document in enumerate(ranking):
                scores[document] += 1.0 / (k + rank + 1)
        ordered = sorted(
            scores.items(),
            key=lambda item: (-item[1], self.store.sections[item[0]].citation_id),
        )
        return ordered[:top_k]
