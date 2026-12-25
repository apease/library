import json
import os
import urllib.parse

import pytest
from conftest import SPEC

from library_desktop.data import Location
from library_desktop.lookup import CoverQuery, LookupService, OcrLine, ProviderError, build_query
from library_desktop.lookup.service import http_fetch


def load(path):
    return json.loads((SPEC / "fixtures" / path).read_text(encoding="utf-8"))


class FakeNet:
    """Serves fixtures by URL prefix and records requests."""

    def __init__(self, routes):
        self.routes = routes
        self.requests = []

    def __call__(self, url):
        self.requests.append(url)
        for prefix, response in self.routes.items():
            if url.startswith(prefix):
                if isinstance(response, Exception):
                    raise response
                return response
        raise AssertionError(f"unexpected request {url}")


OL_ISBN = "https://openlibrary.org/api/books?bibkeys=ISBN:"
OL_SEARCH = "https://openlibrary.org/search.json?"
GB = "https://www.googleapis.com/books/v1/volumes?"


def test_complete_open_library_hit_skips_google():
    net = FakeNet({OL_ISBN: load("openlibrary/books-9780262033848.json")})
    found = LookupService(net, google_books_key="k").by_isbn("9780262033848")
    assert found.publisher == "The MIT Press"
    assert len(net.requests) == 1


def test_not_found_without_key_asks_only_open_library():
    net = FakeNet({OL_ISBN: {}})
    assert LookupService(net).by_isbn("9781937873998") is None
    assert len(net.requests) == 1


def test_google_fills_when_open_library_misses():
    net = FakeNet({OL_ISBN: {}, GB: load("googlebooks/isbn-9780262033848.json")})
    found = LookupService(net, google_books_key="secret").by_isbn("9780262033848")
    assert found.source.value == "googlebooks" and found.page_count == 1313
    assert "key=secret" in net.requests[1]


def test_google_result_for_another_isbn_is_ignored():
    net = FakeNet({OL_ISBN: {}, GB: load("googlebooks/isbn-9780262033848.json")})
    assert LookupService(net, google_books_key="k").by_isbn("9780140449136") is None


def test_one_provider_failing_is_tolerated():
    net = FakeNet({OL_ISBN: ProviderError("down"), GB: load("googlebooks/isbn-9780262033848.json")})
    assert LookupService(net, google_books_key="k").by_isbn("9780262033848").title == "Introduction to Algorithms"


def test_all_providers_failing_raises():
    with pytest.raises(ProviderError):
        LookupService(FakeNet({OL_ISBN: ProviderError("down")})).by_isbn("9780262033848")


def test_cover_search_sends_each_search_and_ranks():
    net = FakeNet({OL_SEARCH: load("openlibrary/search-introduction-to-algorithms-cormen.json")})
    query = build_query([OcrLine("THOMAS H. CORMEN", 95), OcrLine("ALGORITHMS", 90), OcrLine("INTRODUCTION TO", 40)])
    results = LookupService(net).search_cover(query)
    sent = [urllib.parse.parse_qs(urllib.parse.urlsplit(r).query)["q"][0] for r in net.requests]
    assert sent == ["thomas cormen algorithms", "thomas cormen", "algorithms"]
    assert results[0].work_key == "OL4781294W"
    assert len({r.work_key for r in results}) == len(results)


def test_cover_search_survives_some_failed_requests():
    class Flaky(FakeNet):
        def __call__(self, url):
            if "q=thomas+cormen&" in url:
                raise ProviderError("timeout")
            return super().__call__(url)

    net = Flaky({OL_SEARCH: load("openlibrary/search-introduction-to-algorithms-cormen.json")})
    query = build_query([OcrLine("THOMAS H. CORMEN", 95), OcrLine("ALGORITHMS", 90)])
    assert LookupService(net).search_cover(query)
    with pytest.raises(ProviderError):
        LookupService(FakeNet({OL_SEARCH: ProviderError("down")})).search_cover(query)


def test_editions_of_work_and_draft():
    editions_url = "https://openlibrary.org/works/OL4781294W/editions.json"
    net = FakeNet({editions_url: load("openlibrary/editions-OL4781294W.json")})
    service = LookupService(net)
    search = FakeNet({OL_SEARCH: load("openlibrary/search-introduction-to-algorithms-cormen.json")})
    work = LookupService(search).search_cover(CoverQuery.typed("Introduction to Algorithms Cormen"))[0]
    editions = service.editions(work)
    assert len(editions) == 8 and editions[1].isbn13 == "9780262046305"
    draft = editions[1].to_draft(Location.LOANED, "Bob", upc=None)
    assert draft.authors == work.authors and draft.location_detail == "Bob"
    assert service.editions(editions[0]) == [editions[0]]


@pytest.mark.skipif(not os.environ.get("LIBRARY_LIVE_TESTS"), reason="set LIBRARY_LIVE_TESTS=1 to hit the real APIs")
def test_live_open_library():
    service = LookupService(http_fetch)
    book = service.by_isbn("9780262033848")
    assert book is not None and "Algorithms" in book.title
    assert service.search_cover(CoverQuery.typed("Crime and Punishment Dostoevsky"))


class _Handler:
    """Minimal local HTTP server answering a fixed sequence of (status, body) pairs."""

    @staticmethod
    def serve(responses):
        import http.server
        import threading

        queue = list(responses)
        seen = []

        class H(http.server.BaseHTTPRequestHandler):
            def do_GET(self):  # noqa: N802 - http.server API
                seen.append(self.headers.get("User-Agent"))
                status, body = queue.pop(0)
                self.send_response(status)
                self.end_headers()
                self.wfile.write(body.encode())

            def log_message(self, *args):
                pass

        server = http.server.HTTPServer(("127.0.0.1", 0), H)
        threading.Thread(target=server.serve_forever, daemon=True).start()
        return server, seen


def test_http_fetch_maps_errors():
    server, seen = _Handler.serve([(200, '{"ok": 1}'), (429, "{}"), (200, "<html>"), (200, "[1]")])
    url = f"http://127.0.0.1:{server.server_address[1]}/x"
    try:
        assert http_fetch(url) == {"ok": 1}
        assert seen[0].startswith("HomeLibrary/")
        for _ in range(3):
            with pytest.raises(ProviderError):
                http_fetch(url)
    finally:
        server.shutdown()
