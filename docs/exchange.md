# Import and Export, version 1

Normative for both apps. `spec/test-vectors/exchange.json` is the
executable form. Two formats serve two purposes:

- **JSON** is a complete backup: every field, exact timestamps, and the
  same version rules as sync, so restoring it never undoes newer edits.
- **CSV** is for spreadsheets: readable columns, edits made in a
  spreadsheet are applied when the file is imported again, and new rows
  need only a title.

Both export only books that are not deleted, ordered by title (ignoring
case) and then id.

## 1. JSON

```json
{"format": "home-library", "version": 1, "exported_at": 1766660000000,
 "books": [ <Book>, ... ]}
```

Each `<Book>` is the sync wire format (sync-protocol section 5) without
`server_seq`. Files are UTF-8.

Import:

1. Reject the whole file with `not_a_library_export` unless it is a JSON
   object with `"format": "home-library"`, or with `unsupported_version`
   unless `"version": 1`.
2. For each record (0-based `index`), validate it as in sync-protocol
   section 7; an invalid record is an error with that reason.
3. A record whose id is not in the library is **added** as is. A record
   newer than the stored row by sync-protocol 6.1 **updates** it; an older
   or equal one leaves it **unchanged**.

Imported versions keep their `updated_at` and `updated_by`. On the phone
they are marked for sync like local edits.

## 2. CSV

RFC 4180, UTF-8. Export writes this header and one row per book, records
separated by CRLF, with a CRLF after the last row and no byte-order mark.
Locations and rooms are written as codes (for example `living_room`):

```
id,title,subtitle,authors,publisher,published_year,isbn13,isbn10,upc,page_count,location,sub_location,location_detail,notes,cover_url
```

`authors` are joined with `"; "`; absent values are empty. A field is
quoted when it contains a comma, a double quote, CR or LF, or starts or
ends with a space; quotes inside are doubled. Line breaks inside a field
are written as they are stored.

### Import

1. Remove a leading byte-order mark. Accept CRLF or LF. A quote left open
   at the end of the file rejects it with `malformed_csv`.
2. The first record is the header. Column names are matched ignoring case
   and leading/trailing spaces, with inner spaces read as `_` ("Location
   Detail" is `location_detail`). Unknown columns are ignored. A file
   with no `title` column is rejected with `missing_title_column`.
3. Rows are numbered as a spreadsheet does: the header is row 1, and a
   quoted cell spanning several lines is still one row. Rows whose cells
   are all empty are skipped.
4. Each other row is read into a book, using only the columns the file
   has. The first error, in the order below, stops that row and is
   reported as `{row, reason}`; later rows still import.
   - `id`: empty, or a UUID (`invalid_id`); an id used by an earlier row
     of the same file is `duplicate_id`.
   - `title`: required (`missing_title`).
   - `authors`: split on `;`, each trimmed, empty ones dropped.
   - `published_year`, `page_count`: empty, or a whole number
     (`invalid_number`).
   - `location`: one of the five values ignoring case
     (`invalid_location`); empty means the default location and its
     detail from settings when the row adds a book, and no change when it
     updates one.
   - `location_detail`: an empty cell keeps the default's detail when the
     default location was used, and otherwise means none. Required for
     loaned and other, judged on the book as it would be after the row is
     applied (`missing_location_detail`).
   - `sub_location`: one of the values for the row's final location
     (sync-protocol 5.1), matched ignoring case and anything but letters
     and digits, with `rm` accepted for `room` (so "Living rm", "living
     room" and `living_room` are the same); otherwise
     `invalid_sub_location`. An empty cell keeps the default's room when
     the default location was used, and otherwise means none. When the
     file has no `sub_location` column, a stored room that does not belong
     to the row's final location is cleared.
   - ISBNs: when the file has an `isbn13` or `isbn10` column, the row's
     ISBN is the first non-empty of them, normalised (`invalid_isbn`), and
     sets both `isbn13` and `isbn10`; both empty clears both.
   - `upc`: 12 digits with a valid check digit (`invalid_upc`).
   - Other text fields are trimmed; empty means null (or `""` for
     `publisher`).
5. A row with no id, or with an id that is not in the library, **adds** a
   book (keeping the id if given) with `source` `manual`.
6. A row whose id is in the library, deleted or not, is compared with the
   stored book on the columns the file has. If any differ, the book is
   **updated** with those columns as a new local edit (and undeleted);
   columns the file does not have keep their stored values. Otherwise the
   row is **unchanged**.

The result reports how many books were added, updated and unchanged, and
the errors.
