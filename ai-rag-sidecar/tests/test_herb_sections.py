"""Exact monograph / processed-variant / section lookup."""

from __future__ import annotations


def _herb_sections(client, **payload):
    response = client.post("/v1/rag/herb-sections", json=payload)
    assert response.status_code == 200, response.text
    return response.json()


def test_chuanbeimu_note_and_storage_are_separated(client):
    body = _herb_sections(client, herbName="川贝母", sections=["注意", "贮藏"])

    assert body["herbName"] == "川贝母"
    assert body["variant"] is None
    assert body["retrievalMode"] == "BM25_ONLY"
    items = body["items"]
    assert [item["citationId"] for item in items] == [
        "section-0048-008",
        "section-0048-009",
    ]
    assert [item["section"] for item in items] == ["注意", "贮藏"]
    assert all(item["page"] == 60 for item in items)
    assert all(item["herbName"] == "川贝母" and item["variant"] is None for item in items)
    assert all(item["part"] == "药材" for item in items)

    note, storage = items
    assert "不宜与川乌" in note["snippet"]
    assert "附子" in note["snippet"]
    assert "【贮藏】" not in note["snippet"]
    assert "【注意】" not in storage["snippet"]
    assert "防蛀" in storage["snippet"]


def test_single_section_request_returns_only_that_section(client):
    body = _herb_sections(client, herbName="川贝母", sections=["注意"])
    assert len(body["items"]) == 1
    assert body["items"][0]["citationId"] == "section-0048-008"


def test_fuzi_paofupian_variant_is_preferred(client):
    body = _herb_sections(
        client, herbName="附子", variant="炮附片", sections=["炮制", "注意"]
    )

    assert body["herbName"] == "附子"
    assert body["variant"] == "炮附片"
    items = body["items"]
    assert [item["citationId"] for item in items] == [
        "section-0290-010",
        "section-0290-015",
    ]
    assert all(item["variant"] == "炮附片" and item["part"] == "饮片" for item in items)
    assert all(item["page"] == 227 for item in items)
    assert "砂烫" in items[0]["snippet"]
    assert "不宜与半夏" in items[1]["snippet"]
    # The generic 饮片 炮制 section must not leak into a variant-specific lookup.
    assert all(item["citationId"] != "section-0290-005" for item in items)


def test_fuzi_without_variant_falls_back_to_all_herb_sections(client):
    body = _herb_sections(client, herbName="附子", sections=["炮制"])

    assert body["variant"] is None
    ids = {item["citationId"] for item in body["items"]}
    assert {"section-0290-005", "section-0290-007", "section-0290-010"} <= ids
    assert all(item["section"] == "炮制" for item in body["items"])
    assert all(item["herbName"] == "附子" for item in body["items"])


def test_danfupian_variant_exact_lookup(client):
    body = _herb_sections(client, herbName="附子", variant="淡附片", sections=["炮制"])
    assert [item["citationId"] for item in body["items"]] == ["section-0290-007"]
    assert body["items"][0]["variant"] == "淡附片"
    assert "甘草" in body["items"][0]["snippet"]


def test_processed_name_resolves_to_its_herb(client):
    body = _herb_sections(client, herbName="炮附片", sections=["炮制"])
    assert body["herbName"] == "附子"
    assert body["variant"] == "炮附片"
    assert [item["citationId"] for item in body["items"]] == ["section-0290-010"]
