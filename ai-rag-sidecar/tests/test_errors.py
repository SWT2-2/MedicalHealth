"""Boundary and dirty input: explicit 4xx or safe empty results, never a 500."""

from __future__ import annotations

import pytest


@pytest.mark.parametrize(
    "payload",
    [
        {"query": ""},
        {"query": "   "},
        {"query": "，。！"},
        {"query": "化痰", "topK": 0},
        {"query": "化痰", "topK": 51},
    ],
)
def test_invalid_search_payload_is_rejected(client, payload):
    response = client.post("/v1/rag/search", json=payload)
    assert response.status_code == 422
    assert "detail" in response.json()


def test_unknown_herb_returns_404_with_business_message(client):
    response = client.post(
        "/v1/rag/herb-sections", json={"herbName": "不存在药材"}
    )
    assert response.status_code == 404
    assert "药典未收录药材" in response.json()["detail"]


def test_blank_herb_name_is_rejected(client):
    response = client.post("/v1/rag/herb-sections", json={"herbName": "   "})
    assert response.status_code == 422


def test_unknown_variant_returns_404_with_available_variants(client):
    response = client.post(
        "/v1/rag/herb-sections",
        json={"herbName": "附子", "variant": "不存在的规格"},
    )
    assert response.status_code == 404
    detail = response.json()["detail"]
    assert "炮制规格" in detail
    assert "炮附片" in detail


def test_unknown_section_returns_422(client):
    response = client.post(
        "/v1/rag/herb-sections",
        json={"herbName": "川贝母", "sections": ["不存在小节"]},
    )
    assert response.status_code == 422
    assert "药典未收录小节" in response.json()["detail"]


def test_unknown_herb_filter_returns_404(client):
    response = client.post(
        "/v1/rag/search", json={"query": "化痰", "herbFilter": ["不存在药材"]}
    )
    assert response.status_code == 404
    assert "药典未收录药材" in response.json()["detail"]


def test_empty_citation_ids_are_rejected(client):
    response = client.post(
        "/v1/rag/verify-citations",
        json={"citationIds": [], "recalledIds": []},
    )
    assert response.status_code == 422


def test_compatibility_with_no_usable_herbs_is_a_safe_empty_result(client):
    for herbs in ([], ["不存在药材"], ["不存在药材", "仍然不存在"]):
        response = client.post(
            "/v1/rag/compatibility-evidence", json={"herbs": herbs}
        )
        assert response.status_code == 200
        assert response.json()["pairs"] == []
