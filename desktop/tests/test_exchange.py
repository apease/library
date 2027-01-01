"""Import and export: shared vectors (docs/exchange.md) and round trips."""

import json

import pytest
from conftest import load_vectors

from library_desktop.data import Book, BookRepository, Location
from library_desktop.data.exchange import FileError, export_csv, export_json, import_csv, import_json

V = load_vectors("exchange")


@pytest.fixture
def repo(tmp_path):
    r = BookRepository(tmp_path / "db", V["device_id"], clock=lambda: V["now"])
    for record in V["library"]:
        book = Book.from_wire({**V["defaults"], **record})
        assert isinstance(book, Book)
        r.store(book)
    yield r
    r.close()


def check_after(repo, expected):
    books = repo.search()
    assert [b.title for b in books] == [e["title"] for e in expected]
    for book, want in zip(books, expected):
        wire = book.to_wire()
        for key, value in want.items():
            assert wire[key] == value, (book.title, key)


def test_export_csv_is_byte_exact(repo):
    assert export_csv(repo.search()) == V["export"]["csv"]


def test_export_json(repo):
    data = json.loads(export_json(repo.search(), V["now"]))
    assert (data["format"], data["version"], data["exported_at"]) == ("home-library", 1, V["now"])
    assert [b["id"] for b in data["books"]] == V["export"]["json_books"]
    by_id = {r["id"]: {**V["defaults"], **r} for r in V["library"]}
    assert all(b == by_id[b["id"]] for b in data["books"])


@pytest.mark.parametrize("case", V["import_csv"], ids=lambda c: c["name"])
def test_import_csv(repo, case):
    location = Location(case["default_location"])
    if "file_error" in case:
        with pytest.raises(FileError) as err:
            import_csv(repo, case["text"], location, case["default_location_detail"], case["default_sub_location"])
        assert err.value.code == case["file_error"]
        return
    report = import_csv(repo, case["text"], location, case["default_location_detail"], case["default_sub_location"])
    exp = case["expected"]
    assert (report.added, report.updated, report.unchanged, report.errors) == (
        exp["added"],
        exp["updated"],
        exp["unchanged"],
        exp["errors"],
    )
    check_after(repo, exp["books_after"])


@pytest.mark.parametrize("case", V["import_json"], ids=lambda c: c["name"])
def test_import_json(repo, case):
    if "file_error" in case:
        with pytest.raises(FileError) as err:
            import_json(repo, case["text"])
        assert err.value.code == case["file_error"]
        return
    report = import_json(repo, case["text"])
    exp = case["expected"]
    assert (report.added, report.updated, report.unchanged, report.errors) == (
        exp["added"],
        exp["updated"],
        exp["unchanged"],
        exp["errors"],
    )
    check_after(repo, exp["books_after"])


def test_json_backup_restores_into_an_empty_library(repo, tmp_path):
    backup = export_json(repo.search(), V["now"])
    fresh = BookRepository(tmp_path / "fresh", "other")
    report = import_json(fresh, backup)
    assert report.added == 3
    assert [b.to_wire() for b in fresh.search()] == [b.to_wire() for b in repo.search()]
    assert import_json(fresh, backup).unchanged == 3
    fresh.close()


def test_csv_round_trip_into_an_empty_library_keeps_ids_and_fields(repo, tmp_path):
    fresh = BookRepository(tmp_path / "fresh", "other")
    report = import_csv(fresh, export_csv(repo.search()), Location.HOME, None)
    assert report.added == 3 and not report.errors
    keys = [c for c in ("id", "title", "subtitle", "authors", "publisher", "published_year", "isbn13", "isbn10", "upc",
                        "page_count", "location", "location_detail", "notes", "cover_url")]  # fmt: skip
    assert [{k: b.to_wire()[k] for k in keys} for b in fresh.search()] == [
        {k: b.to_wire()[k] for k in keys} for b in repo.search()
    ]
    fresh.close()


def test_report_summary():
    from library_desktop.data.exchange import ImportReport

    assert ImportReport(2, 1, 0, [{"row": 3}]).summary() == "2 added, 1 updated, 0 unchanged, 1 skipped with problems"
