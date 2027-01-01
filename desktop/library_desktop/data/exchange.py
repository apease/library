"""CSV and JSON import and export (docs/exchange.md)."""

import csv
import io
import json
import re
from dataclasses import dataclass, field
from typing import Any, Iterable

from .book import Book, BookDraft, BookSource
from .isbn import is_valid_upc_a, normalize
from .location import Location, parse_sub_location
from .repository import BookRepository, InvalidBook

FORMAT = "home-library"
VERSION = 1
COLUMNS = (
    "id", "title", "subtitle", "authors", "publisher", "published_year", "isbn13", "isbn10", "upc",
    "page_count", "location", "sub_location", "location_detail", "notes", "cover_url",
)  # fmt: skip
_UUID = re.compile(r"[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
_OPTIONAL_TEXT = ("subtitle", "notes", "cover_url")


class FileError(ValueError):
    """The whole file was rejected; ``code`` is one of the codes in docs/exchange.md."""

    def __init__(self, code: str):
        super().__init__(code)
        self.code = code


@dataclass
class ImportReport:
    added: int = 0
    updated: int = 0
    unchanged: int = 0
    errors: list[dict[str, Any]] = field(default_factory=list)

    def summary(self) -> str:
        parts = [f"{self.added} added", f"{self.updated} updated", f"{self.unchanged} unchanged"]
        if self.errors:
            parts.append(f"{len(self.errors)} skipped with problems")
        return ", ".join(parts)


# Export


def _cell(value: Any) -> str:
    text = "" if value is None else str(value)
    if any(c in text for c in ',"\r\n') or text != text.strip(" "):
        return '"' + text.replace('"', '""') + '"'
    return text


def export_csv(books: Iterable[Book]) -> str:
    rows = [",".join(COLUMNS)]
    for b in books:
        values = {**b.to_wire(), "authors": "; ".join(b.authors)}
        rows.append(",".join(_cell(values[c]) for c in COLUMNS))
    return "\r\n".join(rows) + "\r\n"


def export_json(books: Iterable[Book], now: int) -> str:
    return json.dumps(
        {"format": FORMAT, "version": VERSION, "exported_at": now, "books": [b.to_wire() for b in books]},
        ensure_ascii=False,
        indent=1,
    )


# JSON import


def import_json(repo: BookRepository, text: str) -> ImportReport:
    try:
        data = json.loads(text)
    except ValueError as err:
        raise FileError("not_a_library_export") from err
    if not isinstance(data, dict) or data.get("format") != FORMAT:
        raise FileError("not_a_library_export")
    if data.get("version") != VERSION:
        raise FileError("unsupported_version")
    report = ImportReport()
    books = data.get("books")
    for index, record in enumerate(books if isinstance(books, list) else []):
        result = Book.from_wire(record) if isinstance(record, dict) else None
        if not isinstance(result, Book):
            report.errors.append({"index": index, "reason": result.value if result else "invalid_id"})
            continue
        outcome = repo.import_version(result.with_changes(server_seq=0))
        setattr(report, outcome, getattr(report, outcome) + 1)
    return report


# CSV import


class _RowError(Exception):
    def __init__(self, reason: str):
        self.reason = reason


def _column(name: str) -> str:
    return "_".join(name.strip().lower().split())


def _number(text: str) -> int | None:
    text = text.strip()
    if not text:
        return None
    try:
        return int(text)
    except ValueError:
        raise _RowError("invalid_number") from None


def _read_rows(text: str) -> list[list[str]]:
    text = text.removeprefix("\ufeff")
    try:
        return list(csv.reader(io.StringIO(text, newline=""), strict=True))
    except csv.Error as err:
        raise FileError("malformed_csv") from err


def import_csv(
    repo: BookRepository,
    text: str,
    default_location: Location,
    default_detail: str | None,
    default_sub_location: str | None = None,
) -> ImportReport:
    rows = _read_rows(text)
    if not rows:
        raise FileError("missing_title_column")
    header = [_column(h) for h in rows[0]]
    if "title" not in header:
        raise FileError("missing_title_column")
    index = {name: header.index(name) for name in COLUMNS if name in header}
    report = ImportReport()
    seen_ids: set[str] = set()
    for number, row in enumerate(rows[1:], start=2):
        if not any(cell.strip() for cell in row):
            continue
        cells = {name: (row[i] if i < len(row) else "") for name, i in index.items()}
        try:
            outcome = _apply_row(repo, cells, (default_location, default_detail, default_sub_location), seen_ids)
        except _RowError as err:
            report.errors.append({"row": number, "reason": err.reason})
            continue
        setattr(report, outcome, getattr(report, outcome) + 1)
    return report


def _apply_row(
    repo: BookRepository,
    cells: dict[str, str],
    defaults: tuple[Location, str | None, str | None],
    seen_ids: set[str],
) -> str:
    default_location, default_detail, default_sub = defaults
    book_id = cells.get("id", "").strip()
    if book_id:
        if not _UUID.fullmatch(book_id):
            raise _RowError("invalid_id")
        if book_id in seen_ids:
            raise _RowError("duplicate_id")
        seen_ids.add(book_id)
    current = repo.get(book_id, include_deleted=True) if book_id else None

    values: dict[str, Any] = {}
    title = cells["title"].strip()
    if not title:
        raise _RowError("missing_title")
    values["title"] = title
    if "authors" in cells:
        values["authors"] = tuple(a.strip() for a in cells["authors"].split(";") if a.strip())
    for name in ("published_year", "page_count"):
        if name in cells:
            values[name] = _number(cells[name])
    if "location" in cells and cells["location"].strip():
        location = Location.from_code(cells["location"].strip().lower())
        if location is None:
            raise _RowError("invalid_location")
        values["location"] = location
    elif current is None:
        values["location"] = default_location
        values["location_detail"] = default_detail
        values["sub_location"] = default_sub
    if cells.get("location_detail", "").strip():
        values["location_detail"] = cells["location_detail"].strip()
    elif "location_detail" in cells and "location_detail" not in values:
        values["location_detail"] = None
    location = values.get("location", current.location if current else default_location)
    detail = values.get("location_detail", current.location_detail if current else None)
    if not location.is_valid_detail(detail):
        raise _RowError("missing_location_detail")
    if not location.requires_detail:
        values["location_detail"] = None
    sub_cell = cells.get("sub_location", "").strip()
    if sub_cell:
        sub = parse_sub_location(sub_cell)
        if sub is None or not location.is_valid_sub_location(sub):
            raise _RowError("invalid_sub_location")
        values["sub_location"] = sub
    elif "sub_location" in cells and "sub_location" not in values:
        values["sub_location"] = None
    elif current is not None and not location.is_valid_sub_location(values.get("sub_location", current.sub_location)):
        values["sub_location"] = None
    if "isbn13" in cells or "isbn10" in cells:
        raw = next((cells[c].strip() for c in ("isbn13", "isbn10") if cells.get(c, "").strip()), "")
        number = normalize(raw) if raw else None
        if raw and number is None:
            raise _RowError("invalid_isbn")
        values["isbn13"] = number.isbn13 if number else None
        values["isbn10"] = number.isbn10 if number else None
    if "upc" in cells:
        upc = cells["upc"].strip() or None
        if upc is not None and not is_valid_upc_a(upc):
            raise _RowError("invalid_upc")
        values["upc"] = upc
    if "publisher" in cells:
        values["publisher"] = cells["publisher"].strip()
    for name in _OPTIONAL_TEXT:
        if name in cells:
            values[name] = cells[name].strip() or None

    try:
        if current is None:
            draft = BookDraft(**{"location": location, **values, "source": BookSource.MANUAL})
            repo.add(draft, book_id=book_id or None)
            return "added"
        if not current.deleted and all(getattr(current, k) == v for k, v in values.items()):
            return "unchanged"
        repo.update(current.with_changes(**values), undelete=True)
        return "updated"
    except InvalidBook as err:
        raise _RowError(err.reason.value) from err
