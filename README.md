# Home Library

Catalogue the books you own and keep track of where each one is: home,
work, ranch, loaned (and to whom) or somewhere else.

- **Android app**: scan a book's barcode or photograph its cover to
  identify the exact edition, using on-device recognition and Open Library.
- **Ubuntu app** (GTK 4): the same features on the desktop, with webcam or
  photo scanning, and the hub that phones sync with over the home network.
- **Sync** between the phone and the computer, conflict-safe and tolerant
  of being offline; **CSV and JSON** import and export for spreadsheets
  and backups.

<img src="docs/images/android/book-list.png" width="240" alt="The Android app"> <img src="docs/images/desktop/book-list.png" width="480" alt="The Ubuntu app">

## Getting it

- **Android 8.0+**: build the APKs (below) and install
  `app-arm64-v8a-release.apk` on the phone (see the
  [user manual](docs/user-manual.md#11-android-phone-android-80-or-later)).
- **Ubuntu 24.04**: build the `.deb` (below) and install it with
  `sudo apt install ./library-desktop_0.1.0_all.deb`.

CI builds both on every push; the debug APKs and the `.deb` can be
downloaded from each run's artifacts on GitHub.

## Building

```bash
cd android && ./gradlew assembleRelease        # needs the Android SDK; see docs/implementation.md
cd desktop && packaging/build-deb.sh           # -> desktop/dist/library-desktop_0.1.0_all.deb
```

Release APKs are signed with your own key: create it once with
`android/scripts/create-release-key.sh`.

## Documentation

| Document | For |
|---|---|
| [User manual](docs/user-manual.md) | Installing and using both apps |
| [Architecture](docs/architecture.md) | How the system is designed and why |
| [Implementation guide](docs/implementation.md) | Code layout, building, testing, making changes |
| [Sync protocol](docs/sync-protocol.md), [Book identification](docs/lookup.md), [Import and export](docs/exchange.md) | The rules both apps implement, with test vectors in [`spec/`](spec/README.md) |
| [Development plan](docs/development-plan.md) | Requirements, milestones and risks |

## Repository

| Path | Contents |
|---|---|
| `android/` | Kotlin / Jetpack Compose app |
| `desktop/` | Python / GTK 4 app and its Debian packaging |
| `spec/` | Shared schema, test vectors and recorded catalogue responses |
| `docs/` | The documents above and their screenshots |

Licensed under the [MIT License](LICENSE).
