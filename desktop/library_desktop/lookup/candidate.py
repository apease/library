"""Provider results (docs/lookup.md section 1)."""

import re
from dataclasses import asdict, dataclass, fields, replace
from typing import Any

from ..data.book import BookDraft, BookSource
from ..data.location import Location

_YEAR = re.compile(r"(1[5-9]|20)\d\d")


@dataclass(frozen=True)
class Candidate:
    """A possible match. A non-null ``work_key`` means "every edition of this work"."""

    title: str
    authors: tuple[str, ...]
    source: BookSource
    subtitle: str | None = None
    publisher: str = ""
    published_year: int | None = None
    isbn13: str | None = None
    isbn10: str | None = None
    page_count: int | None = None
    cover_url: str | None = None
    work_key: str | None = None

    @property
    def is_complete(self) -> bool:
        return bool(self.title.strip() and self.authors and self.publisher.strip())

    def filled_from(self, other: "Candidate") -> "Candidate":
        """Fill this candidate's blank fields from ``other``; ``source`` is kept."""
        changes = {}
        for f in fields(self):
            if f.name == "source":
                continue
            mine = getattr(self, f.name)
            if mine is None or mine == "" or mine == ():
                changes[f.name] = getattr(other, f.name)
        return replace(self, **changes)

    def to_draft(
        self, location: Location, location_detail: str | None, upc: str | None = None, sub_location: str | None = None
    ) -> BookDraft:
        return BookDraft(
            title=self.title,
            subtitle=self.subtitle,
            authors=self.authors,
            publisher=self.publisher,
            published_year=self.published_year,
            isbn13=self.isbn13,
            isbn10=self.isbn10,
            upc=upc,
            page_count=self.page_count,
            cover_url=self.cover_url,
            location=location,
            location_detail=location_detail,
            sub_location=sub_location,
            source=self.source,
        )

    def to_json(self) -> dict[str, Any]:
        d = asdict(self)
        d["authors"] = list(self.authors)
        d["source"] = self.source.value
        return d


def clean(value: Any) -> str | None:
    """Trimmed string, or None for non-strings and blanks."""
    if not isinstance(value, str):
        return None
    return value.strip() or None


def year_of(value: Any) -> int | None:
    if not isinstance(value, str):
        return None
    m = _YEAR.search(value)
    return int(m.group(0)) if m else None


def int_or_none(value: Any) -> int | None:
    return value if type(value) is int else None


def authors_of(value: Any) -> tuple[str, ...]:
    if not isinstance(value, list):
        return ()
    return tuple(a for a in (clean(v) for v in value) if a)
