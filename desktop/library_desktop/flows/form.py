"""Editable book form (mirrors android ui/edit/BookForm.kt)."""

from dataclasses import dataclass, replace

from ..data.book import Book, BookDraft, BookSource
from ..data.isbn import is_valid_upc_a, normalize
from ..data.location import SUB_LOCATION_LABELS, Location
from ..data.validation import RejectReason

LABELS = {
    Location.HOME: "Home",
    Location.WORK: "Work",
    Location.RANCH: "Ranch",
    Location.LOANED: "Loaned",
    Location.OTHER: "Other",
}


def detail_prompt(location: Location) -> str:
    return {Location.LOANED: "Who is it loaned to?", Location.OTHER: "Where is it?"}.get(location, "")


def location_text(location: Location, detail: str | None, sub_location: str | None = None) -> str:
    """ "Loaned: Alice", "Other: Storage unit", "Home: Bedroom" or just "Home"."""
    if location.requires_detail and detail:
        return f"{LABELS[location]}: {detail}"
    if sub_location in location.sub_locations:
        return f"{LABELS[location]}: {SUB_LOCATION_LABELS[sub_location]}"
    return LABELS[location]


REASON_MESSAGES = {
    RejectReason.INVALID_ID: "This book no longer exists",
    RejectReason.MISSING_TITLE: "A title is required",
    RejectReason.INVALID_LOCATION: "Choose a location",
    RejectReason.MISSING_LOCATION_DETAIL: "Say who has it or where it is",
    RejectReason.INVALID_SUB_LOCATION: "That room does not belong to this location",
    RejectReason.INVALID_ISBN: "Not a valid ISBN",
    RejectReason.INVALID_UPC: "Not a valid UPC",
    RejectReason.INVALID_TIMESTAMP: "The computer clock looks wrong",
}


def _int(text: str) -> int | None:
    try:
        return int(text.strip())
    except ValueError:
        return None


@dataclass(frozen=True)
class BookForm:
    """Text state of the edit dialog. Authors are separated by semicolons."""

    title: str = ""
    subtitle: str = ""
    authors: str = ""
    publisher: str = ""
    year: str = ""
    isbn: str = ""
    upc: str = ""
    pages: str = ""
    notes: str = ""
    location: Location = Location.HOME
    location_detail: str = ""
    sub_location: str | None = None
    cover_url: str | None = None
    source: BookSource = BookSource.MANUAL

    def errors(self) -> dict[str, str]:
        out = {}
        if not self.title.strip():
            out["title"] = "A title is required"
        if self.year.strip() and not (1 <= (_int(self.year) or 0) <= 2999):
            out["year"] = "Enter a year such as 1999"
        if self.pages.strip() and (_int(self.pages) or 0) <= 0:
            out["pages"] = "Enter a whole number"
        if self.isbn.strip() and normalize(self.isbn) is None:
            out["isbn"] = "Not a valid ISBN-10 or ISBN-13"
        if self.upc.strip() and not is_valid_upc_a(self.upc.strip()):
            out["upc"] = "Not a valid 12-digit UPC"
        if not self.location.is_valid_detail(self.location_detail):
            out["location"] = detail_prompt(self.location)
        return out

    def to_draft(self) -> BookDraft:
        number = normalize(self.isbn) if self.isbn.strip() else None
        return BookDraft(
            title=self.title.strip(),
            subtitle=self.subtitle.strip() or None,
            authors=tuple(a.strip() for a in self.authors.split(";") if a.strip()),
            publisher=self.publisher.strip(),
            published_year=_int(self.year) if self.year.strip() else None,
            isbn13=number.isbn13 if number else None,
            isbn10=number.isbn10 if number else None,
            upc=self.upc.strip() or None,
            page_count=_int(self.pages) if self.pages.strip() else None,
            cover_url=self.cover_url,
            location=self.location,
            location_detail=(self.location_detail.strip() or None) if self.location.requires_detail else None,
            sub_location=self.sub_location if self.sub_location in self.location.sub_locations else None,
            notes=self.notes.strip() or None,
            source=self.source,
        )

    def apply_to(self, book: Book) -> Book:
        d = self.to_draft()
        return book.with_changes(
            title=d.title, subtitle=d.subtitle, authors=d.authors, publisher=d.publisher,
            published_year=d.published_year, isbn13=d.isbn13, isbn10=d.isbn10, upc=d.upc,
            page_count=d.page_count, location=d.location, location_detail=d.location_detail,
            sub_location=d.sub_location, notes=d.notes,
        )  # fmt: skip

    def with_changes(self, **changes: object) -> "BookForm":
        return replace(self, **changes)

    @classmethod
    def from_draft(cls, d: BookDraft) -> "BookForm":
        return cls(
            title=d.title,
            subtitle=d.subtitle or "",
            authors="; ".join(d.authors),
            publisher=d.publisher,
            year=str(d.published_year) if d.published_year else "",
            isbn=d.isbn13 or d.isbn10 or "",
            upc=d.upc or "",
            pages=str(d.page_count) if d.page_count else "",
            notes=d.notes or "",
            location=d.location,
            location_detail=d.location_detail or "",
            sub_location=d.sub_location,
            cover_url=d.cover_url,
            source=d.source,
        )

    @classmethod
    def from_book(cls, b: Book) -> "BookForm":
        return cls.from_draft(
            BookDraft(
                title=b.title, subtitle=b.subtitle, authors=b.authors, publisher=b.publisher,
                published_year=b.published_year, isbn13=b.isbn13, isbn10=b.isbn10, upc=b.upc,
                page_count=b.page_count, cover_url=b.cover_url, location=b.location,
                location_detail=b.location_detail, sub_location=b.sub_location, notes=b.notes, source=b.source,
            )  # fmt: skip
        )
