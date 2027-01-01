# Home Library Filing System - Software Development Plan

Version 1.1 - 2026-12-25 - Status: approved; M0-M9 complete (M9 awaiting review)

## 1. Purpose and scope

A personal system for cataloguing the books a household owns and tracking
where each one is. It has two applications that share one data model:

- **Library for Android** - an installable APK. The user photographs a
  book's barcode (ISBN/EAN-13 or UPC) or its front cover, the app
  identifies the exact edition, and stores a record locally.
- **Library for Ubuntu** - a desktop application for Ubuntu 24.04 with the
  same functions (add by barcode image, webcam, cover image, or manual
  entry; browse; edit; set location), plus the sync endpoint the phone
  talks to.

The two databases are kept consistent by a two-way sync over the home or
office LAN.

Out of scope for version 1: multi-user accounts, cloud hosting, lending
reminders, iOS, Windows/macOS packaging.

## 2. Requirements

### 2.1 Functional

| ID | Requirement |
|----|-------------|
| F1 | Capture a book's barcode with the camera and decode it on the device. |
| F2 | Accept ISBN-13 (EAN-13 978/979), ISBN-10, and UPC-A barcodes. |
| F3 | Capture a photo of the cover; extract its text and search for matching books. |
| F4 | Resolve a barcode or cover search to one exact book (edition) via online bibliographic services, letting the user choose when there are several candidates. |
| F5 | Store each book with at least **title, author(s), publisher**; also ISBN-13/10, publication year, page count, cover thumbnail URL, notes, date added. |
| F6 | Each book has a **location**: `home`, `work`, `ranch`, `loaned`, `other`. |
| F7 | `loaned` and `other` prompt for free text (who it is loaned to / where it is). |
| F8 | A **default location** is persisted in settings, applied to new books, and changeable at any time. |
| F9 | Browse, search (title/author/publisher/ISBN), filter by location, edit, and delete books. |
| F10 | Manual entry and manual ISBN entry when no camera or network is available. |
| F11 | Two-way sync between the phone and the Ubuntu database; edits and deletes on either side propagate. |
| F12 | The Ubuntu app duplicates F1-F10 (camera = webcam or image file). |
| F13 | Export/import the catalogue as CSV and JSON on both platforms (backup and migration). |

### 2.2 Non-functional

| ID | Requirement |
|----|-------------|
| N1 | Works offline; only lookup and sync need a network. Scans made offline are queued for lookup. |
| N2 | Barcode decoding is on-device (no image is uploaded anywhere). |
| N3 | Data persists across restarts, app upgrades and reboots. |
| N4 | Sync is safe to interrupt and repeat (idempotent), and never silently loses an edit. |
| N5 | Sync is authenticated; only a paired phone can read or write the desktop DB. |
| N6 | Android 8.0 (API 26) or later; Ubuntu 24.04 LTS. |
| N7 | No paid services or API keys are required for basic operation. |

## 3. Technology decisions

### 3.1 Android

| Concern | Choice | Reason |
|---------|--------|--------|
| Language / UI | Kotlin, Jetpack Compose, Material 3 | Current Android standard |
| Camera | CameraX | Stable lifecycle-aware camera API |
| Barcode | ML Kit Barcode Scanning (bundled model) | On-device, offline, handles EAN-13/UPC-A/ISBN; no Play Services dependency with the bundled variant |
| Cover text | ML Kit Text Recognition (bundled Latin model) | On-device OCR of title/author on the cover |
| Persistence | Room (SQLite) | Typed DAOs, migrations, Flow-based queries |
| Settings | Jetpack DataStore (Preferences) | Persistent default location, sync pairing |
| HTTP | OkHttp + kotlinx.serialization | Lookup APIs and sync client |
| Background | WorkManager | Deferred lookups and periodic/opportunistic sync |
| Build | Gradle (Kotlin DSL) with wrapper, Android Gradle Plugin, min SDK 26, target SDK 35 | |

### 3.2 Ubuntu desktop

| Concern | Choice | Reason |
|---------|--------|--------|
| Language / UI | Python 3.12, GTK 4 + libadwaita via PyGObject | Native Ubuntu look; all pieces ship in the Ubuntu archive (`python3-gi`, `gir1.2-gtk-4.0`, `gir1.2-adw-1`) |
| Barcode | ZBar (`python3-pyzbar`, `libzbar0`) | Decodes EAN-13/UPC-A from images |
| Webcam | GStreamer `v4l2src` + `appsink` (`gstreamer1.0-plugins-good`, GI bindings) | Already part of Ubuntu desktop installs; frames go straight to GTK and ZBar. `LIBRARY_CAMERA` picks a device or `off` |
| Cover text | Tesseract C API via ctypes (`libtesseract5`, `tesseract-ocr-eng`) | Offline OCR with per-line bounding boxes (needed for the cover query) and no extra Python packages |
| Persistence | SQLite (stdlib `sqlite3`) | Same schema as the phone |
| Sync server | stdlib `http.server` in a background thread | No extra dependencies; LAN only |
| Packaging | `.deb` built with `dpkg-deb`, plus a `pip install`-able source package | Installable on Ubuntu |

Both platforms implement the lookup and sync logic natively (Kotlin and
Python). To keep them from drifting, the wire format and merge rules are
written down once in `docs/sync-protocol.md`, and both test suites run the
same JSON test vectors from `spec/test-vectors/`.

### 3.3 Book identification

1. **Barcode path (exact).**
   - EAN-13 starting 978/979 -> ISBN-13 directly.
   - ISBN-10 is converted to ISBN-13.
   - UPC-A (mass-market paperbacks): neither provider maps a UPC to a book,
     so the app keeps the UPC and asks the user to scan the ISBN barcode on
     the inside cover or copyright page, or to type the ISBN.
   - Lookup order: Open Library `/api/books?bibkeys=ISBN:{isbn}&jscmd=data`
     (one request returns resolved author and publisher names), then Google
     Books `volumes?q=isbn:{isbn}` only when the user has set an API key (the
     keyless quota is zero). A complete Open Library hit wins; otherwise
     fields missing from one source are filled from the other.
2. **Cover path (probabilistic).** OCR the cover, clean the lines, search
   Open Library (and Google Books with a key) with the most prominent
   lines, and rank results by how much of each book's title and authors
   appears anywhere on the cover. Open Library results are works, so
   choosing one lists its editions; the user's choice of edition fixes the
   exact book. Full rules: [lookup.md](lookup.md).
3. **Manual path.** Type an ISBN, or fill in the fields by hand.

Duplicate detection: adding a book whose ISBN already exists asks whether
this is a second copy or the same book.

## 4. Architecture overview

```
 Android app                                   Ubuntu app
 +--------------------------+                  +--------------------------+
 | Compose UI               |                  | GTK4/libadwaita UI       |
 | ViewModels               |                  | Controllers              |
 +--------------------------+                  +--------------------------+
 | Scan (CameraX+ML Kit)    |                  | Scan (GStreamer+ZBar,    |
 | Lookup (OpenLib, GBooks) |                  |   Tesseract)             |
 | Repository               |                  | Lookup (OpenLib, GBooks) |
 | Sync client (WorkManager)|  HTTP/JSON, LAN  | Repository               |
 | Room / SQLite            | <--------------> | Sync server  | SQLite    |
 +--------------------------+  bearer token    +--------------------------+
```

The desktop is the sync hub: it keeps a monotonically increasing change
sequence, and each phone asks for "everything after sequence N" and pushes
its own pending changes. More than one phone can pair with the same
desktop.

## 5. Data model

Table `book` (identical columns on both platforms):

| Column | Type | Notes |
|--------|------|-------|
| `id` | TEXT (UUID v4) | Primary key, generated on the creating device |
| `title` | TEXT NOT NULL | |
| `subtitle` | TEXT | |
| `authors` | TEXT NOT NULL | JSON array of names, display joined by "; " |
| `publisher` | TEXT NOT NULL | Empty string allowed when unknown |
| `published_year` | INTEGER | |
| `isbn13` | TEXT | Normalised, digits only |
| `isbn10` | TEXT | |
| `upc` | TEXT | |
| `page_count` | INTEGER | |
| `cover_url` | TEXT | |
| `location` | TEXT NOT NULL | One of `home`, `work`, `ranch`, `loaned`, `other` |
| `location_detail` | TEXT | Required (non-empty) when location is `loaned` or `other` |
| `sub_location` | TEXT | Optional room; only for `home` (added in 0.2.0) |
| `notes` | TEXT | |
| `source` | TEXT | `openlibrary`, `googlebooks`, `manual` |
| `created_at` | INTEGER | Unix ms |
| `updated_at` | INTEGER | Unix ms, set on every local edit |
| `updated_by` | TEXT | Device id of the last editor |
| `deleted` | INTEGER | 0/1 tombstone; rows are never hard-deleted before sync |
| `dirty` | INTEGER | Phone only: 1 = not yet pushed |
| `server_seq` | INTEGER | Desktop only: sequence of last change |

Settings (DataStore on Android, `~/.config/library/settings.json` on
Ubuntu): `default_location`, `default_location_detail`, `device_id`,
paired server URL and token, optional Google Books API key.

## 6. Sync design

- **Transport:** HTTP/JSON on the LAN; the desktop listens on port 8765
  (configurable). TLS is optional in v1 (self-signed, pinned at pairing)
  and planned as default in v1.1.
- **Pairing:** the desktop shows a QR code containing its URL and a random
  256-bit token; the phone scans it (same scanner as books). Manual entry
  is also supported. Tokens can be revoked on the desktop.
- **Protocol:** one endpoint, `POST /api/v1/sync`, request
  `{device_id, server_id, since_seq, changes[]}`, response
  `{accepted[], rejected[], changes[], next_seq, more}`. The phone sends
  all rows with `dirty=1`; the server merges them and returns the stored
  version of each one it accepted (winning or not) plus every row with
  `server_seq > since_seq`, paged. The phone stores `next_seq` and clears
  `dirty` only for rows unchanged since they were sent.
- **Merge rule:** per-record last-writer-wins on `(updated_at, updated_by)`;
  a delete is just an update with `deleted=1`, so it wins or loses by the
  same rule. Clock skew is bounded by the server, which clamps an
  `updated_at` more than 24 h in the future to its own time (rejecting it
  would make the phone resend it forever).
- **Idempotency:** applying the same change twice is a no-op, so an
  interrupted sync is simply retried.
- **Triggers:** manual "Sync now", on app start, and a periodic
  WorkManager job when on unmetered Wi-Fi.

Full details go in `docs/sync-protocol.md`.

## 7. Repository layout

```
library/
  README.md
  LICENSE
  docs/
    development-plan.md      (this file)
    architecture.md
    implementation.md
    sync-protocol.md
    user-manual.md
  spec/
    schema.sql               shared table definition
    test-vectors/            JSON cases for ISBN, lookup parsing, merge
  android/                   Gradle project -> app-release.apk
    app/src/main/java/...    ui/, scan/, lookup/, data/, sync/
    app/src/test/...         JVM unit tests
    app/src/androidTest/...  instrumented tests
  desktop/                   Python package `library_desktop`
    library_desktop/         ui/, scan/, lookup/, data/, sync/
    tests/
    packaging/               .desktop file, icon, deb build script
  .github/workflows/         CI: Android build+tests, Python tests
```

## 8. Work breakdown and milestones

| # | Milestone | Deliverables | Exit criteria |
|---|-----------|--------------|---------------|
| M0 | Project setup | Repo, plan, CI skeleton, Android SDK + Gradle wrapper, Python package skeleton | Empty app builds to APK; `pytest` runs. Done 2026-12-25 |
| M1 | Shared spec | `schema.sql`, sync protocol doc, test vectors (ISBN checksums, ISBN-10<->13, UPC, merge cases, API response fixtures) | Reviewed. Done 2026-12-25 |
| M2 | Core data layer | Room entities/DAO/repository; Python SQLite repository; default-location settings | Unit tests pass on both. Done 2026-12-25 |
| M3 | Lookup | ISBN normalisation; Open Library and Google Books clients with fixture-based tests; candidate ranking for cover search | Tests pass against recorded fixtures; live smoke test. Done 2026-12-25; Google Books fixtures are synthetic until an API key is available |
| M4 | Android UI + scanning | Book list, search/filter, detail/edit with location picker and conditional detail prompt, settings, CameraX barcode screen, cover OCR screen, candidate chooser, manual entry | Can add a real book by barcode and by cover on a device/emulator. Done 2026-12-25 on an emulator: typed ISBN and picked cover photo with live Open Library and on-device OCR; live camera scanning still needs a physical phone |
| M5 | Ubuntu UI + scanning | Same screens in GTK4; webcam and image-file scanning; Tesseract cover OCR | Same scenarios pass on Ubuntu. Done 2026-12-25: UI tests on a private Broadway display; barcode/OCR backend tests run in CI (packages not yet installed on the dev machine) |
| M6 | Sync | Desktop server with pairing QR and token store; Android client and WorkManager job; conflict handling | Shared merge vectors pass; end-to-end sync test (desktop server + JVM client) passes; manual phone<->desktop test. Done 2026-12-25: all sync vectors pass on both sides; two-phone end-to-end test against the real desktop server; emulator<->desktop sync checked both ways |
| M7 | Import/export | CSV and JSON on both ([exchange.md](exchange.md)) | Round-trip tests. Done 2026-12-25: shared vectors incl. byte-exact CSV export pass on both; desktop CSV to phone and phone JSON to desktop checked on the emulator |
| M8 | Packaging | Signed release APK (R8 shrinking, per-ABI APKs); `.deb` for Ubuntu | APK installs on a device; `.deb` installs on clean 24.04. Done 2026-12-25: R8 release build (arm64 APK 21 MB, was 78 MB debug) works on the emulator incl. lookup and sync; release key is created by the owner with `android/scripts/create-release-key.sh`; `.deb` built by `desktop/packaging/build-deb.sh`, lintian-checked and installed on a fresh runner in CI |
| M9 | Documentation | Architecture, implementation, user manual (with screenshots) | Reviewed. Written 2026-12-25: [architecture.md](architecture.md), [implementation.md](implementation.md), [user-manual.md](user-manual.md); awaiting owner review |

M2-M3 can proceed in parallel on both platforms; M4 and M5 are
independent once M3 is done; M6 needs M2 on both sides.

## 9. Testing strategy

- **Unit tests:** ISBN/UPC parsing and checksums, lookup response parsing
  (recorded JSON fixtures, no network), candidate ranking, location
  validation (detail required for `loaned`/`other`), merge rules.
- **Shared vectors:** `spec/test-vectors/*.json` consumed by both JUnit
  and pytest so the two implementations agree.
- **Integration:** Room DAO tests; Python repository tests on a temp DB;
  sync end-to-end with a real desktop server process and the Kotlin sync
  client run from JVM tests.
- **UI:** Compose UI tests for the location picker and edit flow; manual
  test script for camera paths (camera cannot be emulated reliably).
- **Manual acceptance:** a checklist in `docs/user-manual.md` appendix,
  run on a physical phone with ~20 real books including a mass-market
  paperback (UPC), an old book without barcode (cover/manual), and a
  book with two editions.
- **CI:** GitHub Actions builds the debug APK, runs JVM tests and pytest
  on each push.

## 10. Build and release

- **Android:** `./gradlew assembleRelease` produces
  `android/app/build/outputs/apk/release/app-release.apk`, signed with a
  keystore kept outside the repo (path and passwords from
  `~/.gradle/gradle.properties`). A debug APK (`assembleDebug`) is
  installable for testing via `adb install` or by copying the file to the
  phone and allowing "install unknown apps".
- **Ubuntu:** `desktop/packaging/build-deb.sh` produces
  `library-desktop_<ver>_all.deb`; dependencies are declared on Ubuntu
  packages so `sudo apt install ./library-desktop_*.deb` pulls them in.
- Versioning: SemVer, same version for both apps; the sync protocol has
  its own version (`/api/v1`).

## 11. Environment prerequisites

Current machine status (checked 2026-12-25):

| Item | Status |
|------|--------|
| JDK 21 | installed |
| Android SDK (cmdline-tools, platform 35, build-tools) | **missing - must be downloaded from Google (~1-2 GB installed)** |
| Gradle | not installed; the Gradle wrapper downloads it (~150 MB) |
| python3-gi, GTK 4, libadwaita, libzbar | installed |
| python3-pyzbar, tesseract-ocr-eng, python3-pytest | to install via apt (GStreamer, libtesseract5, libzbar0 already present) |
| GitHub CLI | installed and authenticated |

## 12. Risks and mitigations

| Risk | Impact | Mitigation |
|------|--------|------------|
| UPC on mass-market paperbacks does not map to an ISBN in public APIs | Book not found | Prompt to scan the inside ISBN or type it; fall back to cover search |
| Cover OCR is unreliable (stylised fonts, artwork read as text, authors larger than titles) | Wrong or no match | Search with several prominent lines and rank by how much of each title and author appears on the cover, tolerating one-letter slips (lookup.md 6, revised 2026-12-25 after the first rule failed on real covers); always confirm; editable search; manual entry |
| Open Library / Google Books rate limits or outages | Lookups fail | Two providers; queue and retry offline scans; optional API key. Observed 2026-12-25: keyless Google Books returned HTTP 429, so Open Library is primary and a key may be needed for Google Books |
| Phone and desktop clocks differ | Wrong conflict winner | Server-side future-time bound; tie-break on device id; conflict count reported to the user |
| LAN sync exposed to other devices on the network | Data disclosure | Bearer token from QR pairing; bind to LAN interface; TLS in v1.1 |
| Two implementations drift | Sync bugs | Single written spec plus shared test vectors run by both suites |
| Android toolchain size / download | Setup time | One-time install documented in `docs/implementation.md` |

## 13. Documentation deliverables

- `docs/architecture.md` - components, data flow, sync design, decisions.
- `docs/implementation.md` - code layout, build setup, how to run tests,
  how to extend (new lookup provider, new location value).
- `docs/sync-protocol.md` - wire format and merge rules.
- `docs/lookup.md` - book identification rules.
- `docs/exchange.md` - CSV and JSON import and export.
- `docs/user-manual.md` - installing both apps, adding books, locations
  and default location, loans, search, pairing and sync, backup,
  troubleshooting.

## 14. Open questions for the owner

1. Ubuntu UI toolkit: GTK 4/libadwaita (native, apt-only dependencies) is
   proposed; Qt or a local web UI are alternatives.
2. Should the sync also run over the internet (e.g. via a VPN such as
   Tailscale), or is LAN-only acceptable for v1?
3. Should cover photos themselves be stored, or only the cover thumbnail
   URL from the lookup service?
4. Is a single shared catalogue enough, or should each book record which
   household member owns it?
5. GitHub repository visibility: private (proposed) or public?
