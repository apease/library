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
| `fixtures/openlibrary/` | Recorded Open Library responses used by lookup tests |

The rules behind the vectors are in
[docs/sync-protocol.md](../docs/sync-protocol.md). Each vector file has a
`description` saying how to run its cases.

## Fixtures

Recorded 2026-12-25 with a generic User-Agent:

- `books-<isbn>.json`: `https://openlibrary.org/api/books?bibkeys=ISBN:<isbn>&format=json&jscmd=data`.
  `9781937873998` is a valid ISBN that Open Library does not know (`{}`).
  `9780140449136` has a non-Latin author name, to exercise UTF-8 handling.
- `search-introduction-to-algorithms.json`: `https://openlibrary.org/search.json?q=...&fields=...`
  (cover-search path; results are works, each listing many edition ISBNs).

Google Books fixtures are still to be recorded: on 2026-12-25 keyless
requests from the development machine got HTTP 429. They will be added in
M3, with an API key if necessary.
