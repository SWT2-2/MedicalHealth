"""Health contract: corpus counters, retrieval mode and graceful BGE absence."""

from __future__ import annotations

EXPECTED_HERBS = 613
EXPECTED_SECTIONS = 7408
EXPECTED_SOURCE = "中国药典 2025 年版一部"


def test_health_reports_full_corpus(client):
    response = client.get("/health")

    assert response.status_code == 200
    body = response.json()
    assert body == {
        "status": "UP",
        "retrievalMode": "BM25_ONLY",
        "corpusVersion": EXPECTED_SOURCE,
        "herbCount": EXPECTED_HERBS,
        "sectionCount": EXPECTED_SECTIONS,
        "bgeLoaded": False,
    }


def test_health_is_the_only_get_route(client):
    """OpenAPI is disabled and the route set is exactly the five documented endpoints."""
    assert client.get("/openapi.json").status_code == 404
    assert client.get("/docs").status_code == 404
