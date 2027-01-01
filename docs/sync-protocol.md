# Sync Protocol, version 1

This document is normative for both implementations: the Kotlin client in
`android/` and the Python server in `desktop/`. The shared cases in
`spec/test-vectors/` are the executable form of the rules below; when the
text and a vector disagree, fix whichever is wrong and keep them in step.

## 1. Roles

- **Server**: the Ubuntu app. It owns a monotonically increasing change
  counter, `seq`, and stamps every row it writes with `server_seq = ++seq`.
- **Client**: each paired phone. It remembers the highest `server_seq` it
  has received (`since_seq`) and marks locally edited rows `dirty = 1`.

Several clients may pair with one server. Clients never talk to each
other; changes flow client -> server -> other clients.

## 2. Transport

- HTTP/1.1, JSON bodies, UTF-8, `Content-Type: application/json`.
- Default port 8765. The desktop's server is off until the user turns on
  syncing or pairs a phone (Preferences, Phones); it then listens on all
  interfaces and should be reachable only on the LAN. The headless server
  (`python3 -m library_desktop.sync`) takes `--host` to restrict it.
- The server handles each connection in its own thread (an idle
  keep-alive connection from one phone must not block another) and
  serialises database work, so requests are processed one at a time.
- Version 1 uses plain HTTP with a bearer token. TLS with a certificate
  pinned at pairing is planned for 1.1 and will be advertised in `hello`.

## 3. Pairing

1. On the desktop the user chooses **Preferences, Phones, Pair a Phone**
   and gives it a label.
2. The server creates a random token (32 bytes, base64url without
   padding), stores its SHA-256 hex digest in `paired_device`, and shows
   a QR code containing:

   ```
   libsync://<host>:<port>/?token=<token>&server=<server_id>
   ```

   The same text is shown for manual entry.
3. The phone scans or types it, calls `GET /api/v1/hello`, checks that
   `server_id` matches, stores URL, token and `server_id` in its settings,
   and runs a first sync with `since_seq = 0`.

The token is shown only once. Revoking a device on the desktop sets
`paired_device.revoked = 1`; its requests then receive 401.

## 4. Endpoints

### 4.1 `GET /api/v1/hello` (no authentication)

```json
{"app": "library-desktop", "protocol": 1,
 "server_id": "3f0c...", "server_name": "study-pc",
 "server_time": 1766660000000}
```

### 4.2 `POST /api/v1/sync`

Header `Authorization: Bearer <token>`.

Request:

```json
{
  "protocol": 1,
  "device_id": "8a1d...",
  "server_id": "3f0c...",
  "since_seq": 412,
  "changes": [ <Book>, ... ]
}
```

Response (200):

```json
{
  "server_id": "3f0c...",
  "server_time": 1766660000000,
  "accepted": ["<id>", ...],
  "rejected": [{"id": "<id>", "reason": "<code>"}, ...],
  "changes": [ <Book>, ... ],
  "next_seq": 437,
  "more": false
}
```

### 4.3 Errors

| Status | Body `error` | Meaning |
|--------|--------------|---------|
| 400 | `bad_request` | Body is not valid JSON or required fields are missing |
| 401 | `unauthorized` | Missing, unknown or revoked token |
| 409 | `server_changed` | Request `server_id` differs from the server's (see 6.3) |
| 426 | `protocol_unsupported` | `protocol` is not 1 |

Errors have the body `{"error": "<code>", "message": "<text>"}`.

## 5. Book wire format

A `Book` is a JSON object with exactly the `book` columns of
`spec/schema.sql` except `dirty` and `server_seq`, plus `server_seq` on
records sent by the server:

| Field | JSON type | Notes |
|-------|-----------|-------|
| `id` | string | UUID v4, lower-case |
| `title` | string | non-blank |
| `subtitle` | string or null | |
| `authors` | array of string | may be empty |
| `publisher` | string | may be `""` |
| `published_year` | integer or null | |
| `isbn13`, `isbn10`, `upc` | string or null | digits only (`isbn10` may end in `X`) |
| `page_count` | integer or null | |
| `cover_url` | string or null | |
| `location` | string | `home`, `work`, `ranch`, `loaned`, `other` |
| `location_detail` | string or null | non-blank when location is `loaned` or `other` |
| `sub_location` | string or null | a room within the location; see section 5.1 |
| `notes` | string or null | |
| `source` | string | `openlibrary`, `googlebooks`, `manual` |
| `created_at`, `updated_at` | integer | Unix epoch milliseconds |
| `updated_by` | string | `device_id` of the last editor |
| `deleted` | boolean | tombstone |
| `server_seq` | integer | server -> client only; ignored if a client sends it |

Unknown fields are ignored, so later versions can add fields.

### 5.1 Sub-locations

A book may name a room within its location. The allowed values depend on
the location:

| `location` | `sub_location` values (display label) |
|---|---|
| `home` | `bedroom` (Bedroom), `office` (Office), `living_room` (Living rm), `dining_room` (Dining room) |
| any other | none: `sub_location` must be null |

`sub_location` is always optional. Apps older than this field ignore it
on the wire and drop it from rows they send back, so phones and the
desktop should be updated together.

## 6. Rules

### 6.1 Version order (last writer wins)

Two versions of the same `id` are ordered by the pair
`(updated_at, updated_by)`, comparing `updated_at` numerically and then
`updated_by` as a byte string. The greater version wins. Equal pairs mean
the same version; applying it again changes nothing.

A delete is an ordinary version with `deleted = true` and wins or loses by
the same rule. An edit made after a delete therefore resurrects the book.

### 6.2 Server processing of a sync request

All of the following happens in one database transaction.

1. Authenticate; record `device_id` and `last_sync_at` on the
   `paired_device` row.
2. For each incoming change, in order:
   1. Validate it (section 7). If invalid, add `{id, reason}` to
      `rejected` and skip it.
   2. If `updated_at > server_time + 86_400_000` (more than 24 h in the
      future), set `updated_at = server_time` before comparing. This bounds
      the damage a phone with a wrong clock can do.
   3. If no row exists, or the incoming version is greater than the stored
      one, write it with `server_seq = ++seq`. Otherwise keep the stored
      row, which is greater or equal.
   4. Add the id to `accepted`.
3. Build `changes` in two parts:
   1. The current stored row for every id in `accepted`, whether the
      incoming version won or lost. A client that lost must get the
      winning row back even if its `server_seq` is old, and a client that
      won must see any clamping from step 2.2, in this response.
   2. The rows with `server_seq > since_seq` not already in part 1, in
      `server_seq` order, at most 500 of them.
4. `more` is true when part 2 was cut off at the limit. `next_seq` is
   `since_seq` raised to the highest `server_seq` in part 2 and, when `more`
   is false, also in part 1. (When `more` is true, part 1 rows can carry
   sequence numbers beyond the cut, and jumping to them would skip rows.)

The server echoes a client's own winning changes back to it in `changes`.
That costs a little bandwidth but keeps the rules simple, and applying an
equal version is a no-op.

### 6.3 Client processing

1. Read all `dirty = 1` rows and send them as `changes`, together with the
   stored `since_seq` and `server_id`.
2. On 200:
   1. Call a local row *settled* when its id is in `accepted` and it still
      has the `updated_at` and `updated_by` that were sent. A row edited
      while the request was in flight is not settled and stays dirty.
      Clear `dirty` on every settled row.
   2. For each record in `changes`: if the local row is settled, replace
      it with the record unconditionally (the server is authoritative for
      what it accepted; this is how a clamped `updated_at` from 6.2 step
      2.2 reaches the client). Otherwise apply the record if there is no
      local row or the record is greater by 6.1, setting `dirty = 0`; else
      keep the local row unchanged.
   3. Store `since_seq = next_seq`.
   4. If `more` is true, repeat from step 1 (the dirty set will usually be
      empty by now).
3. Rows in `rejected` stay dirty and are shown to the user with the
   reason so they can be fixed.
4. On 409 `server_changed` (the desktop database was replaced or reset),
   ask the user to confirm, then set `since_seq = 0`, mark every local row
   dirty, store the new `server_id`, and sync again. Nothing is lost:
   both sides end up with the union, resolved by 6.1.
5. On a network error, change nothing; every step is safe to repeat.

### 6.4 Clock skew

The client compares `server_time` with its own clock. If they differ by
more than 5 minutes it shows a warning, because last-writer-wins relies
on clocks being roughly right.

## 7. Validation

A change is rejected with the given reason when:

| Reason | Condition |
|--------|-----------|
| `invalid_id` | `id` is not a UUID |
| `missing_title` | `title` is missing or blank |
| `invalid_location` | `location` is not one of the five values |
| `missing_location_detail` | `location` is `loaned` or `other` and `location_detail` is null or blank |
| `invalid_sub_location` | `sub_location` is present but not one of the values allowed for `location` (5.1) |
| `invalid_isbn` | `isbn13` or `isbn10` is present but its check digit is wrong |
| `invalid_upc` | `upc` is present but its check digit is wrong |
| `invalid_timestamp` | `created_at` or `updated_at` is missing, not an integer, or negative |

## 8. Triggers (informative)

The client syncs when the user taps **Sync now**, when the app starts,
after a book is added or edited (debounced by 30 s), and from a periodic
WorkManager job (every 6 h, unmetered network only).

## 9. Test vectors

| File | Covers |
|------|--------|
| `spec/test-vectors/merge.json` | 6.1 ordering, including deletes and ties |
| `spec/test-vectors/validation.json` | section 7 |
| `spec/test-vectors/sync-server.json` | 6.2: server state + request -> response and new state |
| `spec/test-vectors/sync-client.json` | 6.3: client state + response -> new client state |
