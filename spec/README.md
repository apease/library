# Shared specification

Files here are consumed by both the Android and the Ubuntu test suites so
the two implementations cannot drift apart.

| Path | Contents |
|------|----------|
| `schema.sql` | The `book` table and the desktop-only sync tables |
| `test-vectors/isbn.json` | ISBN-10/13 normalisation and check digits |
| `test-vectors/barcode.json` | Classifying a decoded barcode as ISBN, UPC, invalid or other |
| `test-vectors/merge.json` | Version order (last writer wins) |
| `test-vectors/validation.json` | Record validation and rejection reasons |
| `test-vectors/sync-server.json` | Server sync processing: state + request -> response + state |
| `test-vectors/sync-client.json` | Client sync processing: state + response -> state |
| `test-vectors/lookup-openlibrary.json` | Parsing recorded Open Library responses |
| `test-vectors/lookup-googlebooks.json` | Parsing Google Books responses (synthetic fixtures) |
| `test-vectors/lookup-merge.json` | Merging ISBN results from two providers |
| `test-vectors/cover-query.json` | Cleaning cover OCR lines and building the searches |
| `test-vectors/ranking.json` | Ranking cover-search candidates against the cover text |
| `test-vectors/exchange.json` | CSV and JSON export (byte-exact CSV) and import |
| `fixtures/openlibrary/` | Recorded Open Library responses |
| `fixtures/googlebooks/` | Synthetic Google Books responses (see `SYNTHETIC.md` there) |

The rules behind the vectors are in
[docs/sync-protocol.md](../docs/sync-protocol.md),
[docs/lookup.md](../docs/lookup.md) and
[docs/exchange.md](../docs/exchange.md). Each vector file has a
`description` saying how to run its cases.

## Fixtures

Recorded 2026-12-25 with a generic User-Agent:

- `books-<isbn>.json`: `https://openlibrary.org/api/books?bibkeys=ISBN:<isbn>&format=json&jscmd=data`.
  `9781937873998` is a valid ISBN that Open Library does not know (`{}`).
  `9780140449136` has a non-Latin author name, to exercise UTF-8 handling.
- `search-introduction-to-algorithms-cormen.json`:
  `https://openlibrary.org/search.json?title=introduction+to+algorithms&author=cormen&limit=10&fields=...`
  (cover-search path; results are works, several of them junk records,
  which the ranking vectors rely on).
- `editions-OL4781294W.json`: `https://openlibrary.org/works/OL4781294W/editions.json?limit=10`
  (the app asks for 50; 10 keeps the fixture small). Contains duplicate
  editions and editions without page counts or covers.

Google Books has a keyless quota of zero, so its fixtures are synthetic;
see `fixtures/googlebooks/SYNTHETIC.md`.
