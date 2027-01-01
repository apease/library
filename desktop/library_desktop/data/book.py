"""Book records and their sync wire format (sync-protocol section 5)."""

from dataclasses import asdict, dataclass, field, replace
from enum import Enum
from typing import Any, Mapping

from .location import Location
from .validation import RejectReason, validate


class BookSource(Enum):
    """Where a book's metadata came from. The value is stored and synced."""

    OPEN_LIBRARY = "openlibrary"
    GOOGLE_BOOKS = "googlebooks"
    MANUAL = "manual"


@dataclass(frozen=True)
class BookDraft:
    """The user- or lookup-supplied fields of a book, before it gets an id and timestamps."""

    title: str
    location: Location
    subtitle: str | None = None
    authors: tuple[str, ...] = ()
    publisher: str = ""
    published_year: int | None = None
    isbn13: str | None = None
    isbn10: str | None = None
    upc: str | None = None
    page_count: int | None = None
    cover_url: str | None = None
    location_detail: str | None = None
    sub_location: str | None = None
    notes: str | None = None
    source: BookSource = BookSource.MANUAL


@dataclass(frozen=True)
class Book:
    """One catalogued book, mirroring the ``book`` table of ``spec/schema.sql``.

    Rows are never hard-deleted: ``deleted`` marks a tombstone so the deletion
    can sync. ``server_seq`` is the sync sequence of the row's last write.
    """

    id: str
    title: str
    location: Location
    created_at: int
    updated_at: int
    updated_by: str
    subtitle: str | None = None
    authors: tuple[str, ...] = field(default=())
    publisher: str = ""
    published_year: int | None = None
    isbn13: str | None = None
    isbn10: str | None = None
    upc: str | None = None
    page_count: int | None = None
    cover_url: str | None = None
    location_detail: str | None = None
    sub_location: str | None = None
    notes: str | None = None
    source: BookSource = BookSource.MANUAL
    deleted: bool = False
    server_seq: int = 0

    @property
    def authors_display(self) -> str:
        return "; ".join(self.authors)

    def with_changes(self, **changes: Any) -> "Book":
        return replace(self, **changes)

    def to_wire(self, include_server_seq: bool = False) -> dict[str, Any]:
        d = asdict(self)
        d["authors"] = list(self.authors)
        d["location"] = self.location.value
        d["source"] = self.source.value
        if not include_server_seq:
            del d["server_seq"]
        return d

    @classmethod
    def from_wire(cls, record: Mapping[str, Any]) -> "Book | RejectReason":
        """Validate a wire record and build a Book, or return why it was rejected."""
        reason = validate(record)
        if reason is not None:
            return reason
        source = record.get("source")
        authors = record.get("authors")
        return cls(
            id=record["id"],
            title=record["title"],
            subtitle=_opt_str(record, "subtitle"),
            authors=tuple(a for a in authors if isinstance(a, str)) if isinstance(authors, list) else (),
            publisher=_opt_str(record, "publisher") or "",
            published_year=_opt_int(record, "published_year"),
            isbn13=_opt_str(record, "isbn13"),
            isbn10=_opt_str(record, "isbn10"),
            upc=_opt_str(record, "upc"),
            page_count=_opt_int(record, "page_count"),
            cover_url=_opt_str(record, "cover_url"),
            location=Location(record["location"]),
            location_detail=_opt_str(record, "location_detail"),
            sub_location=_opt_str(record, "sub_location"),
            notes=_opt_str(record, "notes"),
            source=BookSource(source) if source in {s.value for s in BookSource} else BookSource.MANUAL,
            created_at=record["created_at"],
            updated_at=record["updated_at"],
            updated_by=_opt_str(record, "updated_by") or "",
            deleted=record.get("deleted") is True,
            server_seq=_opt_int(record, "server_seq") or 0,
        )


def _opt_str(record: Mapping[str, Any], key: str) -> str | None:
    value = record.get(key)
    return value if isinstance(value, str) else None


def _opt_int(record: Mapping[str, Any], key: str) -> int | None:
    value = record.get(key)
    return value if type(value) is int else None
