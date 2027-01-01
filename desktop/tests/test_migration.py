"""Libraries made by older versions open and gain the new columns."""

import sqlite3
from pathlib import Path

from library_desktop.data import BookRepository, Location
from library_desktop.data.pairing import PairingStore

V1 = (Path(__file__).parent / "fixtures" / "schema_v1.sql").read_text()


def make_v1_library(path: Path) -> None:
    db = sqlite3.connect(path)
    db.executescript(V1)
    db.execute(
        "INSERT INTO book (id, title, location, created_at, updated_at, updated_by, server_seq)"
        " VALUES ('00000000-0000-4000-8000-000000000001', 'Burning Chrome', 'home', 1, 2, 'phone', 1)"
    )
    db.execute("INSERT INTO sync_meta VALUES ('server_id', 'old-server'), ('last_seq', '1')")
    db.commit()
    db.close()


def test_version_1_library_gains_sub_location_and_keeps_everything(tmp_path):
    path = tmp_path / "library.db"
    make_v1_library(path)
    repo = BookRepository(path, "desk")
    book = repo.search()[0]
    assert (book.title, book.location, book.sub_location, book.server_seq) == ("Burning Chrome", Location.HOME, None, 1)
    assert repo.server_id == "old-server" and repo.last_seq == 1
    repo.update(book.with_changes(sub_location="bedroom"))
    assert repo.get(book.id).sub_location == "bedroom"
    repo.close()
    # Opening again (and from the pairing store's connection) is harmless.
    PairingStore(path).close()
    again = BookRepository(path, "desk")
    assert again.get(book.id).sub_location == "bedroom"
    columns = [row[1] for row in again._db.execute("PRAGMA table_info(book)")]
    assert columns.count("sub_location") == 1
    again.close()
