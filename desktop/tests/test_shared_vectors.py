"""Runs the platform-neutral cases in spec/test-vectors/."""

import pytest
from conftest import load_vectors

from library_desktop.data import Book, RejectReason, validate
from library_desktop.data.isbn import IsbnNumber, normalize
from library_desktop.data.version import compare_versions

ISBN = load_vectors("isbn")["cases"]
MERGE = load_vectors("merge")["cases"]
VALIDATION = load_vectors("validation")


@pytest.mark.parametrize("case", ISBN, ids=lambda c: repr(c["input"]))
def test_isbn(case):
    expected = IsbnNumber(case["isbn13"], case["isbn10"]) if case["valid"] else None
    assert normalize(case["input"]) == expected


@pytest.mark.parametrize("case", MERGE, ids=lambda c: c["name"])
def test_merge(case):
    a, b = case["a"], case["b"]
    cmp = compare_versions(a["updated_at"], a["updated_by"], b["updated_at"], b["updated_by"])
    assert {1: "a", -1: "b", 0: "equal"}[cmp] == case["winner"]


@pytest.mark.parametrize("case", VALIDATION["cases"], ids=lambda c: c["name"])
def test_validation(case):
    record = dict(VALIDATION["base"])
    for key, value in case["patch"].items():
        if value == "$remove":
            record.pop(key)
        else:
            record[key] = value
    expected = None if case["valid"] else RejectReason(case["reason"])
    assert validate(record) == expected
    decoded = Book.from_wire(record)
    if expected is None:
        assert isinstance(decoded, Book)
        assert decoded.to_wire() == record
    else:
        assert decoded == expected
