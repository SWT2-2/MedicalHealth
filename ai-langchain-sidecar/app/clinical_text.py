"""Sentence-level Chinese clinical allergy parser.

The triage graph resolves negation with a two-character look-back window
(``app.graph._positive_hits``), which is good enough for symptom keywords but unsafe for allergy
history: ``不排除青霉素过敏`` must be read as *positive* (clinical conservatism), while
``无药物过敏史`` and ``否认有青霉素过敏`` must be read as *negative*. This module therefore parses the
allergy narrative clause by clause.

Rules (strictly the contract of the T4-2 upgrade plan, Phase 1):

* The text is split on ``，`` ``,`` ``。`` ``;`` ``；`` ``、`` and newlines; negation scope never crosses a
  clause boundary, which makes mixed writing such as ``无食物过敏，青霉素过敏`` resolve correctly.
* A clause containing an uncertainty / double-negation phrase (``不排除``, ``未排除``, ``不能排除``,
  ``疑似``, ``可能``, ``待排``) marks every allergy keyword in that clause as positive.
* A keyword is negative only when an explicit negation marker (``无``, ``否认``, ``未见``,
  ``未发现``, ``没有``) precedes it inside the same clause, or the suffix ``不过敏`` directly follows
  it, and the clause carries no uncertainty phrase.
"""

from __future__ import annotations

import re

#: Sentence delimiters mandated by the phase-1 contract.
CLAUSE_DELIMITERS = "，,。;；、\n"

_CLAUSE_SPLIT = re.compile(r"[，,。;；、\n]+")

#: Uncertainty / double-negation phrases: any hit forces the whole clause positive.
UNCERTAINTY_MARKERS: tuple[str, ...] = ("不排除", "未排除", "不能排除", "疑似", "可能", "待排")

#: Explicit negation markers that negate a keyword *after* them inside the same clause.
NEGATION_MARKERS: tuple[str, ...] = ("无", "否认", "未见", "未发现", "没有")

#: Postfix negation: ``青霉素不过敏``.
SUFFIX_NEGATION_MARKERS: tuple[str, ...] = ("不过敏",)

#: Allergy categories with the drug-name tokens that mark them (matched against drugName /
#: genericName of every draft item).
ALLERGY_KEYWORDS: dict[str, tuple[str, ...]] = {
    "PENICILLIN": (
        "青霉素", "阿莫西林", "氨苄西林", "哌拉西林", "苄星青霉素", "阿莫西林克拉维酸", "氟氯西林",
    ),
    "CEPHALOSPORIN": (
        "头孢", "头孢菌素", "头孢曲松", "头孢呋辛", "头孢克肟", "头孢噻肟", "头孢唑林",
    ),
    "SULFONAMIDE": ("磺胺", "复方新诺明", "甲氧苄啶", "柳氮磺吡啶"),
    "NSAID": ("阿司匹林", "布洛芬", "双氯芬酸", "吲哚美辛", "塞来昔布", "萘普生"),
}

#: Clinical cross-reactivity: an allergy to the key class also endangers the listed classes.
CROSS_REACTIVITY: dict[str, tuple[str, ...]] = {
    "PENICILLIN": ("PENICILLIN", "CEPHALOSPORIN"),
    "CEPHALOSPORIN": ("CEPHALOSPORIN",),
    "SULFONAMIDE": ("SULFONAMIDE",),
    "NSAID": ("NSAID",),
}

#: Human readable labels used in alerts and counseling points.
ALLERGY_LABELS: dict[str, str] = {
    "PENICILLIN": "青霉素类",
    "CEPHALOSPORIN": "头孢菌素类",
    "SULFONAMIDE": "磺胺类",
    "NSAID": "非甾体抗炎药 / 阿司匹林类",
}


def split_clauses(text: str | None) -> list[str]:
    """Split an allergy narrative into trimmed, non-empty clinical clauses."""
    if not text:
        return []
    return [clause.strip() for clause in _CLAUSE_SPLIT.split(text) if clause.strip()]


def _has_uncertainty(clause: str) -> bool:
    return any(marker in clause for marker in UNCERTAINTY_MARKERS)


def _is_negated(clause: str, start: int, keyword: str) -> bool:
    """Whether an explicit negation covers the keyword occurrence starting at ``start``."""
    tail = clause[start + len(keyword):]
    if any(tail.startswith(marker) for marker in SUFFIX_NEGATION_MARKERS):
        return True
    prefix = clause[:start]
    return any(marker in prefix for marker in NEGATION_MARKERS)


def detect_allergies(text: str | None) -> dict[str, list[str]]:
    """Return ``{category: [matched keywords]}`` for every positive allergy mention.

    ``{}`` means no allergy was positively identified - either the narrative is empty, the mentions
    are negated, or only non-drug allergies (food) are described.
    """
    findings: dict[str, list[str]] = {}
    for clause in split_clauses(text):
        uncertain = _has_uncertainty(clause)
        for category, keywords in ALLERGY_KEYWORDS.items():
            for keyword in keywords:
                start = clause.find(keyword)
                if start < 0:
                    continue
                if not uncertain and _is_negated(clause, start, keyword):
                    continue
                bucket = findings.setdefault(category, [])
                if keyword not in bucket:
                    bucket.append(keyword)
    return findings


def drug_categories(drug_text: str | None) -> set[str]:
    """Return the allergy categories a prescribed drug belongs to (matched on name tokens)."""
    text = (drug_text or "").strip()
    if not text:
        return set()
    return {
        category
        for category, keywords in ALLERGY_KEYWORDS.items()
        if any(keyword in text for keyword in keywords)
    }
