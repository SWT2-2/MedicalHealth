"""Citation verification: recalled ids pass, forged ids are intercepted."""

from __future__ import annotations


def _verify(client, citation_ids, recalled_ids):
    response = client.post(
        "/v1/rag/verify-citations",
        json={"citationIds": citation_ids, "recalledIds": recalled_ids},
    )
    assert response.status_code == 200, response.text
    return response.json()


def test_recalled_citations_are_valid(client):
    body = _verify(
        client,
        ["section-0048-008", "section-0290-015"],
        ["section-0048-008", "section-0290-015", "section-0175-009"],
    )

    assert body == {
        "validIds": ["section-0048-008", "section-0290-015"],
        "invalidIds": [],
        "allValid": True,
    }


def test_forged_citation_is_intercepted(client):
    body = _verify(
        client,
        ["section-0048-008", "section-9999-999", "not-a-citation"],
        ["section-0048-008", "section-9999-999", "not-a-citation"],
    )

    assert body["validIds"] == ["section-0048-008"]
    assert body["invalidIds"] == ["section-9999-999", "not-a-citation"]
    assert body["allValid"] is False


def test_citation_that_exists_but_was_not_recalled_is_invalid(client):
    body = _verify(client, ["section-0048-008"], [])

    assert body["validIds"] == []
    assert body["invalidIds"] == ["section-0048-008"]
    assert body["allValid"] is False


def test_duplicate_citations_are_reported_once(client):
    body = _verify(
        client,
        ["section-0048-008", "section-0048-008"],
        ["section-0048-008"],
    )

    assert body["validIds"] == ["section-0048-008"]
    assert body["invalidIds"] == []
    assert body["allValid"] is True


def test_recalled_forged_id_does_not_become_valid(client):
    body = _verify(client, ["section-9999-999"], ["section-9999-999"])

    assert body["validIds"] == []
    assert body["invalidIds"] == ["section-9999-999"]
    assert body["allValid"] is False
