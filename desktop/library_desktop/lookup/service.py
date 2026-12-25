"""Network lookups (docs/lookup.md sections 3, 4.3 and 6.2)."""

import json
import urllib.error
import urllib.parse
import urllib.request
from typing import Any, Callable

from . import googlebooks, openlibrary
from .candidate import Candidate
from .cover import CoverQuery, rank

USER_AGENT = "HomeLibrary/0.1 (personal book catalogue app)"
TIMEOUT_S = 10

#: Fetches a URL and returns parsed JSON, raising ``ProviderError`` on failure.
Fetcher = Callable[[str], Any]


class ProviderError(Exception):
    """A provider could not be reached or returned something unusable."""


def http_fetch(url: str) -> Any:
    request = urllib.request.Request(url, headers={"User-Agent": USER_AGENT, "Accept": "application/json"})
    try:
        with urllib.request.urlopen(request, timeout=TIMEOUT_S) as response:
            data = json.loads(response.read().decode("utf-8"))
    except (urllib.error.URLError, TimeoutError, ValueError) as err:
        raise ProviderError(str(err)) from err
    if not isinstance(data, dict):
        raise ProviderError(f"unexpected response from {urllib.parse.urlsplit(url).hostname}")
    return data


class LookupService:
    """Finds books with Open Library, and with Google Books when ``google_books_key`` is set."""

    def __init__(self, fetch: Fetcher = http_fetch, google_books_key: str | None = None):
        self._fetch = fetch
        self._key = google_books_key

    def by_isbn(self, isbn13: str) -> Candidate | None:
        """Exact edition for an ISBN-13, merged across providers; None when not found.

        Raises ``ProviderError`` only when no provider could be asked successfully.
        """
        errors: list[ProviderError] = []
        primary = self._try(lambda: openlibrary.parse_isbn(self._fetch(openlibrary.isbn_url(isbn13)), isbn13), errors)
        if primary is not None and primary.is_complete:
            return primary
        secondary = None
        if self._key:
            url = _url(googlebooks.VOLUMES, googlebooks.isbn_params(isbn13, self._key))
            found = self._try(lambda: googlebooks.parse_volumes(self._fetch(url)), errors)
            secondary = next((c for c in found or [] if c.isbn13 == isbn13), None)
        if primary is None and secondary is None and len(errors) == self._provider_count:
            raise errors[0]
        return merge(primary, secondary)

    def search_cover(self, query: CoverQuery) -> list[Candidate]:
        """Ranked candidates for a cover query. Raises ``ProviderError`` only when every request failed."""
        errors: list[ProviderError] = []
        attempts = 0
        found: list[Candidate] = []
        searches = query.searches
        for search in searches:
            attempts += 1
            found += (
                self._try(lambda s=search: openlibrary.parse_search(self._fetch(openlibrary.search_url(s))), errors)
                or []
            )
        if self._key and searches:
            attempts += 1
            url = _url(googlebooks.VOLUMES, googlebooks.search_params(searches[0], self._key))
            found += self._try(lambda: googlebooks.parse_volumes(self._fetch(url)), errors) or []
        if attempts and len(errors) == attempts:
            raise errors[0]
        return rank(query, found)

    def editions(self, work: Candidate) -> list[Candidate]:
        """Edition candidates for a work-level candidate."""
        if work.work_key is None:
            return [work]
        return openlibrary.parse_editions(self._fetch(openlibrary.editions_url(work.work_key)), work.authors)

    @property
    def _provider_count(self) -> int:
        return 2 if self._key else 1

    @staticmethod
    def _try(call: Callable[[], Any], errors: list[ProviderError]) -> Any:
        try:
            return call()
        except ProviderError as err:
            errors.append(err)
            return None


def merge(primary: Candidate | None, secondary: Candidate | None) -> Candidate | None:
    if primary is None:
        return secondary
    if secondary is None:
        return primary
    return primary.filled_from(secondary)


def _url(base: str, params: dict[str, str]) -> str:
    return base + "?" + urllib.parse.urlencode(params)
