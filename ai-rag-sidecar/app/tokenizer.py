"""Dictionary-assisted Chinese tokenisation for BM25.

The sidecar must start in seconds and stay dependency-light, so the tokenizer uses character
bigrams for free text plus longest-match vocabulary tokens for herb names. Matching drug names as
single tokens is what makes a query like ``川贝母+附子`` land on the right monographs instead of
being diluted by generic bigrams.
"""

from __future__ import annotations

import re
from typing import Iterable

_RUN = re.compile(r"[\u3400-\u4dbf\u4e00-\u9fff]+|[a-z0-9]+")
_HAN = re.compile(r"^[\u3400-\u4dbf\u4e00-\u9fff]+$")


class ChineseTokenizer:
    def __init__(self, dictionary: Iterable[str]):
        buckets: dict[str, list[str]] = {}
        for name in dictionary:
            cleaned = name.strip()
            if len(cleaned) < 2 or not _HAN.match(cleaned):
                continue
            buckets.setdefault(cleaned[0], []).append(cleaned)
        for candidates in buckets.values():
            # Longest names first so ``白附子`` is not split into ``附子``.
            candidates.sort(key=lambda item: (-len(item), item))
        self._buckets = buckets

    def tokenize(self, text: str) -> list[str]:
        tokens: list[str] = []
        for match in _RUN.finditer(text.lower()):
            chunk = match.group(0)
            if chunk[0].isascii():
                tokens.append(chunk)
                continue
            index = 0
            length = len(chunk)
            while index < length:
                candidates = self._buckets.get(chunk[index])
                matched = None
                if candidates:
                    for name in candidates:
                        if chunk.startswith(name, index):
                            matched = name
                            break
                if matched is not None:
                    tokens.append(matched)
                    index += len(matched)
                elif index + 1 < length:
                    tokens.append(chunk[index : index + 2])
                    index += 1
                else:
                    tokens.append(chunk[index])
                    index += 1
        return tokens
