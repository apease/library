"""Cover search: cleaning OCR lines, building searches and ranking (docs/lookup.md section 6)."""

import re
import unicodedata
from dataclasses import dataclass
from typing import Sequence

from .candidate import Candidate

_NOISE = (
    "bestsell", "new york times", "a novel", "edition", "foreword", "introduction by",
    "translated by", "author of", "winner of", "copyright",
)  # fmt: skip
_STOP_WORDS = frozenset(
    "a an and by de der des die du el en et for in la le les of on or the to un une und with".split()
)
_TOKEN = re.compile(r"[^\W_]+")
MIN_CONFIDENCE = 60
MAX_SEARCH_TERMS = 6
MIN_TITLE_COVERAGE = 0.5
MAX_RESULTS = 10


@dataclass(frozen=True)
class OcrLine:
    """One OCR text line: its text, bounding-box height in pixels and confidence (0-100, or None)."""

    text: str
    height: float
    confidence: float | None = None


@dataclass(frozen=True)
class CoverQuery:
    """``text`` is shown to the user; ``parts`` feed the searches; ``evidence`` is all the cover text."""

    text: str
    parts: tuple[str, ...]
    evidence: tuple[str, ...]

    @property
    def searches(self) -> list[str]:
        """Up to three Open Library ``q`` strings: the text, then each part."""
        out: list[str] = []
        for source in (self.text, *self.parts):
            terms = " ".join(search_terms(source))
            if terms and terms not in out:
                out.append(terms)
        return out

    def edited(self, text: str) -> "CoverQuery":
        return CoverQuery(text, (text,), (*self.evidence, text))

    @classmethod
    def typed(cls, text: str) -> "CoverQuery":
        """A query the user typed without any OCR."""
        return cls(text, (text,), (text,))


def _alnum(text: str) -> int:
    return sum(c.isalnum() for c in text)


def _junk_word(word: str) -> bool:
    return len(word) == 1 or _alnum(word) == 0


def clean_lines(lines: Sequence[OcrLine]) -> list[OcrLine]:
    """Drops unreliable and irrelevant lines and trims stray marks (6.1)."""
    kept: list[OcrLine] = []
    seen: set[str] = set()
    for line in lines:
        if line.confidence is not None and line.confidence < MIN_CONFIDENCE:
            continue
        words = line.text.split()
        if any(n in " ".join(words).lower() for n in _NOISE):
            continue
        while words and _junk_word(words[0]):
            words.pop(0)
        while words and _junk_word(words[-1]):
            words.pop()
        text = " ".join(words)
        letters, visible = _alnum(text), len(text.replace(" ", ""))
        if letters < 3 or letters * 2 < visible:
            continue
        if text.lower() in seen:
            continue
        seen.add(text.lower())
        kept.append(OcrLine(text, line.height, line.confidence))
    return kept


def build_query(lines: Sequence[OcrLine]) -> CoverQuery | None:
    """The query for a cover photo's OCR lines, or None when nothing usable was read (6.2)."""
    kept = clean_lines(lines)
    if not kept:
        return None
    parts = tuple(line.text for line in sorted(kept, key=lambda line: -line.height)[:2])
    return CoverQuery(" ".join(parts), parts, tuple(line.text for line in kept))


def tokens(text: str) -> list[str]:
    """Folded, lower-case words without one-letter words and stop words, in order (6.4)."""
    folded = "".join(c for c in unicodedata.normalize("NFKD", text) if not unicodedata.combining(c)).lower()
    return [t for t in _TOKEN.findall(folded) if len(t) > 1 and t not in _STOP_WORDS]


def search_terms(text: str) -> list[str]:
    return list(dict.fromkeys(tokens(text)))[:MAX_SEARCH_TERMS]


def within_one_edit(a: str, b: str) -> bool:
    """True when ``a`` and ``b`` differ by at most one inserted, deleted or changed character."""
    if abs(len(a) - len(b)) > 1:
        return False
    if len(a) > len(b):
        a, b = b, a
    i = j = edits = 0
    while i < len(a) and j < len(b):
        if a[i] != b[j]:
            edits += 1
            if edits > 1:
                return False
            if len(a) < len(b):
                j += 1
                continue
        i += 1
        j += 1
    return edits + (len(b) - j) <= 1


def _found(token: str, evidence: set[str]) -> bool:
    if token in evidence:
        return True
    return len(token) >= 5 and any(len(e) >= 5 and within_one_edit(token, e) for e in evidence)


def _coverage(words: set[str], evidence: set[str]) -> tuple[int, float]:
    hits = sum(_found(w, evidence) for w in words)
    return hits, hits / len(words)


def rank(query: CoverQuery, candidates: Sequence[Candidate]) -> list[Candidate]:
    """Candidates whose title appears on the cover, best first (6.4)."""
    evidence = set(tokens(" ".join(query.evidence)))
    scored = []
    for c in candidates:
        title = set(tokens(c.title))
        if not title:
            continue
        hits, coverage = _coverage(title, evidence)
        if coverage < MIN_TITLE_COVERAGE:
            continue
        authors = [set(tokens(a)) for a in c.authors]
        author = max((_coverage(a, evidence)[1] for a in authors if a), default=0.0)
        scored.append((0.7 * coverage + 0.3 * author, len(title) - hits, hits, c))
    scored.sort(key=lambda s: (-s[0], s[1], -s[2]))
    out: list[Candidate] = []
    seen: set[tuple[str | None, str | None]] = set()
    for *_, c in scored:
        key = (c.isbn13, c.work_key)
        if key != (None, None):
            if key in seen:
                continue
            seen.add(key)
        out.append(c)
        if len(out) == MAX_RESULTS:
            break
    return out
