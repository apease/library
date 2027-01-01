"""SQLite book store for the desktop, which is also the sync server's database."""

import json
import sqlite3
import time
import uuid
from contextlib import contextmanager
from importlib import resources
from pathlib import Path
from typing import Callable, Iterator

from .book import Book, BookDraft, BookSource
from .location import Location
from .validation import RejectReason, validate
from .version import compare_versions

_COLUMNS = (
    "id", "title", "subtitle", "authors", "publisher", "published_year", "isbn13", "isbn10",
    "upc", "page_count", "cover_url", "location", "location_detail", "sub_location", "notes", "source",
    "created_at", "updated_at", "updated_by", "deleted", "server_seq",
)  # fmt: skip


class InvalidBook(ValueError):
    """Raised when a local save fails validation."""

    def __init__(self, reason: RejectReason):
        super().__init__(reason.value)
        self.reason = reason


class BookRepository:
    """Book store. Every write is stamped with the next sync sequence number.

    Local writes also stamp ``updated_at``/``updated_by``; ``updated_at`` never
    goes backwards for a row, so a local edit always supersedes the version it
    was made from even if the clock was set back.
    """

    def __init__(
        self,
        path: Path | str,
        device_id: str,
        clock: Callable[[], int] = lambda: time.time_ns() // 1_000_000,
    ):
        self._db = sqlite3.connect(path, isolation_level=None, check_same_thread=False, timeout=10)
        self._db.row_factory = sqlite3.Row
        self._db.execute("PRAGMA journal_mode = WAL")
        self._db.executescript(resources.files(__package__).joinpath("schema.sql").read_text())
        migrate(self._db)
        self._device_id = device_id
        self._clock = clock
        with self.transaction():
            if self._meta("server_id") is None:
                self._set_meta("server_id", str(uuid.uuid4()))
                self._set_meta("last_seq", "0")

    def close(self) -> None:
        self._db.close()

    @property
    def server_id(self) -> str:
        server_id = self._meta("server_id")
        assert server_id is not None, "server_id is created in __init__"
        return server_id

    @property
    def last_seq(self) -> int:
        return int(self._meta("last_seq") or 0)

    @contextmanager
    def transaction(self) -> Iterator[None]:
        """Group writes atomically. Nested use joins the outer transaction."""
        if self._db.in_transaction:
            yield
            return
        self._db.execute("BEGIN IMMEDIATE")
        try:
            yield
        except BaseException:
            self._db.execute("ROLLBACK")
            raise
        self._db.execute("COMMIT")

    # Queries

    def search(self, query: str = "", location: Location | None = None) -> list[Book]:
        """Title-ordered non-deleted books; ``query`` is a case-insensitive substring
        of title, subtitle, authors, publisher or ISBNs."""
        q = query.strip()
        rows = self._db.execute(
            """
            SELECT * FROM book
            WHERE deleted = 0
              AND (:loc IS NULL OR location = :loc)
              AND (:q = ''
                   OR title LIKE '%' || :q || '%'
                   OR subtitle LIKE '%' || :q || '%'
                   OR authors LIKE '%' || :q || '%'
                   OR publisher LIKE '%' || :q || '%'
                   OR isbn13 LIKE '%' || :q || '%'
                   OR isbn10 LIKE '%' || :q || '%')
            ORDER BY title COLLATE NOCASE, id
            """,
            {"loc": location.value if location else None, "q": q},
        )
        return [_from_row(r) for r in rows]

    def get(self, book_id: str, include_deleted: bool = False) -> Book | None:
        row = self._db.execute("SELECT * FROM book WHERE id = ?", (book_id,)).fetchone()
        book = _from_row(row) if row else None
        return book if book and (include_deleted or not book.deleted) else None

    def find_duplicates(self, isbn13: str | None, upc: str | None) -> list[Book]:
        """Non-deleted books with the same ISBN-13 or UPC, for duplicate warnings."""
        if isbn13 is None and upc is None:
            return []
        rows = self._db.execute("SELECT * FROM book WHERE deleted = 0 AND (isbn13 = ? OR upc = ?)", (isbn13, upc))
        return [_from_row(r) for r in rows]

    def changed_since(self, seq: int, limit: int) -> list[Book]:
        """Rows (including tombstones) written after sequence ``seq``, oldest first."""
        rows = self._db.execute("SELECT * FROM book WHERE server_seq > ? ORDER BY server_seq LIMIT ?", (seq, limit))
        return [_from_row(r) for r in rows]

    # Local edits

    def add(self, draft: BookDraft, book_id: str | None = None) -> Book:
        """Add a new book; ``book_id`` keeps an id from an imported file."""
        now = self._clock()
        book = Book(
            id=book_id or str(uuid.uuid4()),
            title=draft.title.strip(),
            subtitle=_clean(draft.subtitle),
            authors=tuple(a.strip() for a in draft.authors if a.strip()),
            publisher=draft.publisher.strip(),
            published_year=draft.published_year,
            isbn13=draft.isbn13,
            isbn10=draft.isbn10,
            upc=draft.upc,
            page_count=draft.page_count,
            cover_url=draft.cover_url,
            location=draft.location,
            location_detail=_clean(draft.location_detail),
            sub_location=draft.sub_location,
            notes=_clean(draft.notes),
            source=draft.source,
            created_at=now,
            updated_at=now,
            updated_by=self._device_id,
        )
        return self._save(book)

    def update(self, edited: Book, undelete: bool = False) -> Book:
        """Save user edits to an existing book; identity, creation and sync fields are ignored.

        ``undelete`` also brings back a deleted book (used when an imported row names it).
        """
        with self.transaction():
            current = self.get(edited.id, include_deleted=True)
            if current is None:
                raise InvalidBook(RejectReason.INVALID_ID)
            return self._save(
                edited.with_changes(
                    created_at=current.created_at,
                    updated_at=self._next_timestamp(current),
                    updated_by=self._device_id,
                    deleted=current.deleted and not undelete,
                )
            )

    def delete(self, book_id: str) -> bool:
        """Mark a book deleted. Returns False when no such book exists."""
        with self.transaction():
            current = self.get(book_id, include_deleted=True)
            if current is None:
                return False
            self.store(
                current.with_changes(
                    updated_at=self._next_timestamp(current),
                    updated_by=self._device_id,
                    deleted=True,
                )
            )
            return True

    def import_version(self, book: Book) -> str:
        """Store a backed-up version unless the library already has it or a newer one.

        Returns ``added``, ``updated`` or ``unchanged`` (docs/exchange.md section 1).
        """
        with self.transaction():
            current = self.get(book.id, include_deleted=True)
            if current is None:
                self.store(book)
                return "added"
            if compare_versions(book.updated_at, book.updated_by, current.updated_at, current.updated_by) > 0:
                self.store(book)
                return "updated"
            return "unchanged"

    # Low-level write used by local edits and sync merge

    def store(self, book: Book) -> Book:
        """Write ``book`` as-is apart from assigning the next sequence number."""
        with self.transaction():
            seq = self.last_seq + 1
            self._set_meta("last_seq", str(seq))
            stored = book.with_changes(server_seq=seq)
            values = stored.to_wire(include_server_seq=True)
            values["authors"] = json.dumps(values["authors"], ensure_ascii=False)
            values["deleted"] = int(values["deleted"])
            self._db.execute(
                f"INSERT OR REPLACE INTO book ({', '.join(_COLUMNS)}) "
                f"VALUES ({', '.join(':' + c for c in _COLUMNS)})",
                values,
            )
            return stored

    def _save(self, book: Book) -> Book:
        reason = validate(book.to_wire())
        if reason is not None:
            raise InvalidBook(reason)
        return self.store(book)

    def _next_timestamp(self, current: Book) -> int:
        return max(self._clock(), current.updated_at + 1)

    def _meta(self, key: str) -> str | None:
        row = self._db.execute("SELECT value FROM sync_meta WHERE key = ?", (key,)).fetchone()
        return row[0] if row else None

    def _set_meta(self, key: str, value: str) -> None:
        self._db.execute("INSERT OR REPLACE INTO sync_meta (key, value) VALUES (?, ?)", (key, value))


def migrate(db: sqlite3.Connection) -> None:
    """Brings a library made by an older version up to the current schema.

    ``CREATE TABLE IF NOT EXISTS`` leaves an existing table alone, so columns
    added in later schema versions are added here. Each step checks the table
    itself, so running it again is harmless.
    """
    columns = {row[1] for row in db.execute("PRAGMA table_info(book)")}
    if "sub_location" not in columns:  # schema version 2
        db.execute("ALTER TABLE book ADD COLUMN sub_location TEXT")


def _clean(text: str | None) -> str | None:
    if text is None:
        return None
    return text.strip() or None


def _from_row(row: sqlite3.Row) -> Book:
    return Book(
        id=row["id"],
        title=row["title"],
        subtitle=row["subtitle"],
        authors=tuple(json.loads(row["authors"])),
        publisher=row["publisher"],
        published_year=row["published_year"],
        isbn13=row["isbn13"],
        isbn10=row["isbn10"],
        upc=row["upc"],
        page_count=row["page_count"],
        cover_url=row["cover_url"],
        location=Location(row["location"]),
        location_detail=row["location_detail"],
        sub_location=row["sub_location"],
        notes=row["notes"],
        source=BookSource(row["source"]),
        created_at=row["created_at"],
        updated_at=row["updated_at"],
        updated_by=row["updated_by"],
        deleted=bool(row["deleted"]),
        server_seq=row["server_seq"],
    )
