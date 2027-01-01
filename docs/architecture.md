# Home Library - Software Architecture

This document describes how the system is put together and why. For how
to build, test and change it, see [implementation.md](implementation.md);
for how to use it, see [user-manual.md](user-manual.md).

## 1. Purpose and shape

Home Library catalogues the books a household owns and records where
each one is: **home**, **work**, **ranch**, **loaned** (to whom) or
**other** (where). Two applications share one data model and keep their
copies of the catalogue in step:

- **Home Library for Android** identifies books from a barcode or a cover
  photo and is the main way books get added.
- **Home Library for Ubuntu** has the same features on the desktop and is
  also the **sync hub** the phones talk to.

```mermaid
flowchart LR
    subgraph Phone["Android app"]
        PUI[Compose screens] --> PVM[ViewModels]
        PVM --> PREPO[Repository]
        PVM --> PLOOK[Lookup]
        PVM --> PSCAN[CameraX + ML Kit]
        PREPO --> ROOM[(Room / SQLite)]
        PSYNC[Sync engine + WorkManager] --> ROOM
    end
    subgraph Desktop["Ubuntu app"]
        DUI[GTK 4 / libadwaita] --> DFLOW[Flows]
        DFLOW --> DREPO[Repository]
        DFLOW --> DLOOK[Lookup]
        DFLOW --> DSCAN[GStreamer + ZBar + Tesseract]
        DREPO --> SQL[(SQLite)]
        DSRV[Sync server] --> SQL
    end
    PSYNC <-->|"HTTP/JSON on the LAN, bearer token"| DSRV
    PLOOK -->|HTTPS| OL[Open Library]
    DLOOK -->|HTTPS| OL
    PLOOK -.->|"HTTPS, only with an API key"| GB[Google Books]
    DLOOK -.-> GB
```

Everything runs on the household's own devices. The only outside
services are the public bibliographic catalogues, and they receive only
an ISBN or a few words read from a cover; photos never leave the device.

## 2. One specification, two implementations

The two apps are written natively (Kotlin and Python) and share no code.
What keeps them consistent is a written specification with executable
test vectors that both test suites run:

| Specification | Vectors (`spec/test-vectors/`) | Covers |
|---|---|---|
| [`spec/schema.sql`](../spec/schema.sql) | (schema parity test) | The `book` table, identical columns on both platforms |
| [sync-protocol.md](sync-protocol.md) | `merge`, `validation`, `sync-server`, `sync-client` | Wire format, conflict rule, server and client behaviour |
| [lookup.md](lookup.md) | `isbn`, `barcode`, `lookup-*`, `cover-query`, `ranking` | Barcodes, catalogue parsing, cover search |
| [exchange.md](exchange.md) | `exchange` | CSV and JSON import and export (CSV byte-exact) |

When a rule changes, the specification and its vectors change first, and
both apps are made to pass them. This is how, for example, the cover
search rework (section 6.3) reached both apps with identical results.

## 3. Data model

One table, `book`, with the same columns on both platforms (Room checks
its columns against `spec/schema.sql` in a test):

- **Identity and content**: `id` (UUID v4 made on the device that created
  the book), `title`, `subtitle`, `authors` (JSON list), `publisher`,
  `published_year`, `isbn13`, `isbn10`, `upc`, `page_count`,
  `cover_url`, `notes`, `source` (`openlibrary`, `googlebooks`,
  `manual`).
- **Location**: `location` (one of five codes) and `location_detail`,
  which must be non-blank for `loaned` and `other`. The rule is enforced
  by validation in both apps and by a `CHECK` constraint in SQLite.
  `sub_location` is an optional room, allowed only for `home`
  (`bedroom`, `office`, `living_room`, `dining_room`; sync-protocol 5.1).
- **Versioning**: `created_at`, `updated_at` (milliseconds) and
  `updated_by` (the device id of the last editor). Every local edit sets
  them, and `updated_at` never moves backwards for a row, so an edit
  always supersedes the version it was made from.
- **Deletion**: rows are never removed; `deleted = 1` is a tombstone so
  that deletions sync.
- **Sync bookkeeping**: `dirty` (phone: changed since last acknowledged
  by the computer) and `server_seq` (desktop: sequence number of the last
  write).

Settings live outside the table: on Android in Jetpack DataStore, on the
desktop in `~/.config/library/settings.json`. They hold the **default
location** (with its detail and room) for new books, which saving a
book from the edit form updates to that book's location, an optional Google Books API
key, the device id, and on the phone the pairing and sync position.

## 4. Android app

Package `org.home.library`, Kotlin, minimum Android 8.0 (API 26).

| Layer | Package | Responsibilities |
|---|---|---|
| UI | `ui.*` | Jetpack Compose screens: book list, add/edit, barcode scanner, cover search, settings, pairing. Navigation Compose routes. |
| Screen logic | `ui.*` ViewModels | One ViewModel per screen exposing a `StateFlow`; state machines for scanning (`ScanState`) and cover search (`CoverState`). |
| Domain and storage | `data` | `Book` entity, `BookDao`, `LibraryDatabase` (Room), `BookRepository` (all local writes), `BookValidator`, `BookJson` (wire format), `Isbn`, `Exchange` (CSV/JSON), `SettingsRepository`, `PendingLookups`. |
| Lookup | `lookup` | `Barcode` classification, `OpenLibrary` and `GoogleBooks` parsers, `CoverSearch` (cleaning, searches, ranking), `LookupService` over OkHttp. |
| Sync | `sync` | `SyncEngine` (protocol 6.3), `SyncClient` (HTTP), `PairingInfo`, `SyncWorker` and `SyncScheduler` (WorkManager). |
| Wiring | `LibraryApp` | Application object holding the database, repositories, HTTP clients and sync engine; schedules periodic sync. |

Notable choices:

- **On-device recognition**: ML Kit barcode scanning and Latin text
  recognition use the *bundled* models, so they work offline and without
  Google Play services. CameraX `LifecycleCameraController` feeds frames
  to them.
- **All writes go through `BookRepository`**, which stamps versions,
  validates, marks rows dirty and asks for a sync 30 seconds after the
  last edit.
- **Background work** uses WorkManager: a sync when the app starts, a
  debounced one after edits, and a periodic one every 6 hours on an
  unmetered network.
- **Release builds** are shrunk with R8 and split per processor family.

## 5. Ubuntu app

Python package `library_desktop`, GTK 4 and libadwaita through PyGObject,
targeting the packages in Ubuntu 24.04.

| Layer | Package | Responsibilities |
|---|---|---|
| UI | `ui` | `MainWindow`, `EditDialog`, `ScanDialog`, `CoverDialog`, `PreferencesDialog` (with the Phones page), import/export actions, cover thumbnails, the `SyncController` that runs the server. |
| Screen logic | `flows` | Toolkit-free state machines mirroring the Android ViewModels: `ScanFlow`, `CoverFlow`, `BookForm`, `retry_pending`. Tested without GTK. |
| Domain and storage | `data` | `Book`/`BookDraft`, `BookRepository` (sqlite3, shared schema), validation, ISBN rules, `exchange` (CSV/JSON), `SettingsStore`, `PairingStore`, `PendingLookups`. |
| Lookup | `lookup` | The same rules as Android: barcode classification, parsers, cover search, `LookupService` over urllib. |
| Scanning | `scan` | `webcam` (GStreamer `v4l2src` to `appsink`), `barcode` (ZBar via pyzbar), `ocr` (Tesseract C API via ctypes). |
| Sync | `sync` | `SyncService` (protocol 6.2), `SyncServer` (threaded HTTP), headless command `python3 -m library_desktop.sync`. |

Notable choices:

- **Threads, not async**: network and recognition work runs in worker
  threads and reports back through `GLib.idle_add`
  (`ui/background.py`), keeping the window responsive.
- **Tesseract through its C API** rather than the `tesseract` command, so
  each text line comes with its bounding box and confidence, which cover
  search needs, without extra Python packages.
- **GStreamer for the webcam** instead of OpenCV: it is already part of an
  Ubuntu desktop and hands frames straight to GTK and ZBar.
- **The camera is released the moment a dialog is asked to close**, not
  when its closing animation ends. `LIBRARY_CAMERA` selects a camera, or
  `off` disables it.

## 6. Identifying a book

Full rules: [lookup.md](lookup.md).

### 6.1 Barcode

```mermaid
flowchart TD
    A[Decoded barcode] --> B{Symbology and check digit}
    B -->|"EAN-13 978/979"| C[ISBN-13]
    B -->|"UPC-A, or EAN-13 starting 0"| D[UPC: ask for the ISBN barcode or typed ISBN]
    B -->|bad check digit| E[Ask to rescan]
    B -->|other| F[Not a book code]
    C --> G[Open Library edition by ISBN]
    G -->|complete| H[Draft at the default location]
    G -->|"missing or incomplete, and a Google Books key"| I[Google Books by ISBN]
    I --> J[Merge: fill blanks] --> H
    G -->|"not found"| K[Enter details by hand]
    G -->|"network failure"| L[Save for later: pending lookups]
```

UPC barcodes on mass-market paperbacks do not identify an edition in any
free catalogue, so the app keeps the UPC and asks for the ISBN printed
inside the book.

### 6.2 Exact edition from a cover

Open Library search returns *works*; choosing one lists its *editions*,
and the user's choice of edition fixes the exact book (publisher, year,
ISBN). Google Books results, when a key is set, are already editions.

### 6.3 Cover search

Covers are hard for OCR: stylised type, artwork read as text, authors
printed larger than titles. The first design took the largest line as the
title and failed on all three real covers it was tried on. The current
design (revised before release) does not guess:

1. **Clean** the OCR lines: drop low-confidence lines, blurbs ("a novel",
   "bestseller"), symbol-heavy junk and duplicates; trim stray marks.
2. **Search** Open Library with up to three short queries built from the
   two most prominent lines. Open Library requires every word to match,
   so a single misread word only spoils the query that contains it.
3. **Rank** every result by how much of its *title* and *authors* appears
   anywhere on the cover, accepting one-letter OCR slips in long words,
   and prefer plain titles over long catalogue records.

On the emulator with ML Kit, real covers that the first design could not
find came out with the right book first. The desktop also reads an
inverted copy of each photo for light-on-dark covers.

## 7. Sync

Full rules: [sync-protocol.md](sync-protocol.md).

- **Topology**: phones talk only to the desktop. The desktop keeps a
  monotonically increasing change counter and stamps every write with it.
- **Pairing**: the desktop shows a QR code (and text) holding its address,
  a random token and its library id. The phone verifies the library id
  with an unauthenticated `hello` and then stores the token. The desktop
  stores only the token's SHA-256.
- **One request per round**: the phone sends every row it has changed and
  the counter value it last saw; the desktop merges them and replies with
  everything newer, plus its current copy of each row the phone sent.
- **Conflicts**: per book, the version with the later `updated_at` wins,
  ties broken by device id. A deletion is just a version. The desktop
  clamps timestamps more than 24 hours in the future to its own clock.
- **Safety**: every step can be repeated. The phone clears a row's
  "changed" flag only if the row still holds the version it sent, so an
  edit made during a sync is never lost. Interrupted syncs simply run
  again.
- **Replacement**: if the desktop's library is replaced, the phone is told
  (`409`) and, after the user confirms, resends everything; the two
  libraries are merged, nothing is lost.

```mermaid
sequenceDiagram
    participant P as Phone (SyncEngine)
    participant D as Desktop (SyncServer)
    P->>D: POST /api/v1/sync {since_seq, changes: dirty rows}
    D->>D: validate, clamp, merge by version, stamp server_seq
    D-->>P: {accepted, rejected, changes, next_seq, more}
    P->>P: clear dirty if unchanged since sent, apply newer rows, store next_seq
    opt more pages
        P->>D: POST /api/v1/sync {since_seq: next_seq}
    end
```

The desktop server is off until the user turns syncing on or pairs a
phone. It serves each connection on its own thread (one phone's idle
connection cannot block another) and processes requests one at a time
against the database.

**Security model**: v1 uses plain HTTP on the home network with a bearer
token. Someone on the same Wi-Fi could read sync traffic but cannot change
the library without a pairing code; revoking a phone on the desktop cuts
it off immediately. TLS with a certificate pinned at pairing is planned
for protocol 1.1. Android allows cleartext traffic app-wide for this
reason (it cannot be limited to private addresses); catalogue lookups use
HTTPS regardless.

## 8. Import and export

Full rules: [exchange.md](exchange.md).

- **JSON** is a complete backup restored with the sync version rule, so a
  restore never undoes newer edits and re-importing is harmless.
- **CSV** is for spreadsheets. Both apps write identical bytes; on import,
  changed cells become new local edits, new rows need only a title, and
  bad rows are reported by spreadsheet row number while the rest import.

On the phone, imported changes are marked for sync like any other edit.

## 9. Offline behaviour and failures

| Situation | Behaviour |
|---|---|
| No network when scanning | Barcode decoding still works; the ISBN can be saved for later and looked up from the list's "waiting for lookup" banner. |
| A catalogue is down | The other provider is tried; only if all fail is an error shown. |
| Computer unreachable during sync | Nothing changes; WorkManager retries; the next sync sends everything still marked changed. |
| Phone clock wrong | The desktop clamps far-future times; the phone warns when its clock differs from the computer's by more than 5 minutes. |
| Invalid record from a file or phone | Rejected with a reason; everything else proceeds. |

## 10. Key decisions

| Decision | Reason |
|---|---|
| Native apps on each platform, shared written spec and vectors | Best camera and recognition support on Android, native look on Ubuntu; the vectors keep behaviour identical. |
| Desktop is the sync hub; LAN only | No cloud account or hosting; household data stays at home. |
| Last-writer-wins per book with tombstones | Simple, predictable, and adequate for a household where conflicting edits are rare. |
| Open Library primary, Google Books only with a key | Google Books' keyless quota is zero; Open Library is free and open. |
| Bundled ML Kit models | Offline recognition, no Google Play services dependency. |
| GTK 4 / libadwaita from the Ubuntu archive | Native look and a `.deb` whose dependencies all come from Ubuntu. |
| Cover search ranks by evidence instead of guessing the title | The guessing rule failed on real covers (section 6.3). |
