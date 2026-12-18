"""Section retrieval: mixed symptom queries, filters and the hit contract."""

from __future__ import annotations

PHLEGM_HERBS = {
    "半夏",
    "法半夏",
    "姜半夏",
    "清半夏",
    "陈皮",
    "化橘红",
    "橘红",
    "瓜蒌皮",
    "款冬花",
    "川贝母",
    "湖北贝母",
    "前胡",
    "胆南星",
}
HEAT_CLEARING_HERBS = {
    "金银花",
    "山银花",
    "连翘",
    "板蓝根",
    "南板蓝根",
    "紫花地丁",
    "蒲公英",
    "菊花",
    "黄芩",
    "黄连",
    "青果",
    "山慈菇",
    "虎杖",
    "四季青",
    "金龙胆草",
}


def _search(client, **payload):
    response = client.post("/v1/rag/search", json=payload)
    assert response.status_code == 200, response.text
    return response.json()


def test_search_hit_contract_and_modes(client):
    body = _search(client, query="化痰", topK=5)

    assert body["retrievalMode"] == "BM25_ONLY"
    assert isinstance(body["elapsedMs"], int) and body["elapsedMs"] >= 0
    assert len(body["hits"]) == 5
    for hit in body["hits"]:
        assert hit["citationId"].startswith("section-")
        assert hit["source"] == "中国药典 2025 年版一部"
        assert hit["herbName"]
        assert hit["part"] in {"药材", "饮片"}
        assert hit["section"]
        assert hit["page"] > 0
        assert hit["snippet"]
        assert hit["score"] > 0


def test_phlegm_query_targets_phlegm_sections(client):
    body = _search(client, query="咳嗽化痰", topK=10)

    assert len(body["hits"]) == 10
    assert all(hit["section"] == "功能与主治" for hit in body["hits"])
    assert {hit["herbName"] for hit in body["hits"]} & PHLEGM_HERBS
    for hit in body["hits"]:
        assert any(token in hit["snippet"] for token in ("咳嗽", "化痰", "止咳", "痰"))


def test_heat_clearing_query_targets_heat_clearing_sections(client):
    body = _search(client, query="清热解毒", topK=10)

    assert len(body["hits"]) == 10
    assert all(hit["section"] == "功能与主治" for hit in body["hits"])
    assert {hit["herbName"] for hit in body["hits"]} & HEAT_CLEARING_HERBS
    for hit in body["hits"]:
        assert "清热" in hit["snippet"] or "解毒" in hit["snippet"]


def test_mixed_query_retrieves_both_concepts(client):
    body = _search(client, query="咳嗽化痰 清热解毒", topK=20)

    herbs = {hit["herbName"] for hit in body["hits"]}
    assert herbs & PHLEGM_HERBS, f"no phlegm-relevant herb in {sorted(herbs)}"
    assert herbs & HEAT_CLEARING_HERBS, f"no heat-clearing herb in {sorted(herbs)}"
    assert all(hit["section"] == "功能与主治" for hit in body["hits"])


def test_sections_filter_is_respected(client):
    body = _search(client, query="化痰", sections=["功能与主治"], topK=5)
    assert body["hits"]
    assert all(hit["section"] == "功能与主治" for hit in body["hits"])

    notes = _search(client, query="不宜", sections=["注意"], topK=5)
    assert notes["hits"]
    assert all(hit["section"] == "注意" for hit in notes["hits"])


def test_herb_filter_accepts_monograph_and_processed_alias(client):
    body = _search(client, query="川贝母", herbFilter=["川贝母"], topK=5)
    assert body["hits"]
    assert all(hit["herbName"] == "川贝母" for hit in body["hits"])

    # ``炮附片`` is a processed variant of ``附子`` in the catalog mapping.
    alias = _search(client, query="附子", herbFilter=["炮附片"], topK=5)
    assert alias["hits"]
    assert all(hit["herbName"] == "附子" for hit in alias["hits"])


def test_top_k_is_capped_to_request(client):
    body = _search(client, query="化痰", topK=3)
    assert len(body["hits"]) == 3
