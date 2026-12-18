"""Immutable corpus access, herb canonicalisation and citation lookup.

The Pharmacopoeia corpus (613 herbs / 7,408 sections) is treated as a read-only input. This
module loads it once, keeps the on-disk chunk order, and derives the indexes the retrieval and
evidence layers need. ``chunk_id`` is the stable citation id returned to the Java client.

Name resolution is deliberately conservative: an exact corpus drug name always wins, then the
catalog mapping (``tcm_catalog_mapping.json``), then unambiguous processed-variant names, then a
small explicit alias table for the processed forms that the catalog sends to the backend
(``制附子``, ``附片``, ...). Unknown names never raise here; callers decide whether an unknown
herb is a 404 or a skipped input.
"""

from __future__ import annotations

import collections
import json
import logging
import re
from dataclasses import dataclass
from pathlib import Path
from typing import Any, Iterable, Mapping

logger = logging.getLogger(__name__)

SOURCE = "中国药典 2025 年版一部"
NOTE_SECTIONS = ("注意", "禁忌")

_WHITESPACE = re.compile(r"\s+")
_PARENTHETICAL = re.compile(r"[（(][^）)]*[）)]")
_HAN_ONLY = re.compile(r"^[\u3400-\u4dbf\u4e00-\u9fff]+$")

_SECTION_ALIASES = {
    "注意事项": "注意",
    "禁忌症": "禁忌",
    "功能主治": "功能与主治",
    "功效": "功能与主治",
    "用法用量": "用法与用量",
}

# Processed forms that the catalog / prescription service may send instead of the monograph
# herb name. Exact corpus drug names are resolved before this table, so entries here only add
# aliases that do not exist as their own monograph.
_MANUAL_ALIASES: dict[str, tuple[str, str | None]] = {
    "制附子": ("附子", None),
    "附片": ("附子", None),
    "盐附子": ("附子", None),
    "黑顺片": ("附子", None),
    "白顺片": ("附子", None),
    "淡附片": ("附子", "淡附片"),
    "炮附片": ("附子", "炮附片"),
    "制川乌": ("川乌", None),
    "制草乌": ("草乌", None),
    "炙甘草": ("甘草", None),
}


def normalize_name(value: str | None) -> str:
    """Strip every whitespace form; full-width spaces are common in OCR-derived fields."""
    if value is None:
        return ""
    return _WHITESPACE.sub("", value)


def normalize_section(value: str | None) -> str:
    """Normalise a section label, accepting the handful of common synonyms."""
    name = normalize_name(value)
    return _SECTION_ALIASES.get(name, name)


@dataclass(frozen=True, slots=True)
class Section:
    """One Pharmacopoeia section; ``order`` is also its position in the corpus file."""

    citation_id: str
    herb_name: str
    pinyin: str
    latin: str
    part: str
    variant: str | None
    section: str
    page: int
    text: str
    order: int


@dataclass(frozen=True, slots=True)
class HerbResolution:
    """Canonical monograph name plus the processed variant the caller referred to, if any."""

    herb_name: str
    variant: str | None = None


class NameMatcher:
    """Longest-match scanner over the corpus drug/variant vocabulary.

    Chinese text has no word separators, so a naive ``substring in text`` check would treat
    ``白附子`` as a mention of ``附子``. At each offset the longest vocabulary entry wins and the
    scanner advances past it, which keeps ``白附子`` and ``附子`` distinct.
    """

    def __init__(self, names: Mapping[str, Iterable[str]]):
        buckets: dict[str, list[tuple[str, frozenset[str]]]] = {}
        for name, herbs in names.items():
            cleaned = normalize_name(name)
            if not cleaned:
                continue
            buckets.setdefault(cleaned[0], []).append((cleaned, frozenset(herbs)))
        for candidates in buckets.values():
            candidates.sort(key=lambda item: (-len(item[0]), item[0]))
        self._buckets = buckets
        self.names = tuple(names)

    def find(self, text: str) -> set[str]:
        """Return the canonical herbs named anywhere in ``text``."""
        found: set[str] = set()
        index = 0
        length = len(text)
        while index < length:
            candidates = self._buckets.get(text[index])
            if candidates:
                for name, herbs in candidates:
                    if text.startswith(name, index):
                        found.update(herbs)
                        index += len(name)
                        break
                else:
                    index += 1
            else:
                index += 1
        return found


class CorpusStore:
    """In-memory view of the immutable Pharmacopoeia corpus and its catalog mapping."""

    def __init__(self, corpus_dir: str | Path, mapping_path: str | Path):
        self.corpus_dir = Path(corpus_dir)
        self.mapping_path = Path(mapping_path)
        self.sections = self._load_sections()
        if not self.sections:
            raise RuntimeError(f"Pharmacopoeia corpus at {self.corpus_dir} is empty")

        self.citation_ids = frozenset(section.citation_id for section in self.sections)
        self._by_herb: dict[str, list[Section]] = {}
        self._variants_by_herb: dict[str, set[str]] = {}
        for section in self.sections:
            self._by_herb.setdefault(section.herb_name, []).append(section)
            if section.variant:
                self._variants_by_herb.setdefault(section.herb_name, set()).add(section.variant)

        self.herb_names = tuple(self._by_herb)
        self.section_names = tuple(dict.fromkeys(section.section for section in self.sections))
        self._mapping = self._load_mapping()
        self._aliases = self._build_aliases()
        self.matcher = NameMatcher(self._build_matcher_names())
        self.drug_dictionary = self._load_drug_dictionary()

        logger.info(
            "loaded %d sections for %d herbs (source=%s)",
            self.section_count,
            self.herb_count,
            SOURCE,
        )

    # ------------------------------------------------------------------ loading
    def _load_sections(self) -> tuple[Section, ...]:
        path = self.corpus_dir / "corpus_section.jsonl"
        if not path.is_file():
            raise FileNotFoundError(f"section corpus not found: {path}")

        sections: list[Section] = []
        seen: set[str] = set()
        with path.open(encoding="utf-8") as handle:
            for line_number, line in enumerate(handle, start=1):
                line = line.strip()
                if not line:
                    continue
                try:
                    row = json.loads(line)
                except json.JSONDecodeError as exc:
                    raise ValueError(f"{path}:{line_number} is not valid JSON") from exc
                citation_id = str(row.get("chunk_id") or "").strip()
                herb_name = normalize_name(row.get("drug"))
                text = str(row.get("text") or "").strip()
                if not citation_id or not herb_name or not text:
                    raise ValueError(
                        f"{path}:{line_number} is missing chunk_id/drug/text"
                    )
                if citation_id in seen:
                    raise ValueError(f"{path}:{line_number} duplicates chunk_id {citation_id}")
                seen.add(citation_id)
                variant = normalize_name(row.get("variant")) or None
                page = row.get("page")
                sections.append(
                    Section(
                        citation_id=citation_id,
                        herb_name=herb_name,
                        pinyin=str(row.get("pinyin") or ""),
                        latin=str(row.get("latin") or ""),
                        part=str(row.get("part") or ""),
                        variant=variant,
                        section=normalize_section(row.get("section")),
                        page=int(page) if page is not None else 0,
                        text=text,
                        order=len(sections),
                    )
                )
        return tuple(sections)

    def _load_mapping(self) -> list[dict[str, Any]]:
        if not self.mapping_path.is_file():
            raise FileNotFoundError(f"catalog mapping not found: {self.mapping_path}")
        with self.mapping_path.open(encoding="utf-8") as handle:
            payload = json.load(handle)
        if not isinstance(payload, list):
            raise ValueError(f"catalog mapping must be a JSON array: {self.mapping_path}")
        return [entry for entry in payload if isinstance(entry, dict)]

    def _load_drug_dictionary(self) -> tuple[str, ...]:
        """Read ``drug_dict.txt`` so query tokenisation also recognises non-monograph forms."""
        path = self.corpus_dir / "drug_dict.txt"
        if not path.is_file():
            logger.warning("drug dictionary not found at %s; using corpus names only", path)
            return ()
        names: list[str] = []
        with path.open(encoding="utf-8") as handle:
            for line in handle:
                parts = line.split()
                if parts:
                    name = normalize_name(parts[0])
                    if len(name) >= 2 and _HAN_ONLY.match(name):
                        names.append(name)
        return tuple(dict.fromkeys(names))

    def _build_aliases(self) -> dict[str, HerbResolution]:
        aliases: dict[str, HerbResolution] = {}

        def add(name: str | None, herb: str, variant: str | None) -> None:
            cleaned = normalize_name(name)
            if cleaned:
                aliases.setdefault(cleaned, HerbResolution(herb, variant))

        for entry in self._mapping:
            herb = normalize_name(entry.get("herbName"))
            if herb not in self._by_herb:
                continue
            raw_variant = entry.get("variant")
            variant = normalize_name(raw_variant) if isinstance(raw_variant, str) else ""
            for key in ("genericName", "tradeName"):
                value = entry.get(key)
                if isinstance(value, str):
                    add(value, herb, variant or None)

        variant_herbs: dict[str, set[str]] = collections.defaultdict(set)
        for herb, variants in self._variants_by_herb.items():
            for variant in variants:
                variant_herbs[variant].add(herb)
        for variant, herbs in variant_herbs.items():
            if len(herbs) == 1:
                add(variant, next(iter(herbs)), variant)

        for alias, (herb, variant) in _MANUAL_ALIASES.items():
            if herb in self._by_herb:
                add(alias, herb, variant)
        return aliases

    def _build_matcher_names(self) -> dict[str, set[str]]:
        names: dict[str, set[str]] = collections.defaultdict(set)
        for herb in self.herb_names:
            names[herb].add(herb)
        for section in self.sections:
            if section.variant:
                names[section.variant].add(section.herb_name)
        for entry in self._mapping:
            herb = normalize_name(entry.get("herbName"))
            if herb not in self._by_herb:
                continue
            generic = entry.get("genericName")
            if isinstance(generic, str) and normalize_name(generic):
                names[generic].add(herb)
        for alias, (herb, _variant) in _MANUAL_ALIASES.items():
            if herb in self._by_herb:
                names[alias].add(herb)
        return dict(names)

    # ------------------------------------------------------------------ lookups
    @property
    def herb_count(self) -> int:
        return len(self.herb_names)

    @property
    def section_count(self) -> int:
        return len(self.sections)

    @property
    def dictionary_names(self) -> tuple[str, ...]:
        return tuple(dict.fromkeys((*self.matcher.names, *self.drug_dictionary)))

    def resolve(self, raw: str | None) -> HerbResolution | None:
        """Resolve a caller-supplied herb label to a monograph, or ``None`` when unknown."""
        name = normalize_name(raw)
        if not name:
            return None
        candidates = [name]
        stripped = _PARENTHETICAL.sub("", name)
        if stripped and stripped != name:
            candidates.append(stripped)
        for suffix in ("饮片", "药材"):
            if name.endswith(suffix) and len(name) > len(suffix):
                candidates.append(name[: -len(suffix)])
        for candidate in candidates:
            # Exact monograph names must win over mapping/alias entries: ``法半夏`` is both a
            # monograph and a mapped trade name for ``半夏``.
            if candidate in self._by_herb:
                return HerbResolution(candidate, None)
            alias = self._aliases.get(candidate)
            if alias is not None:
                return alias
        return None

    def sections_for(self, herb: str) -> tuple[Section, ...]:
        return tuple(self._by_herb.get(herb, ()))

    def variants_for(self, herb: str) -> tuple[str, ...]:
        return tuple(sorted(self._variants_by_herb.get(herb, ())))

    def note_sections(self, herb: str) -> tuple[Section, ...]:
        """Notes of one herb, base monograph first, then processed variants."""
        notes = [
            section
            for section in self._by_herb.get(herb, ())
            if section.section in NOTE_SECTIONS
        ]
        notes.sort(key=lambda section: (section.variant is not None, section.order))
        return tuple(notes)

    def is_section_name(self, name: str) -> bool:
        return normalize_section(name) in self.section_names
