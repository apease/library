import pytest
from fakes import OL_EDITIONS, OL_ISBN, OL_SEARCH, FakeNet, fixture

from library_desktop.data import Book, BookRepository, Location, SettingsStore
from library_desktop.data.pending import PendingLookups
from library_desktop.flows import cover, scan
from library_desktop.flows.form import BookForm, location_text
from library_desktop.flows.pending import retry_pending
from library_desktop.lookup import OcrLine, ProviderError, classify


@pytest.fixture
def env(tmp_path):
    settings = SettingsStore(tmp_path / "settings.json")
    pending = PendingLookups(tmp_path / "pending.json")
    books = BookRepository(tmp_path / "db", "desk-1")
    net = FakeNet()
    yield settings, pending, books, net
    books.close()


def test_form_validation_and_draft():
    form = BookForm(title="Emma", authors=" Jane Austen ;; Someone ", isbn="0-14-044913-2", year="1815", pages="474")
    assert form.errors() == {}
    draft = form.to_draft()
    assert (
        draft.authors == ("Jane Austen", "Someone") and draft.isbn13 == "9780140449136" and draft.published_year == 1815
    )
    bad = BookForm(title=" ", year="18x", pages="0", isbn="123", upc="070999602005", location=Location.LOANED)
    assert set(bad.errors()) == {"title", "year", "pages", "isbn", "upc", "location"}
    assert form.with_changes(location=Location.WORK, location_detail="stale").to_draft().location_detail is None


def test_form_apply_to_keeps_identity():
    book = Book(id="x", title="Old", location=Location.HOME, created_at=1, updated_at=2, updated_by="d", server_seq=9)
    edited = BookForm(title="New", location=Location.OTHER, location_detail="Attic").apply_to(book)
    assert (edited.id, edited.server_seq, edited.title, edited.location_detail) == ("x", 9, "New", "Attic")
    assert BookForm.from_book(edited).location_detail == "Attic"
    assert location_text(Location.LOANED, "Bob") == "Loaned: Bob" and location_text(Location.HOME, "x") == "Home"


def test_scanned_isbn_uses_default_location(env):
    settings, pending, _, net = env
    settings.set_default_location(Location.RANCH, None)
    net.routes[OL_ISBN] = fixture("openlibrary/books-9780262033848.json")
    flow = scan.ScanFlow(settings, pending, net.service())
    isbn = flow.on_barcode(classify("EAN_13", "9780262033848"))
    assert isbn == "9780262033848" and isinstance(flow.state, scan.LookingUp)
    assert flow.on_barcode(classify("EAN_13", "9780140449136")) is None
    state = flow.look_up(isbn)
    assert isinstance(state, scan.Found)
    assert state.draft.title == "Introduction to Algorithms" and state.draft.location is Location.RANCH


def test_upc_then_isbn_keeps_upc(env):
    settings, pending, _, net = env
    net.routes[OL_ISBN] = fixture("openlibrary/books-9780140449136.json")
    flow = scan.ScanFlow(settings, pending, net.service())
    assert flow.on_barcode(classify("UPC_A", "070999602004")) is None
    assert flow.state == scan.UpcOnly("070999602004")
    state = flow.look_up(flow.on_barcode(classify("EAN_13", "9780140449136")))
    assert state.draft.upc == "070999602004"


def test_hints_for_bad_barcodes(env):
    settings, pending, _, net = env
    flow = scan.ScanFlow(settings, pending, net.service())
    flow.on_barcode(classify("EAN_13", "9780262033847"))
    assert "Couldn't read" in flow.state.hint
    flow.on_barcode(classify("EAN_13", "5901234123457"))
    assert "isn't a book" in flow.state.hint
    assert flow.on_typed_isbn("12345") is None


def test_failed_lookup_saved_and_retried(env):
    settings, pending, books, net = env
    net.routes[OL_ISBN] = ProviderError("offline")
    flow = scan.ScanFlow(settings, pending, net.service())
    assert isinstance(flow.look_up(flow.on_typed_isbn("978-0-262-03384-8")), scan.Failed)
    flow.save_for_later()
    assert flow.state.saved and pending.isbns() == ["9780262033848"]
    report = retry_pending(pending, books, settings, net.service())
    assert report.still_waiting == 1 and pending.isbns() == ["9780262033848"]
    net.routes[OL_ISBN] = fixture("openlibrary/books-9780262033848.json")
    report = retry_pending(pending, books, settings, net.service())
    assert report.message() == "Added 1 book" and pending.isbns() == []
    assert [b.title for b in books.search()] == ["Introduction to Algorithms"]


def test_not_found_then_manual_entry(env):
    settings, pending, _, net = env
    net.routes[OL_ISBN] = {}
    flow = scan.ScanFlow(settings, pending, net.service())
    assert isinstance(flow.look_up(flow.on_typed_isbn("9781937873998")), scan.NotFound)
    draft = flow.enter_manually()
    assert draft.isbn13 == "9781937873998" and draft.title == ""


def test_cover_flow_from_ocr_to_edition(env):
    settings, _, _, net = env
    net.routes[OL_SEARCH] = fixture("openlibrary/search-introduction-to-algorithms-cormen.json")
    net.routes[OL_EDITIONS] = fixture("openlibrary/editions-OL4781294W.json")
    flow = cover.CoverFlow(settings, net.service())
    q = flow.on_ocr([OcrLine("THOMAS H. CORMEN", 95), OcrLine("INTRODUCTION TO", 40), OcrLine("ALGORITHMS", 90)])
    assert q == cover.Query("THOMAS H. CORMEN ALGORITHMS")
    assert flow.evidence == ("THOMAS H. CORMEN", "INTRODUCTION TO", "ALGORITHMS")
    results = flow.search(q.text)
    assert len(net.requests) == 3
    editions = flow.choose(results.candidates[0])
    found = flow.choose(editions.editions[1])
    assert found.draft.isbn13 == "9780262046305" and len(found.draft.authors) == 4
    assert flow.back() is False


def test_cover_back_and_failures(env):
    settings, _, _, net = env
    net.routes[OL_SEARCH] = ProviderError("down")
    flow = cover.CoverFlow(settings, net.service())
    assert flow.on_ocr([]) == cover.Query("", no_text=True)
    assert isinstance(flow.search("Dune"), cover.Failed)
    assert flow.back() and flow.state == cover.Query("Dune")
    assert flow.back() and flow.state == cover.Capture()
    assert not flow.back()
    assert flow.enter_manually(flow.search("Dune Herbert").query).title == "Dune Herbert"


def test_cover_edited_search_keeps_ocr_evidence(env):
    settings, _, _, net = env
    net.routes[OL_SEARCH] = fixture("openlibrary/search-introduction-to-algorithms-cormen.json")
    flow = cover.CoverFlow(settings, net.service())
    flow.on_ocr([OcrLine("WKAZZ rE", 99), OcrLine("THOMAS H. CORMEN", 40)])
    results = flow.search("introduction algorithms")
    assert len(net.requests) == 1 and "q=introduction+algorithms" in net.requests[0]
    assert results.query.evidence == ("WKAZZ rE", "THOMAS H. CORMEN", "introduction algorithms")
    assert results.candidates[0].work_key == "OL4781294W"
    draft = flow.use_work(results.candidates[0])
    assert draft.title == "Introduction to Algorithms" and draft.isbn13 is None
