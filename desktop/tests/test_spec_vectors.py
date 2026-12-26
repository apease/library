"""Structural checks on the shared spec files. Behavioural use comes with M2/M3."""

import json
import sqlite3
from pathlib import Path

import pytest

SPEC = Path(__file__).resolve().parents[2] / "spec"
VECTORS = sorted((SPEC / "test-vectors").glob("*.json"))


def test_vector_files_present():
    names = {p.name for p in VECTORS}
    assert names >= {
        "isbn.json",
        "barcode.json",
        "merge.json",
        "validation.json",
        "sync-server.json",
        "sync-client.json",
    }


@pytest.mark.parametrize("path", VECTORS, ids=lambda p: p.name)
def test_vector_file_shape(path):
    data = json.loads(path.read_text(encoding="ascii"))
    assert data["description"]
    cases = data.get("cases") or data.get("import_csv", []) + data.get("import_json", [])
    assert cases
    names = [(c.get("name"), c.get("input"), c.get("format"), c.get("raw")) for c in cases]
    assert len(names) == len(set(names)), "case names must be unique"


def test_schema_applies_and_enforces_location_detail():
    db = sqlite3.connect(":memory:")
    db.executescript((SPEC / "schema.sql").read_text())
    insert = (
        "INSERT INTO book (id, title, location, location_detail, created_at, updated_at, updated_by)"
        " VALUES (?, 'T', ?, ?, 1, 1, 'd')"
    )
    db.execute(insert, ("a", "home", None))
    db.execute(insert, ("b", "loaned", "Alice"))
    with pytest.raises(sqlite3.IntegrityError):
        db.execute(insert, ("c", "loaned", " "))
    with pytest.raises(sqlite3.IntegrityError):
        db.execute(insert, ("d", "garage", None))
