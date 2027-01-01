# Home Library - User Manual

Home Library keeps a catalogue of your books and remembers where each one
is: **Home**, **Work**, **Ranch**, **Loaned** (and to whom) or **Other**
(and where). Add books from your phone by scanning the barcode or
photographing the cover, browse and edit them on the phone or on your
Ubuntu computer, and let the two keep each other up to date over your home
network.

Contents:

1. [Installing](#1-installing)
2. [The book list](#2-the-book-list)
3. [Adding books](#3-adding-books)
4. [Locations and loans](#4-locations-and-loans)
5. [Editing and deleting](#5-editing-and-deleting)
6. [Syncing the phone and the computer](#6-syncing-the-phone-and-the-computer)
7. [Backup, spreadsheets and moving books between devices](#7-backup-spreadsheets-and-moving-books-between-devices)
8. [Settings](#8-settings)
9. [Troubleshooting](#9-troubleshooting)
10. [Privacy](#10-privacy)

Appendix: [acceptance checklist](#appendix-acceptance-checklist)

## 1. Installing

### 1.1 Android phone (Android 8.0 or later)

You install the app from an APK file rather than from the Play Store.

1. Get the APK onto the phone. The simplest way is to open
   <https://raw.githubusercontent.com/apease/library/main/bin/home-library.apk> in the
   phone's browser, which downloads the latest published build. Or copy a file you built (USB cable, email to
   yourself, or a cloud folder). Most phones need **`app-arm64-v8a-release.apk`**; if that one
   will not install, use **`app-universal-release.apk`**, which runs on
   any phone.
2. Open the file on the phone (from the browser's downloads or the Files
   app). Android asks to allow installing apps from that source (for
   example the browser or file manager); allow it.
3. Tap **Install**, then **Open**.
4. The first time you scan, allow the app to use the camera.

To update later, install the newer APK the same way; your books are kept.
Android only accepts an update signed with the same key as the installed
app, so always install builds made from the same release key.

### 1.2 Ubuntu computer (Ubuntu 24.04)

Install the package file with apt, which also installs everything it
needs:

```bash
sudo apt install ./library-desktop_0.2.0_all.deb
```

(Keep the `./`, or give the full path to the file.) A notice saying the
download was "performed unsandboxed as root" is harmless.

Start **Home Library** from the applications menu, or run
`library-desktop`. To show QR codes when pairing phones, also install
`python3-qrcode` (recommended, not required).

Your library is stored in `~/.local/share/library/` and settings in
`~/.config/library/`. Removing the package (`sudo apt remove
library-desktop`) leaves your library in place.

## 2. The book list

<img src="images/android/book-list.png" width="270" alt="Book list on the phone">

Both apps open on your list of books, sorted by title, with each book's
cover, authors and location.

- **Search** by title, author, publisher or ISBN. Type part of a word;
  case does not matter for English letters.
- **Filter by location** with the chips on the phone (All, Home, Work,
  ...) or the location menu on the computer.
- Tap or click a book to see and edit it.

![Book list on the computer](images/desktop/book-list.png)

On the computer, the **Add Book** menu is at the top left, and the main
menu (three lines, top right) has import, export, preferences and About.
Keyboard shortcuts: **Ctrl+N** add by hand, **Ctrl+B** scan a barcode,
**Ctrl+F** search, **Ctrl+,** preferences, **Ctrl+Q** quit.

## 3. Adding books

Tap **Add book** on the phone (or **Add Book** on the computer) and pick a
method. Whichever you use, you get a filled-in form to check before
saving, and the book starts at your **default location** (section 8).

### 3.1 Scan the barcode (best)

Point the camera at the barcode on the back cover. When it reads an ISBN
the app looks the book up and shows the form with title, authors,
publisher, year, pages and cover filled in.

<img src="images/android/add-book-from-isbn.png" width="270" alt="Form filled in from an ISBN">

- **Type ISBN** (top right) lets you enter the number printed above the
  barcode instead; hyphens are fine, and 10- or 13-digit ISBNs both work.
- **Store barcodes (UPC)**: many mass-market paperbacks have a 12-digit
  store barcode on the back that does not identify the edition. The app
  says so and asks you to scan the **ISBN barcode**, usually inside the
  front cover or on the copyright page, or to type the ISBN.
- **Not found**: some books, especially older or self-published ones, are
  not in the catalogue. Choose **Enter details** to type the rest; the ISBN
  is already filled in.
- **No connection**: choose **Save for later**. The book list then shows
  "1 scanned book waiting for lookup"; tap **Retry** when you are online
  and found books are added at your default location.
- On the computer, the scan window uses your webcam, or **Open Photo...**
  reads the barcode from a picture.

### 3.2 Photograph the cover

Use this for books without a barcode. Take a photo of the front cover
(fill the frame, in good light) or choose an existing photo. The app reads
the words on the cover and shows them, with a suggested search.

<img src="images/android/cover-ocr-query.png" width="270" alt="Words read from a cover">

Check the **Search for** box (fix obvious misreadings, or type the title
yourself) and tap **Search**. The results are ranked by how well each
book's title and authors match what is printed on the cover:

<img src="images/android/cover-search-results.png" width="270" alt="Matching books">

Tap the right book, then pick the **edition**: check the publisher and
year against the copyright page.

<img src="images/android/choose-edition.png" width="270" alt="Choosing the edition">

If your book is not listed, **None of these - enter by hand** (or **Not
listed** on the editions page) starts the form with what is known.

### 3.3 Enter by hand

Choose **Enter by hand** and fill in at least the title. Separate several
authors with semicolons (`Jane Doe; John Roe`).

### 3.4 Copies you already have

If you add a book whose ISBN is already in your library, the app asks
whether to add another copy. Choose **Add copy** for a second copy (each
copy can have its own location) or **Cancel**.

## 4. Locations and loans

Every book has one location: **Home**, **Work**, **Ranch**, **Loaned** or
**Other**.

- Choosing **Loaned** asks **"Who is it loaned to?"**, and **Other** asks
  **"Where is it?"**. Type a name (and a date if you like) or a place, then
  **OK**. **Cancel** keeps the previous location. The answer shows in the
  list as, for example, "Loaned: Alice Smith".
- **Change** next to the answer lets you edit it.

<img src="images/android/loaned-prompt.png" width="270" alt="Who is it loaned to?">

![The same question on the computer](images/desktop/loaned-prompt.png)

### Rooms at home

A book at **Home** can also have a room: **Bedroom**, **Office**,
**Living rm** or **Dining room**. On the phone, choosing Home shows the
rooms as a second row of chips; tap one to choose it, and tap it again to
clear it. On the computer, pick the room from the **Room** menu under the
location. The room is optional and shows in the list as, for example,
"Home: Office". Moving a book away from Home clears its room.

### The next book starts where the last one went

When you save a book, its location (with its room, or the loan name or
place) becomes the default for the next book you add. To shelve a whole
room, set the first book to "Home: Bedroom" and every book you scan after
it starts there too. Editing another detail of an existing book, such as
its title, does not change the default; changing where it is does.

To see everything that is out on loan, filter the list by **Loaned**.
When a book comes back, open it and choose **Home** (or wherever it now
lives).

## 5. Editing and deleting

Open a book to change any detail, then **Save**. To delete it, use the
bin icon at the top of the phone screen, or **Delete book** at the bottom
of the computer's edit window, and confirm. Deleting on one device deletes
on the others at the next sync.

![Editing on the computer](images/desktop/edit-book.png)

## 6. Syncing the phone and the computer

The computer keeps the main copy of the library; each phone keeps its own
copy and exchanges changes with the computer over your home network.
Several phones can be paired with one computer.

### 6.1 Pairing a phone (once)

1. On the computer: main menu, **Preferences**, **Phones**, **Pair a
   Phone...**. Give the phone a name and choose **Pair**. Syncing is
   turned on and a QR code with a line of text appears. It is shown only
   once and lets the phone change your library, so keep it private.

   ![Phones page on the computer](images/desktop/phones.png)

2. On the phone: **Settings** (gear icon), **Pair with computer**, and
   point the camera at the QR code. Or tap **Type code** and type the
   text exactly.
3. The phone checks the code with the computer and does a first sync. The
   phone's books are sent to the computer and the computer's to the phone.

The phone and computer must be on the same network, and the computer must
be on with Home Library running (or the headless server, section 6.5).

### 6.2 When syncing happens

- When you open the app on the phone.
- About 30 seconds after you add or change a book.
- Every 6 hours, on Wi-Fi.
- Whenever you tap **Sync now** in the phone's Settings.

<img src="images/android/settings-sync.png" width="270" alt="Sync status in Settings">

Settings shows the computer it is paired with, when it last synced and
what that sync did (for example "sent 1 change", or "nothing new to send
or receive" when everything was already up to date), and how many changes
are waiting to be sent. Pairing itself does the first sync, so a book
scanned before pairing has usually been sent by the time you see this. On the computer, **Preferences,
Phones** shows each phone and when it last synced; the book list updates
by itself when a phone sends changes.

### 6.3 If the same book is changed on two devices

The change made **later** wins on every device. For example, if you mark
a book Loaned on the phone and later move it to Work on the computer, it
ends up at Work everywhere. Deleting counts as a change, so a later edit
on another device brings a deleted book back.

### 6.4 Unpairing and lost phones

- On the phone, **Unpair** stops syncing; the phone keeps its books.
- On the computer, the bin icon next to a phone on the **Phones** page
  revokes it at once. Do this for a lost phone. Pair it again with a new
  code if needed.
- Turning off **Let paired phones sync** stops the computer listening
  for phones.

### 6.5 Syncing without opening the window

`library-desktop-sync` serves the same library to phones without the
desktop window, for example on a computer without a screen. To pair a
phone with it:

```bash
library-desktop-sync --pair "Alice's phone"
```

It prints the pairing text to type on the phone. Do not run it while the
desktop app has syncing turned on; both use port 8765.

## 7. Backup, spreadsheets and moving books between devices

Both apps can export and import your library (computer: main menu;
phone: **Settings, Backup and transfer**).

- **Export as JSON** (on the computer, **Export as JSON (Full Backup)...**) saves everything. Importing a backup
  restores books without overwriting changes made after the backup, and
  importing the same file twice changes nothing.
- **Export as CSV** opens in LibreOffice Calc or Excel. Edit cells, add
  rows (only the title is required; an empty location uses your default),
  save as CSV, and **Import** it again: changed books are updated, new rows
  are added, unchanged books are left alone. Keep the **id** column to
  update existing books; delete it or leave it empty for new books.

<img src="images/android/import-result.png" width="270" alt="Import result">

After an import, a summary says how many books were added, updated and
unchanged, and lists any rows that could not be imported with the reason
(for example "Row 5: Not a valid ISBN"). Fix those rows and import again;
the rest are already in.

## 8. Settings

![Preferences on the computer](images/desktop/preferences.png)

- **Default location**: where new books start, with a room for Home.
  If you choose Loaned or Other you are asked for the detail too (for
  example "Other: Storage unit 14"). You can still change each book's
  location when adding it, and saving a book makes its location the new
  default (section 4).
- **Google Books API key** (optional): Open Library is always used. With
  a Google Books key, the apps also ask Google Books when Open Library
  does not know a book or is missing details. Without a key Google Books
  is not used at all.
- **Sync with computer** (phone) and **Phones** (computer): section 6.
- **Backup and transfer** (phone): section 7.

Settings are separate on each device; they are not synced.

## 9. Troubleshooting

| Problem | What to do |
|---|---|
| The barcode will not scan | Hold the phone 10-20 cm away, in good light, barcode filling about half the screen. Glossy covers: tilt slightly to avoid glare. Or tap **Type ISBN**. |
| "That's a store barcode (UPC)" | Scan the ISBN barcode inside the cover or on the copyright page, or type the ISBN. |
| Cover search finds the wrong books | Edit the **Search for** text to the title (and author) and search again, or enter the book by hand. |
| "Couldn't reach the book services" | Check the internet connection; on the phone, **Save for later**. |
| The phone cannot pair or sync ("Couldn't reach the computer") | Phone and computer on the same Wi-Fi; Home Library running on the computer with **Let paired phones sync** on (Preferences, Phones). If the computer's firewall is on, allow the port: `sudo ufw allow 8765/tcp`. Guest Wi-Fi networks often block devices from seeing each other. |
| "The computer no longer recognises this phone" | The phone was revoked or the code was wrong: pair again. |
| "The computer's library changed" | The library on the computer was replaced or reset. Choose **Sync from start**: both libraries are merged and nothing is lost. |
| "This phone's clock differs from the computer's" | Turn on automatic date and time on both; the later change wins, so wrong clocks can pick the wrong winner. |
| No QR code on the computer, only text | Install `python3-qrcode`, or type the text on the phone. |
| The computer's scan window says no camera was found | Connect a webcam, or use **Open Photo...**. With several cameras, start the app with `LIBRARY_CAMERA=/dev/video2 library-desktop` (adjust the number). |

## 10. Privacy

- Barcodes and covers are read **on your device**; photos are not uploaded.
- Looking a book up sends its ISBN, or a few words read from the cover, to
  Open Library (and to Google Books if you set a key). Nothing else about
  you or your library is sent.
- Sync stays on your home network between your own devices. In this
  version sync traffic is not encrypted, so someone on the same Wi-Fi
  could read it (but not change your library without a pairing code).
- There are no accounts, ads or analytics.

## Appendix: acceptance checklist

A manual check for a new release, using about 20 real books including a
mass-market paperback, a book without a barcode, and a book with several
editions.

- [ ] Install the APK on a phone and the `.deb` on Ubuntu 24.04.
- [ ] Scan 10 books by barcode; each is found with the right edition.
- [ ] Scan a paperback's store barcode; the app asks for the ISBN; scan the inside ISBN.
- [ ] Add 3 books by photographing the cover, including one without a barcode; pick the right edition.
- [ ] Add one book by hand.
- [ ] Set a book to Loaned (with a name) and one to Other (with a place); Cancel the prompt once and check the location did not change.
- [ ] Change the default location to Ranch; a new book starts at Ranch.
- [ ] Save a book at Home: Bedroom; the next new book starts at Home: Bedroom.
- [ ] Set a room on the phone and sync; the computer shows the same room, and the other way round.
- [ ] Update an older install (0.1.x) of each app; every book is still there.
- [ ] With the phone offline, scan a book and Save for later; go online and Retry.
- [ ] Pair the phone with the computer; all books appear on both.
- [ ] Edit a book on each side and sync; both see both edits.
- [ ] Edit the same book on both while the phone is offline; after syncing, the later edit wins on both.
- [ ] Delete a book on the computer; it disappears from the phone after syncing.
- [ ] Export CSV, change a location in a spreadsheet, import; the change appears and syncs.
- [ ] Export a JSON backup on the phone and import it on the computer; nothing is duplicated.
- [ ] Revoke the phone on the computer; the phone reports it must pair again.
