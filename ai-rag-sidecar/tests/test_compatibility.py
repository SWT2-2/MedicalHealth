"""Compatibility evidence: exact 注意/禁忌 detection and per-pair deduplication."""

from __future__ import annotations

import pytest


def _compat(client, herbs):
    response = client.post("/v1/rag/compatibility-evidence", json={"herbs": herbs})
    assert response.status_code == 200, response.text
    return response.json()


def test_chuanbeimu_with_fuzi_cites_the_note_section(client):
    body = _compat(client, ["川贝母", "附子"])

    assert body["retrievalMode"] == "BM25_ONLY"
    assert len(body["pairs"]) == 1
    pair = body["pairs"][0]
    assert {pair["herbA"], pair["herbB"]} == {"川贝母", "附子"}
    assert pair["severity"] == "CRITICAL"
    assert pair["citationId"] == "section-0048-008"
    assert pair["source"] == "中国药典 2025 年版一部"
    assert pair["section"] == "注意"
    assert pair["page"] == 60
    assert "不宜与川乌" in pair["snippet"]
    assert "附子" in pair["snippet"]


def test_banxia_with_fuzi_cites_the_note_section(client):
    body = _compat(client, ["半夏", "附子"])

    assert len(body["pairs"]) == 1
    pair = body["pairs"][0]
    assert {pair["herbA"], pair["herbB"]} == {"半夏", "附子"}
    assert pair["severity"] == "CRITICAL"
    assert pair["citationId"] == "section-0175-009"
    assert pair["section"] == "注意"
    assert pair["page"] == 146
    assert "附子" in pair["snippet"]


def test_pair_is_deduplicated_even_when_both_monographs_name_each_other(client):
    # 半夏's note names 附子 and 附子's 炮附片 note names 半夏: still exactly one pair.
    body = _compat(client, ["半夏", "附子", "半夏", "附子"])
    assert len(body["pairs"]) == 1

    reversed_order = _compat(client, ["附子", "半夏"])
    assert len(reversed_order["pairs"]) == 1
    pair = reversed_order["pairs"][0]
    assert {pair["herbA"], pair["herbB"]} == {"半夏", "附子"}
    # The first herb's own note is preferred, so the reversed call cites 附子's 注意 section.
    assert pair["citationId"] == "section-0290-015"
    assert pair["page"] == 227


def test_multiple_pairs_are_unique_and_traceable(client):
    body = _compat(client, ["川贝母", "附子", "半夏"])

    assert len(body["pairs"]) == 2
    keys = [tuple(sorted((pair["herbA"], pair["herbB"]))) for pair in body["pairs"]]
    assert len(set(keys)) == 2
    assert set(keys) == {("川贝母", "附子"), ("半夏", "附子")}
    for pair in body["pairs"]:
        assert pair["severity"] == "CRITICAL"
        assert pair["section"] in {"注意", "禁忌"}

    citations = [pair["citationId"] for pair in body["pairs"]]
    verified = client.post(
        "/v1/rag/verify-citations",
        json={"citationIds": citations, "recalledIds": citations},
    ).json()
    assert verified["validIds"] == citations
    assert verified["allValid"] is True


@pytest.mark.parametrize(
    "herbs",
    [
        [],
        ["川贝母"],
        ["川贝母", "不存在药材"],
        ["川贝母", "甘草"],
    ],
)
def test_no_evidence_returns_safe_empty_result(client, herbs):
    body = _compat(client, herbs)
    assert body["pairs"] == []
