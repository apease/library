import sqlite3

import pytest

from library_desktop.data import BookDraft, BookRepository, BookSource, InvalidBook, Location, RejectReason

ALGORITHMS = BookDraft(
    title=" Introduction to Algorithms ",
    authors=("Thomas H. Cormen", " ", "Charles E. Leiserson"),
    publisher="The MIT Press",
    isbn13="9780262033848",
    isbn10="0262033844",
    location=Location.HOME,
    source=BookSource.OPEN_LIBRARY,
)


class Clock:
    def __init__(self, now: int = 1_000):
        self.now = now

    def __call__(self) -> int:
        return self.now


@pytest.fixture
def clock():
    return Clock()


@pytest.fixture
def repo(tmp_path, clock):
    r = BookRepository(tmp_path / "library.db", "desk-1", clock)
    yield r
    r.close()


def test_add_stamps_and_normalises(repo):
    book = repo.add(ALGORITHMS)
    assert book.title == "Introduction to Algorithms"
    assert book.authors == ("Thomas H. Cormen", "Charles E. Leiserson")
    assert (book.created_at, book.updated_at, book.updated_by) == (1_000, 1_000, "desk-1")
    assert book.server_seq == 1
    assert repo.get(book.id) == book
    assert repo.last_seq == 1


def test_unicode_authors_round_trip(repo):
    fyodor = "\u0424\u0451\u0434\u043e\u0440"
    book = repo.add(BookDraft(title="Crime and Punishment", authors=(fyodor,), location=Location.HOME))
    assert repo.get(book.id).authors == (fyodor,)


def test_loaned_requires_detail(repo):
    with pytest.raises(InvalidBook) as err:
        repo.add(BookDraft(title="X", location=Location.LOANED, location_detail="  "))
    assert err.value.reason is RejectReason.MISSING_LOCATION_DETAIL
    assert repo.search() == []
    assert repo.last_seq == 0
    assert repo.add(BookDraft(title="X", location=Location.LOANED, location_detail="Alice")).location_detail == "Alice"


def test_bad_isbn_rejected(repo):
    with pytest.raises(InvalidBook) as err:
        repo.add(BookDraft(title="X", isbn13="9780262033849", location=Location.HOME))
    assert err.value.reason is RejectReason.INVALID_ISBN


def test_update_never_moves_timestamp_backwards(repo, clock):
    book = repo.add(ALGORITHMS)
    clock.now = 500
    edited = repo.update(book.with_changes(location=Location.RANCH, created_at=0))
    assert edited.updated_at == 1_001
    assert edited.created_at == 1_000
    assert edited.location is Location.RANCH
    assert edited.server_seq == 2


def test_update_unknown_book(repo):
    book = repo.add(ALGORITHMS)
    with pytest.raises(InvalidBook):
        repo.update(book.with_changes(id="00000000-0000-4000-8000-000000000099"))


def test_delete_leaves_tombstone(repo, clock):
    book = repo.add(ALGORITHMS)
    clock.now = 2_000
    assert repo.delete(book.id)
    assert repo.get(book.id) is None
    assert repo.search() == []
    tombstone = repo.get(book.id, include_deleted=True)
    assert tombstone.deleted and tombstone.updated_at == 2_000 and tombstone.server_seq == 2
    assert not repo.delete("00000000-0000-4000-8000-000000000099")


def test_search_and_filter(repo):
    repo.add(ALGORITHMS)
    repo.add(
        BookDraft(
            title="Crime and Punishment",
            authors=("Fyodor Dostoevsky",),
            publisher="Penguin",
            location=Location.WORK,
        )
    )
    repo.add(BookDraft(title="ranch Handbook", location=Location.RANCH))
    titles = lambda books: [b.title for b in books]  # noqa: E731
    assert titles(repo.search()) == ["Crime and Punishment", "Introduction to Algorithms", "ranch Handbook"]
    assert titles(repo.search("dostoevsky")) == ["Crime and Punishment"]
    assert titles(repo.search("mit press")) == ["Introduction to Algorithms"]
    assert titles(repo.search("026203384")) == ["Introduction to Algorithms"]
    assert titles(repo.search(location=Location.RANCH)) == ["ranch Handbook"]
    assert repo.search("penguin", Location.HOME) == []


def test_duplicates(repo):
    book = repo.add(ALGORITHMS)
    repo.add(BookDraft(title="Paperback", upc="070999602004", location=Location.HOME))
    assert [b.id for b in repo.find_duplicates("9780262033848", None)] == [book.id]
    assert [b.title for b in repo.find_duplicates(None, "070999602004")] == ["Paperback"]
    assert repo.find_duplicates(None, None) == []
    repo.delete(book.id)
    assert repo.find_duplicates("9780262033848", None) == []


def test_changed_since_includes_tombstones_in_seq_order(repo):
    a = repo.add(ALGORITHMS)
    b = repo.add(BookDraft(title="B", location=Location.HOME))
    repo.delete(a.id)
    assert [(x.id, x.server_seq, x.deleted) for x in repo.changed_since(0, 10)] == [(b.id, 2, False), (a.id, 3, True)]
    assert [x.id for x in repo.changed_since(2, 10)] == [a.id]
    assert len(repo.changed_since(0, 1)) == 1


def test_server_id_persists(tmp_path):
    first = BookRepository(tmp_path / "db", "d")
    server_id = first.server_id
    first.close()
    second = BookRepository(tmp_path / "db", "d")
    assert second.server_id == server_id
    second.close()


def test_failed_transaction_rolls_back(repo):
    with pytest.raises(RuntimeError):
        with repo.transaction():
            repo.add(ALGORITHMS)
            raise RuntimeError("boom")
    assert repo.search() == []
    assert repo.last_seq == 0


def test_database_rejects_bad_rows_even_bypassing_validation(repo):
    book = repo.add(ALGORITHMS)
    with pytest.raises(sqlite3.IntegrityError):
        repo.store(book.with_changes(location=Location.OTHER, location_detail=None))


def test_packaged_schema_matches_spec(spec_dir):
    from importlib import resources

    packaged = resources.files("library_desktop.data").joinpath("schema.sql").read_text()
    assert packaged == (spec_dir / "schema.sql").read_text()
