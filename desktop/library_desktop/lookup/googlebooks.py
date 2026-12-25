"""Google Books response parsing (docs/lookup.md section 5). Used only with an API key."""

from typing import Any

from ..data.book import BookSource
from ..data.isbn import is_valid_isbn10, is_valid_isbn13, normalize
from .candidate import Candidate, authors_of, clean, int_or_none, year_of

VOLUMES = "https://www.googleapis.com/books/v1/volumes"


def isbn_params(isbn13: str, key: str) -> dict[str, str]:
    return {"q": f"isbn:{isbn13}", "key": key}


def search_params(title: str, author: str | None, key: str) -> dict[str, str]:
    q = f"intitle:{title}" + (f" inauthor:{author}" if author else "")
    return {"q": q, "maxResults": "10", "key": key}


def parse_volumes(data: Any) -> list[Candidate]:
    items = data.get("items") if isinstance(data, dict) else None
    out = []
    for item in items if isinstance(items, list) else []:
        info = item.get("volumeInfo") if isinstance(item, dict) else None
        if not isinstance(info, dict) or not (title := clean(info.get("title"))):
            continue
        isbn13, isbn10 = _isbns(info.get("industryIdentifiers"))
        links = info.get("imageLinks")
        thumb = clean(links.get("thumbnail")) if isinstance(links, dict) else None
        if thumb and thumb.startswith("http://"):
            thumb = "https://" + thumb[len("http://") :]
        out.append(
            Candidate(
                title=title,
                subtitle=clean(info.get("subtitle")),
                authors=authors_of(info.get("authors")),
                publisher=clean(info.get("publisher")) or "",
                published_year=year_of(info.get("publishedDate")),
                isbn13=isbn13,
                isbn10=isbn10,
                page_count=int_or_none(info.get("pageCount")),
                cover_url=thumb,
                source=BookSource.GOOGLE_BOOKS,
            )
        )
    return out


def _isbns(identifiers: Any) -> tuple[str | None, str | None]:
    raw13 = raw10 = None
    for ident in identifiers if isinstance(identifiers, list) else []:
        if not isinstance(ident, dict) or not isinstance(value := ident.get("identifier"), str):
            continue
        value = value.strip().upper()
        if ident.get("type") == "ISBN_13" and raw13 is None and is_valid_isbn13(value):
            raw13 = value
        elif ident.get("type") == "ISBN_10" and raw10 is None and is_valid_isbn10(value):
            raw10 = value
    number = normalize(raw13 or raw10 or "")
    if number is None:
        return None, None
    return number.isbn13, raw10 or number.isbn10
