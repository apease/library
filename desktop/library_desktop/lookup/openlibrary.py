"""Open Library response parsing (docs/lookup.md section 4)."""

from typing import Any

from ..data.book import BookSource
from ..data.isbn import is_valid_isbn10, is_valid_isbn13, normalize
from .candidate import Candidate, authors_of, clean, int_or_none, year_of

BASE = "https://openlibrary.org"
_COVER = "https://covers.openlibrary.org/b/id/{}-M.jpg"


def isbn_url(isbn13: str) -> str:
    return f"{BASE}/api/books?bibkeys=ISBN:{isbn13}&format=json&jscmd=data"


def search_params(title: str, author: str | None) -> dict[str, str]:
    params = {"title": title}
    if author:
        params["author"] = author
    params["limit"] = "10"
    params["fields"] = "key,title,subtitle,author_name,first_publish_year,cover_i"
    return params


def editions_url(work_key: str) -> str:
    return f"{BASE}/works/{work_key}/editions.json?limit=50"


def parse_isbn(data: Any, isbn13: str) -> Candidate | None:
    record = data.get(f"ISBN:{isbn13}") if isinstance(data, dict) else None
    if not isinstance(record, dict) or not (title := clean(record.get("title"))):
        return None
    cover = record.get("cover")
    number = normalize(isbn13)
    return Candidate(
        title=title,
        subtitle=clean(record.get("subtitle")),
        authors=authors_of(_names(record.get("authors"))),
        publisher=clean(next(iter(_names(record.get("publishers"))), None)) or "",
        published_year=year_of(record.get("publish_date")),
        isbn13=number.isbn13 if number else None,
        isbn10=number.isbn10 if number else None,
        page_count=int_or_none(record.get("number_of_pages")),
        cover_url=_https(clean(cover.get("medium"))) if isinstance(cover, dict) else None,
        source=BookSource.OPEN_LIBRARY,
    )


def parse_search(data: Any) -> list[Candidate]:
    docs = data.get("docs") if isinstance(data, dict) else None
    out = []
    for doc in docs if isinstance(docs, list) else []:
        if not isinstance(doc, dict) or not (title := clean(doc.get("title"))):
            continue
        key = clean(doc.get("key"))
        cover_id = int_or_none(doc.get("cover_i"))
        out.append(
            Candidate(
                title=title,
                subtitle=clean(doc.get("subtitle")),
                authors=authors_of(doc.get("author_name")),
                published_year=int_or_none(doc.get("first_publish_year")),
                cover_url=_COVER.format(cover_id) if cover_id and cover_id > 0 else None,
                work_key=key.removeprefix("/works/") if key else None,
                source=BookSource.OPEN_LIBRARY,
            )
        )
    return out


def parse_editions(data: Any, work_authors: tuple[str, ...]) -> list[Candidate]:
    entries = data.get("entries") if isinstance(data, dict) else None
    out: list[Candidate] = []
    seen: set[str] = set()
    for entry in entries if isinstance(entries, list) else []:
        if not isinstance(entry, dict) or not (title := clean(entry.get("title"))):
            continue
        isbn13, isbn10 = _edition_isbns(entry)
        if isbn13 is not None:
            if isbn13 in seen:
                continue
            seen.add(isbn13)
        publishers = entry.get("publishers")
        covers = entry.get("covers")
        cover_id = int_or_none(covers[0]) if isinstance(covers, list) and covers else None
        out.append(
            Candidate(
                title=title,
                subtitle=clean(entry.get("subtitle")),
                authors=work_authors,
                publisher=(clean(publishers[0]) if isinstance(publishers, list) and publishers else None) or "",
                published_year=year_of(entry.get("publish_date")),
                isbn13=isbn13,
                isbn10=isbn10,
                page_count=int_or_none(entry.get("number_of_pages")),
                cover_url=_COVER.format(cover_id) if cover_id and cover_id > 0 else None,
                source=BookSource.OPEN_LIBRARY,
            )
        )
    return out


def _edition_isbns(entry: dict) -> tuple[str | None, str | None]:
    def first_valid(key: str, check) -> str | None:
        values = entry.get(key)
        for v in values if isinstance(values, list) else []:
            if isinstance(v, str) and check(v.strip().upper()):
                return v.strip().upper()
        return None

    raw13 = first_valid("isbn_13", is_valid_isbn13)
    raw10 = first_valid("isbn_10", is_valid_isbn10)
    number = normalize(raw13 or raw10 or "")
    if number is None:
        return None, None
    return number.isbn13, raw10 or number.isbn10


def _names(items: Any) -> list[Any]:
    """The ``name`` of each object in a list such as ``authors`` or ``publishers``."""
    return [i.get("name") for i in items if isinstance(i, dict)] if isinstance(items, list) else []


def _https(url: str | None) -> str | None:
    if url and url.startswith("http://"):
        return "https://" + url[len("http://") :]
    return url
