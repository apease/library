"""Cover search: query building from OCR and candidate ranking (docs/lookup.md section 6)."""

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
_BY = re.compile(r"^by\s+", re.IGNORECASE)
MIN_SCORE = 0.3
MAX_RESULTS = 10


@dataclass(frozen=True)
class OcrLine:
    text: str
    height: float


@dataclass(frozen=True)
class CoverQuery:
    title: str
    author: str | None


def build_query(lines: Sequence[OcrLine]) -> CoverQuery | None:
    """Pick the title (largest text) and author (next largest) lines from cover OCR."""
    kept = []
    for line in lines:
        text = " ".join(line.text.split())
        if sum(c.isalnum() for c in text) < 3 or any(n in text.lower() for n in _NOISE):
            continue
        kept.append(OcrLine(text, line.height))
    if not kept:
        return None
    threshold = 0.75 * max(line.height for line in kept)
    title = " ".join([line.text for line in kept if line.height >= threshold][:3])
    rest = [line for line in kept if line.height < threshold]
    author = None
    if rest:
        best = max(rest, key=lambda line: line.height)
        author = _BY.sub("", best.text) or None
    return CoverQuery(title, author)


def tokens(text: str) -> frozenset[str]:
    folded = "".join(c for c in unicodedata.normalize("NFKD", text) if not unicodedata.combining(c)).lower()
    return frozenset(t for t in _TOKEN.findall(folded) if t not in _STOP_WORDS)


def dice(a: frozenset[str], b: frozenset[str]) -> float:
    if not a and not b:
        return 0.0
    return 2 * len(a & b) / (len(a) + len(b))


def _scores(query: CoverQuery, c: Candidate) -> tuple[float, float]:
    title_score = dice(tokens(query.title), tokens(c.title + " " + (c.subtitle or "")))
    if not query.author:
        return title_score, title_score
    q = tokens(query.author)
    author_score = max((dice(q, tokens(a)) for a in c.authors), default=0.0)
    return title_score, 0.7 * title_score + 0.3 * author_score


def rank(query: CoverQuery, candidates: Sequence[Candidate]) -> list[Candidate]:
    """Best matches first; weak, duplicate and surplus candidates are dropped."""
    scored = []
    for c in candidates:
        title_score, score = _scores(query, c)
        if title_score > 0 and score >= MIN_SCORE:
            scored.append((score, c))
    scored.sort(key=lambda sc: -sc[0])
    out: list[Candidate] = []
    seen: set[tuple[str | None, str | None]] = set()
    for _, c in scored:
        key = (c.isbn13, c.work_key)
        if key != (None, None):
            if key in seen:
                continue
            seen.add(key)
        out.append(c)
        if len(out) == MAX_RESULTS:
            break
    return out
