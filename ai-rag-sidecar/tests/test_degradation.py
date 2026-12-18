"""Optional BGE model: every invalid configuration degrades to BM25_ONLY."""

from __future__ import annotations

from app.main import service
from app.retrieval import RetrievalEngine


def test_missing_bge_directory_degrades_to_bm25_only():
    engine = RetrievalEngine(service.store, "/nonexistent/bge-model-directory")
    assert engine.bge_loaded is False
    assert engine.retrieval_mode == "BM25_ONLY"


def test_empty_bge_directory_degrades_to_bm25_only(tmp_path):
    engine = RetrievalEngine(service.store, str(tmp_path))
    assert engine.bge_loaded is False
    assert engine.retrieval_mode == "BM25_ONLY"
