# Book Identification, version 1

Normative for both implementations (`android/.../lookup/` and
`desktop/library_desktop/lookup/`). The executable form is the set of
`spec/test-vectors/lookup-*.json`, `cover-query.json`, `ranking.json` and
`barcode.json` files.

## 1. Candidates

Every provider result is a **candidate** with these fields (JSON names as
in the vectors):

| Field | Type | Notes |
|-------|------|-------|
| `title` | string | |
| `subtitle` | string or null | |
| `authors` | array of string | |
| `publisher` | string | `""` when unknown |
| `published_year` | integer or null | |
| `isbn13`, `isbn10` | string or null | normalised as in `isbn.json` |
| `page_count` | integer or null | |
| `cover_url` | string or null | always `https://` |
| `source` | string | `openlibrary` or `googlebooks` |
| `work_key` | string or null | Open Library work id such as `OL4781294W` for a work-level result; null for an edition |

A candidate with a non-null `work_key` stands for every edition of a work.
Choosing it leads to an editions list (section 4.3) so that the user ends
up with one exact edition. Edition candidates become a `BookDraft`
directly.

A candidate is **complete** when `title` is non-blank, `authors` is
non-empty and `publisher` is non-blank.

Strings are trimmed; blank optional strings become null. A result with
no non-blank title is discarded. `published_year`
is the first match of `(1[5-9]|20)\d\d` in the provider's date text.

## 2. Barcodes

`barcode.json` defines the classification. In words:

- EAN-13 with a valid check digit: prefix 978/979 -> ISBN; leading `0` ->
  UPC-A (drop the 0); otherwise not a book code.
- UPC-A with a valid check digit -> UPC.
- A wrong check digit -> invalid (ask the user to rescan).
- Any other symbology (QR, Code 128, ...) -> not a book code.

Neither provider resolves a UPC to a book. A UPC result therefore tells the
user to scan the ISBN barcode, usually inside the front cover or on the
copyright page, or to type the ISBN; the UPC is kept on the record that
results.

## 3. Lookup by ISBN

1. Ask Open Library (4.1). If its candidate is complete, return it.
2. Otherwise, if a Google Books API key is set, ask Google Books (5.1).
3. Merge: start from the first non-null result and fill each null or
   blank field (an empty `authors` list counts as blank) from the other.
   `source` stays that of the first result.
4. No result from either -> not found; offer cover search or manual entry.

Google Books' keyless quota is zero (observed 2026-12-25: every keyless
request got HTTP 429 with `quota_limit_value: 0`), so without a key the
app uses Open Library alone.

## 4. Open Library

All requests send a `User-Agent` naming the app with no personal data and
time out after 10 s.

### 4.1 Edition by ISBN

`GET https://openlibrary.org/api/books?bibkeys=ISBN:{isbn13}&format=json&jscmd=data`

The response is an object keyed `ISBN:{isbn13}`; an empty object means
not found. Map: `title`, `subtitle`, `authors[].name`,
`publishers[0].name`, year from `publish_date`, `number_of_pages`,
`cover.medium`. `isbn13`/`isbn10` are the requested ISBN and its ISBN-10
form, not the response's identifier lists, which may hold other editions.

### 4.2 Search

`GET https://openlibrary.org/search.json?q={search}&limit=10&fields=key,title,subtitle,author_name,first_publish_year,cover_i`

(searches are built as in 6.2). Each `docs[]` entry is a
work-level candidate: `work_key` from `key` without `/works/`, `title`,
`subtitle`, `author_name`, `publisher: ""`, `first_publish_year`, no
ISBNs, no page count, and `cover_url`
`https://covers.openlibrary.org/b/id/{cover_i}-M.jpg` when `cover_i` is
present.

### 4.3 Editions of a work

`GET https://openlibrary.org/works/{work_key}/editions.json?limit=50`

Each `entries[]` item is an edition candidate. Edition records carry only
author keys, so `authors` is copied from the chosen work candidate. Map:
`title`, `subtitle`, `publishers[0]`, year from `publish_date`,
`number_of_pages`, `cover_url` from `covers[0]` (when positive). ISBNs:
the first valid `isbn_13` entry, else the first valid `isbn_10` entry
converted; `isbn10` is the first valid `isbn_10` entry, else derived from
`isbn13`. Keep only the first entry for each `isbn13`; entries with no
ISBN are kept.

## 5. Google Books (only with an API key)

### 5.1 Edition by ISBN / 5.2 search

`GET https://www.googleapis.com/books/v1/volumes?q=isbn:{isbn13}&key={key}`
and `...?q={search}&maxResults=10&key={key}`.

Each `items[].volumeInfo` is an edition candidate: `title`, `subtitle`,
`authors`, `publisher`, year from `publishedDate`, `pageCount`,
`imageLinks.thumbnail` (with `http:` rewritten to `https:`), ISBNs from
`industryIdentifiers` entries of type `ISBN_13`/`ISBN_10` (invalid ones
ignored). No `items` -> no results.

## 6. Cover search

Covers are hard to read: stylised type, artwork that OCR mistakes for
text, and authors printed larger than titles are all common. Version 1
therefore does not guess which line is the title. It searches with the
most prominent lines, then ranks results by how much of each book's
title and authors can be found anywhere on the cover.

`cover-query.json` and `ranking.json` hold the cases.

### 6.1 Cleaning OCR lines

Input: the OCR text lines in reading order, each with the pixel height of
its bounding box and a confidence from 0 to 100, or null when the OCR
engine gives none. Platforms may run OCR more than once per photo (the
desktop also reads a colour-inverted copy, for light text on dark
covers) and pass all the lines together.

1. Drop a line whose confidence is below 60.
2. Collapse whitespace and trim. Drop the line if its lower-case text
   contains any of: `bestsell`, `new york times`, `a novel`, `edition`,
   `foreword`, `introduction by`, `translated by`, `author of`,
   `winner of`, `copyright`.
3. Repeatedly remove the first or last space-separated word while it is a
   single character or has no letter or digit (OCR often adds stray marks
   at the ends of a line). Then drop the line if it has fewer than 3
   letters or digits, or if its letters and digits are fewer than half of
   its non-space characters.
4. Drop a line equal, ignoring case, to an earlier kept line.

### 6.2 Query

With no kept lines there is no query: ask the user to type what is on
the cover. Otherwise sort the kept lines by height, tallest first (stable,
so reading order breaks ties). `L1` and `L2` are the first two (`L2` may
be missing). The query is:

- `text`: `L1` and `L2` joined by a space - shown to the user, who may
  edit it;
- `parts`: `[L1, L2]`, or `[L1]`;
- `evidence`: every kept line, in reading order.

When the user edits the text, the query becomes `text` = the edited
text, `parts` = `[text]`, and `evidence` = the old evidence plus the
edited text.

**Search terms** of a string: its tokens (6.4) in order, without
repeats, at most 6. The **searches** are the space-joined search terms
of `text` and then of each part, leaving out empty and repeated strings.
That gives at most three; Open Library requires every word to match, so
short searches from single lines still work when one line was misread.

### 6.3 Searching

For each search `s`, in order, ask Open Library:
`GET https://openlibrary.org/search.json?q={s}&limit=10&fields=key,title,subtitle,author_name,first_publish_year,cover_i`
(results as in 4.2). With a Google Books API key, also ask Google Books
once with `q={first search}&maxResults=10` (5.1). Concatenate all
results in that order and rank them. If every request failed, report the
failure; if some failed, rank what the others returned.

### 6.4 Ranking

- **Tokens** of a text: apply Unicode NFKD, remove combining marks,
  lower-case, split into maximal runs of letters and digits, and drop
  runs of one character and the stop words `a an and by de der des die du
  el en et for in la le les of on or the to un une und with`.
- `E` is the set of tokens of the whole evidence.
- A token `t` is **found** when it is in `E`, or when `t` has at least 5
  characters and some token in `E` with at least 5 characters is within
  Levenshtein distance 1 of it (one letter added, removed or changed - a
  common OCR slip).
- For a candidate, let `T` be the set of distinct tokens of its title
  (not the subtitle, which covers seldom show in full). Drop the candidate when `T` is
  empty. **Title hits** = the number of tokens in `T` that are found;
  **title coverage** = title hits / |T|.
- **Author coverage** = the greatest, over the candidate's authors with at
  least one token, of (found distinct tokens of that author / that
  author's distinct tokens); 0 when there is none.
- **Score** = 0.7 x title coverage + 0.3 x author coverage.

Drop candidates whose title coverage is below 0.5. Sort the rest by score,
highest first; then by title words not found (|T| - title hits), fewest
first, so a long catalogue record that happens to contain the cover's
words loses to the plain title; then by title hits, most first (stable,
so search order breaks remaining ties). Drop later candidates whose `(isbn13, work_key)`
pair repeats an earlier one when either is non-null, and keep the first
10.
