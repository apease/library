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

`GET https://openlibrary.org/search.json?title={title}&author={author}&limit=10&fields=key,title,subtitle,author_name,first_publish_year,cover_i`

(`author` omitted when there is no author query.) Each `docs[]` entry is a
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
and `...?q=intitle:{title}+inauthor:{author}&maxResults=10&key={key}`.

Each `items[].volumeInfo` is an edition candidate: `title`, `subtitle`,
`authors`, `publisher`, year from `publishedDate`, `pageCount`,
`imageLinks.thumbnail` (with `http:` rewritten to `https:`), ISBNs from
`industryIdentifiers` entries of type `ISBN_13`/`ISBN_10` (invalid ones
ignored). No `items` -> no results.

## 6. Cover search

### 6.1 Query from OCR

Input: the OCR text lines of the cover photo in reading order, each with
the pixel height of its bounding box. `cover-query.json` holds the cases.

1. Collapse whitespace and trim each line. Drop a line when it has fewer
   than 3 letters or digits, or when its lower-case text contains any of:
   `bestsell`, `new york times`, `a novel`, `edition`, `foreword`,
   `introduction by`, `translated by`, `author of`, `winner of`,
   `copyright`.
2. Let `H` be the greatest height among the kept lines. **Title**: the kept
   lines with height >= 0.75 H, in reading order, at most the first 3,
   joined with single spaces.
3. **Author**: among the kept lines lower than 0.75 H, the one with the
   greatest height (the earliest on ties), with a leading `by ` (any case)
   removed. Null if there is none.

No kept lines -> no query; ask the user to type the title.

### 6.2 Searching

Run Open Library search (4.2), and Google Books search (5.2) when a key is
set, and concatenate their candidates in that order.

### 6.3 Ranking

`ranking.json` holds the cases.

- **Tokens** of a text: apply Unicode NFKD, remove combining marks,
  lower-case, split into maximal runs of letters and digits, and drop the
  stop words `a an and by de der des die du el en et for in la le les of
  on or the to un une und with`.
- **Dice(x, y)** of two token sets = 2|x n y| / (|x| + |y|), and 0 when
  both are empty.
- **Title score** = Dice(tokens(query title), tokens(candidate title +
  " " + subtitle)).
- **Author score** = the greatest Dice(tokens(query author),
  tokens(a)) over the candidate's authors `a`; 0 when it has none.
- **Score** = title score when the query has no author, else
  0.7 x title score + 0.3 x author score.

Drop candidates whose title score is 0 or whose score is below 0.3, sort the rest by descending score
(stable, so provider order breaks ties), drop later candidates whose
`(isbn13, work_key)` pair repeats an earlier one when either is non-null,
and keep the first 10.
