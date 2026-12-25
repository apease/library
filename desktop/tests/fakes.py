"""Shared test doubles."""

import json

from conftest import SPEC

from library_desktop.lookup import LookupService, ProviderError

OL_ISBN = "https://openlibrary.org/api/books?bibkeys=ISBN:"
OL_SEARCH = "https://openlibrary.org/search.json?"
OL_EDITIONS = "https://openlibrary.org/works/"


def fixture(path: str):
    return json.loads((SPEC / "fixtures" / path).read_text(encoding="utf-8"))


class FakeNet:
    """Serves responses by URL prefix; an exception value is raised instead."""

    def __init__(self, routes=None):
        self.routes = dict(routes or {})
        self.requests = []

    def __call__(self, url):
        self.requests.append(url)
        for prefix, response in self.routes.items():
            if url.startswith(prefix):
                if isinstance(response, Exception):
                    raise response
                return response
        raise ProviderError(f"no route for {url}")

    def service(self, key=None) -> LookupService:
        return LookupService(self, google_books_key=key)
