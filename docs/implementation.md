# Home Library - Implementation Guide

How the code is laid out, how to build and test it, and how to make the
common kinds of change. The design is described in
[architecture.md](architecture.md).

## 1. Repository layout

```
library/
  LICENSE                     MIT
  README.md
  docs/
    development-plan.md       plan, milestones, risks
    architecture.md           design (this guide's companion)
    implementation.md         this file
    user-manual.md            for people using the apps
    sync-protocol.md          normative: sync wire format and rules
    lookup.md                 normative: barcode, catalogue and cover-search rules
    exchange.md               normative: CSV and JSON import/export
    images/                   screenshots used by the manual
  spec/
    schema.sql                the book table (copied into the desktop package)
    test-vectors/*.json       cases both test suites run
    fixtures/                 recorded Open Library responses; synthetic Google Books ones
  android/                    Gradle project (app module: org.home.library)
    app/src/main/java/org/home/library/
      LibraryApp.kt           application object: database, repositories, sync engine
      MainActivity.kt         Compose host; asks for a sync on start
      data/                   Book, BookDao, LibraryDatabase, BookRepository, BookValidator,
                              BookJson, Isbn, Exchange, SettingsRepository, PendingLookups
      lookup/                 Barcode, Candidate, OpenLibrary, GoogleBooks, CoverSearch, LookupService
      sync/                   SyncEngine, SyncClient, PairingInfo, SyncWork (worker + scheduler)
      ui/                     list/, edit/, scan/, cover/, settings/, sync/, exchange/, common/, theme/
    app/src/test/             JVM and Robolectric tests (no device needed)
    app/schemas/              exported Room schemas, used by MigrationTest
    scripts/create-release-key.sh, publish-apk.sh
  desktop/                    Python package library_desktop
    library_desktop/
      app.py                  entry point
      data/                   book, repository (sqlite3), validation, isbn, exchange,
                              settings, pairing, pending, schema.sql
      lookup/                 barcode, candidate, openlibrary, googlebooks, cover, service
      scan/                   webcam (GStreamer), barcode (ZBar), ocr (Tesseract C API)
      flows/                  toolkit-free screen logic: scan, cover, form, pending
      sync/                   service (protocol), http (server), __main__ (headless command)
      ui/                     GTK 4 / libadwaita windows and dialogs
    tests/                    pytest suite, including GTK tests on a private Broadway display
    tools/screenshots.py      renders the manual's desktop screenshots offscreen
    packaging/                .desktop file, icon, AppStream metadata, man pages,
                              Debian copyright and changelog, build-deb.sh, test-deb-in-docker.sh
  bin/home-library.apk        latest published Android build (see 2.4)
  .github/workflows/ci.yml
```

## 2. Android

### 2.1 Prerequisites

- JDK 17 or newer (developed with 21).
- Android SDK with platform 35. Without Android Studio:

  ```bash
  # unpack the command-line tools to ~/Android/Sdk/cmdline-tools/latest, then
  ~/Android/Sdk/cmdline-tools/latest/bin/sdkmanager --sdk_root=$HOME/Android/Sdk --licenses
  ~/Android/Sdk/cmdline-tools/latest/bin/sdkmanager --sdk_root=$HOME/Android/Sdk "platforms;android-35" "build-tools;35.0.0" "platform-tools"
  ```

- Point Gradle at the SDK with `ANDROID_HOME`, or a git-ignored
  `android/local.properties` containing `sdk.dir=/home/you/Android/Sdk`.

The Gradle wrapper downloads Gradle itself (pinned with a checksum).

### 2.2 Building

Run from `android/`:

| Command | Result |
|---|---|
| `./gradlew assembleDebug` | `app/build/outputs/apk/debug/app-<abi>-debug.apk` and `app-universal-debug.apk` |
| `./gradlew testDebugUnitTest` | All unit, Robolectric and Compose UI tests |
| `./gradlew lintDebug` | Android lint; report in `app/build/reports/` |
| `./gradlew assembleRelease` | Shrunk release APKs, signed if a release key is configured (2.3) |
| `./gradlew assembleRelease -Plibrary.signWithDebugKey=true` | Release build signed with the debug key, for testing only |

APKs are split per processor family: most phones need
`app-arm64-v8a-*.apk`; `app-universal-*.apk` runs anywhere but is larger.

### 2.3 Release signing

The release key is the publisher's identity and is never stored in the
repository. Create it once:

```bash
android/scripts/create-release-key.sh
```

`keytool` asks for passwords; the script then prints the four lines to
put in `~/.gradle/gradle.properties` (`library.release.storeFile`,
`storePassword`, `keyAlias`, `keyPassword`). Back up the keystore and
passwords: every update must be signed with the same key or phones will
refuse to install it over the existing app.

### 2.4 Publishing the APK for download

```bash
android/scripts/publish-apk.sh
```

builds the release APK, refuses to continue if it is signed with the debug
key, copies the arm64 APK to `bin/home-library.apk`, and commits and pushes
only that file. Phones can then download it from
`https://raw.githubusercontent.com/apease/library/main/bin/home-library.apk`. Each
publish adds about 20 MB to the repository history; bump `versionCode` and
`versionName` in `app/build.gradle.kts` for each release.

### 2.5 Running on an emulator

```bash
~/Android/Sdk/cmdline-tools/latest/bin/sdkmanager --sdk_root=$HOME/Android/Sdk "emulator" "system-images;android-35;default;x86_64"
~/Android/Sdk/cmdline-tools/latest/bin/avdmanager create avd -n library35 -k "system-images;android-35;default;x86_64" -d pixel_6
~/Android/Sdk/emulator/emulator -avd library35 -camera-back emulated -camera-front none
adb install -r app/build/outputs/apk/debug/app-x86_64-debug.apk
```

The emulator reaches the host computer at `10.0.2.2`, so a desktop sync
server running on `127.0.0.1:8765` is paired with a code whose host is
`10.0.2.2`. The emulator's camera cannot scan real barcodes; use **Type
ISBN**, or push a photo with `adb push` and use **Choose photo**.

## 3. Ubuntu desktop app

### 3.1 Prerequisites

Everything comes from the Ubuntu 24.04 archive:

```bash
sudo apt install python3-gi gir1.2-gtk-4.0 gir1.2-adw-1 libgtk-4-bin \
  gir1.2-gstreamer-1.0 gir1.2-gst-plugins-base-1.0 gstreamer1.0-plugins-good \
  python3-pil python3-pyzbar python3-qrcode libtesseract5 tesseract-ocr-eng python3-pytest
```

Use the system Python (`/usr/bin/python3`): PyGObject is installed for
it, not for Conda or virtual environments.

### 3.2 Running from source

```bash
cd desktop
/usr/bin/python3 -m library_desktop.app          # the window
/usr/bin/python3 -m library_desktop.sync --help  # the headless sync server
```

Useful environment variables: `LIBRARY_CAMERA=off` (never open a camera)
or `LIBRARY_CAMERA=/dev/video2` (pick one); `XDG_DATA_HOME` and
`XDG_CONFIG_HOME` to keep a test library away from the real one in
`~/.local/share/library/`.

### 3.3 Testing and linting

```bash
cd desktop
/usr/bin/python3 -m pytest -q                    # whole suite
LIBRARY_LIVE_TESTS=1 /usr/bin/python3 -m pytest -q -k live   # also hit the real Open Library
python3 -m black library_desktop tests tools && python3 -m flake8 --max-line-length 120 --extend-ignore E203 library_desktop tests tools
```

The GTK tests (`tests/test_ui.py`) start their own Broadway display
(`gtk4-broadwayd`, from `libgtk-4-bin`), so they never open windows on
your screen and never use the real camera. Barcode and OCR tests skip
themselves when ZBar or Tesseract's English data is missing.

### 3.4 Packaging

```bash
cd desktop
packaging/build-deb.sh               # -> dist/library-desktop_<version>_all.deb
lintian dist/library-desktop_*_all.deb
packaging/test-deb-in-docker.sh      # install, run and remove in a clean Ubuntu 24.04 container
```

The version comes from `pyproject.toml`. Update `packaging/changelog`
with each release. The package installs to
`/usr/lib/python3/dist-packages/library_desktop`, adds `library-desktop`
and `library-desktop-sync` to `/usr/bin`, and declares its Ubuntu
dependencies so `apt install ./library-desktop_*.deb` pulls them in.

### 3.5 Screenshots

```bash
cd desktop && /usr/bin/python3 tools/screenshots.py ../docs/images/desktop
```

renders the main window and dialogs with sample data on a private
display, with the camera off. Android screenshots were taken on the
emulator with `adb exec-out screencap -p`.

## 4. Tests

| Kind | Android | Desktop |
|---|---|---|
| Shared vectors | `SharedVectorsTest`, `LookupVectorsTest`, `SyncClientVectorsTest`, `ExchangeVectorsTest` | `test_shared_vectors`, `test_lookup_vectors`, `test_sync_server`, `test_exchange` |
| Storage | `BookRepositoryTest`, `SchemaParityTest`, `SettingsRepositoryTest` (Robolectric Room, temp DataStore) | `test_repository`, `test_settings` (temporary SQLite files) |
| Screen logic | `ViewModelsTest`, `SyncViewModelTest`, `BookFormTest` | `test_flows` |
| UI | `LocationPickerTest` (Compose on Robolectric) | `test_ui` (GTK on Broadway) |
| Network | `LookupServiceTest` with a scripted fetcher and MockWebServer | `test_lookup_service` with a fake fetcher and a local HTTP server |
| End to end | `EndToEndSyncTest`: two phones sync through the real desktop server started with `python3 -m library_desktop.sync` | `test_sync_server` HTTP and headless-command tests |
| Recognition | (ML Kit runs only on a device) | `test_scan_backends`: generated EAN-13 images, a drawn cover |

`LIBRARY_LIVE_TESTS=1` enables one live Open Library test on each
platform; everything else is offline. Robolectric tests use a plain
`Application` (`app/src/test/resources/robolectric.properties`) so the
real one does not start WorkManager.

## 5. Continuous integration

`.github/workflows/ci.yml` runs on every push:

- **android**: unit tests, debug APKs (uploaded as an artifact), and a
  debug-key release build to prove R8 shrinking works.
- **desktop**: installs the Ubuntu dependencies, runs pytest, builds the
  `.deb`, runs lintian, `desktop-file-validate` and `appstreamcli`, and
  uploads the `.deb`.
- **deb-install**: on a fresh runner, installs the uploaded `.deb` with
  apt, runs the installed commands and removes it again.

## 6. Making common changes

### 6.1 Adding a field to books

1. Add the column to `spec/schema.sql` and copy the file to
   `desktop/library_desktop/data/schema.sql` (a test checks they match).
2. Android: add the property to `data/Book.kt`, increase the version in
   `LibraryDatabase` and add a Room migration (the exported schema in
   `app/schemas/` is the starting point). Add it to `BookJson`, `BookDraft`
   and the edit form.
3. Desktop: add it to `Book`/`BookDraft`, `to_wire`/`from_wire` and the
   repository's column list, and add an `ALTER TABLE` step to `migrate()`
   in `data/repository.py` (it checks `PRAGMA table_info`, so it is safe
   to run on every start). `PRAGMA user_version` is currently 2. Keep a
   copy of the old schema in `tests/fixtures/` and extend
   `test_migration.py`; on Android extend `MigrationTest`, which builds
   the old database from `app/schemas/`.
4. Update [sync-protocol.md](sync-protocol.md) section 5 and the vectors.
   Unknown fields are ignored on the wire, so older apps keep working.
5. If the field belongs in CSV, change the column list in
   [exchange.md](exchange.md), both `Exchange`/`exchange.py`, and the
   byte-exact export vector.

### 6.2 Adding a location

Locations are a closed set in four places that must agree: the
`location` `CHECK` in `spec/schema.sql`, `Location` in Kotlin and Python,
and the validation vectors. A new location needs a schema migration on
both platforms (6.1) and labels in both UIs (`LocationPicker`,
`flows/form.py`). Rooms (`sub_location`) are not in the schema's
`CHECK`: they are listed in `Location` (`subLocations` /
`SUB_LOCATIONS`) in both apps and in the validation vectors, so adding a
room, or rooms for another location, needs no migration. Older apps
drop a room they do not know when they save the book, so update both
apps together.

### 6.3 Adding a book catalogue

Write a parser that turns the provider's response into `Candidate`s, add
fixtures under `spec/fixtures/` and a vector file, extend
[lookup.md](lookup.md) with when it is asked, and call it from
`LookupService` on both platforms.

### 6.4 Changing the sync protocol

Additive changes (new optional fields) need no version change. Anything
else needs `protocol: 2`: the server answers `426` to versions it does not
speak, so ship the desktop first and keep it accepting version 1 until the
phones are updated.

## 7. Conventions

- Source, scripts and docs are plain ASCII.
- Commits follow Conventional Commits (`feat:`, `fix:`, `docs:`, ...).
- Kotlin follows the official style; Python is formatted with black at
  120 columns and checked with flake8.
- Comments explain *why* when it is not obvious; public items have doc
  comments.

## 8. Known limitations and next steps

| Area | Limitation | Possible next step |
|---|---|---|
| Sync security | Plain HTTP on the LAN with a bearer token | TLS with a certificate pinned at pairing (protocol 1.1) |
| Testing | Live camera scanning not yet tried on a physical phone; sync not yet tried over real Wi-Fi | Manual acceptance run (manual appendix) |
| Google Books | Fixtures are synthetic: no API key was available | Record real responses with a key |
| Search | Case-insensitive matching covers ASCII letters only (SQLite `LIKE`) | Store a folded search column |
| Dependencies | Android libraries date from late 2024 (lint lists newer versions) | Update deliberately in one change, starting with the Android Gradle Plugin |
| Desktop sync server | Requests are processed one at a time | Fine for a household; revisit only if many phones sync at once |
