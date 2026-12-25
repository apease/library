"""Runs the lookup vectors in spec/test-vectors/."""

import json

import pytest
from conftest import SPEC, load_vectors

from library_desktop.data.book import BookSource
from library_desktop.lookup import Candidate, CoverQuery, OcrLine, build_query, classify, rank
from library_desktop.lookup import googlebooks, openlibrary
from library_desktop.lookup.service import merge


def candidate(d: dict | None) -> Candidate | None:
    if d is None:
        return None
    fields = {k: v for k, v in d.items() if k != "id"}
    return Candidate(**{**fields, "authors": tuple(fields["authors"]), "source": BookSource(fields["source"])})


def fixture(path: str):
    return json.loads((SPEC / "fixtures" / path).read_text(encoding="utf-8"))


@pytest.mark.parametrize("case", load_vectors("barcode")["cases"], ids=lambda c: f"{c['format']}:{c['raw']}")
def test_barcode(case):
    result = classify(case["format"], case["raw"])
    assert result.kind.value == case["kind"]
    assert result.isbn13 == case.get("isbn13")
    assert result.upc == case.get("upc")


@pytest.mark.parametrize("case", load_vectors("lookup-openlibrary")["cases"], ids=lambda c: c["name"])
def test_openlibrary(case):
    data = fixture(case["fixture"])
    if case["kind"] == "isbn":
        assert openlibrary.parse_isbn(data, case["isbn13"]) == candidate(case["expected"])
    elif case["kind"] == "search":
        assert openlibrary.parse_search(data) == [candidate(c) for c in case["expected"]]
    else:
        got = openlibrary.parse_editions(data, tuple(case["work_authors"]))
        assert got == [candidate(c) for c in case["expected"]]


@pytest.mark.parametrize("case", load_vectors("lookup-googlebooks")["cases"], ids=lambda c: c["name"])
def test_googlebooks(case):
    assert googlebooks.parse_volumes(fixture(case["fixture"])) == [candidate(c) for c in case["expected"]]


@pytest.mark.parametrize("case", load_vectors("lookup-merge")["cases"], ids=lambda c: c["name"])
def test_merge(case):
    assert merge(candidate(case["primary"]), candidate(case["secondary"])) == candidate(case["expected"])


@pytest.mark.parametrize("case", load_vectors("cover-query")["cases"], ids=lambda c: c["name"])
def test_cover_query(case):
    query = build_query([OcrLine(line["text"], line["height"], line["confidence"]) for line in case["lines"]])
    if query is not None and "edited" in case:
        query = query.edited(case["edited"])
    expected = case["expected"]
    if expected is None:
        assert query is None
    else:
        assert (query.text, list(query.parts), list(query.evidence), query.searches) == (
            expected["text"],
            expected["parts"],
            expected["evidence"],
            expected["searches"],
        )


@pytest.mark.parametrize("case", load_vectors("ranking")["cases"], ids=lambda c: c["name"])
def test_ranking(case):
    by_object = {}
    candidates = []
    for d in case["candidates"]:
        c = candidate(d)
        by_object[id(c)] = d["id"]
        candidates.append(c)
    query = CoverQuery("", (), tuple(case["evidence"]))
    assert [by_object[id(c)] for c in rank(query, candidates)] == case["expected"]


def test_candidate_round_trips_through_vector_json():
    case = load_vectors("lookup-openlibrary")["cases"][0]
    assert candidate(case["expected"]).to_json() == case["expected"]
