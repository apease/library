"""Renders the desktop app's main screens to PNG files for the user manual.

Runs on a private Broadway display with the camera off and a throwaway
database, so it never touches the real library, screen or webcam:

    python3 tools/screenshots.py OUTPUT_DIR

Cover thumbnails are fetched from Open Library, so a network connection
makes the pictures nicer but is not required.
"""

import os
import shutil
import subprocess
import sys
import tempfile
import time
from pathlib import Path

DISPLAY = ":23"


def main(out: Path) -> int:
    broadwayd = shutil.which("gtk4-broadwayd")
    if broadwayd is None:
        print("gtk4-broadwayd (libgtk-4-bin) is required", file=sys.stderr)
        return 1
    server = subprocess.Popen(
        [broadwayd, "--port", "8099", "--address", "127.0.0.1", DISPLAY],
        stdout=subprocess.DEVNULL,
        stderr=subprocess.DEVNULL,
    )
    time.sleep(0.5)
    os.environ.update(GDK_BACKEND="broadway", BROADWAY_DISPLAY=DISPLAY, LIBRARY_CAMERA="off", GTK_A11Y="none")
    try:
        return _render(out)
    finally:
        server.terminate()


def _render(out: Path) -> int:
    import gi

    gi.require_version("Gtk", "4.0")
    gi.require_version("Adw", "1")
    from gi.repository import Adw, Gio, GLib, Gtk

    sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
    from library_desktop.data import BookDraft, BookRepository, BookSource, Location, SettingsStore
    from library_desktop.data.pending import PendingLookups
    from library_desktop.ui.context import AppContext
    from library_desktop.ui.edit_dialog import EditDialog
    from library_desktop.ui.preferences import PreferencesDialog
    from library_desktop.ui.scan_dialog import ScanDialog
    from library_desktop.ui.sync_controller import SyncController
    from library_desktop.ui.window import MainWindow

    Adw.init()
    Adw.StyleManager.get_default().set_color_scheme(Adw.ColorScheme.FORCE_LIGHT)
    gtk_settings = Gtk.Settings.get_default()
    gtk_settings.set_property("gtk-enable-animations", False)
    # Broadway reports no DPI until a browser connects, which collapses libadwaita's clamps.
    gtk_settings.set_property("gtk-xft-dpi", 96 * 1024)
    out.mkdir(parents=True, exist_ok=True)
    tmp = Path(tempfile.mkdtemp())
    settings = SettingsStore(tmp / "settings.json")
    ctx = AppContext(
        BookRepository(tmp / "db", "screenshots"),
        settings,
        PendingLookups(tmp / "pending.json"),
        tmp / "cache",
        tmp / "db",
    )
    cover = "https://covers.openlibrary.org/b/id/{}-M.jpg"
    samples = (
        BookDraft(
            title="Introduction to Algorithms",
            authors=("Thomas H. Cormen", "Charles E. Leiserson", "Ronald L. Rivest", "Clifford Stein"),
            publisher="The MIT Press",
            published_year=2009,
            isbn13="9780262033848",
            isbn10="0262033844",
            page_count=1292,
            cover_url=cover.format(11106524),
            location=Location.LOANED,
            location_detail="Alice Smith",
            source=BookSource.OPEN_LIBRARY,
        ),
        BookDraft(
            title="Crime and Punishment",
            authors=("Fyodor Dostoevsky",),
            publisher="Bantam Books",
            published_year=1962,
            location=Location.HOME,
            source=BookSource.OPEN_LIBRARY,
        ),
        BookDraft(title="Ranch Management Handbook", authors=("Jane Doe",), location=Location.RANCH),
        BookDraft(
            title="Emma",
            authors=("Jane Austen",),
            publisher="Penguin",
            location=Location.OTHER,
            location_detail="Storage unit 14",
        ),
    )
    for draft in samples:
        ctx.books.add(draft)
    ctx.pending.add("9780140449136")

    app = Adw.Application(flags=Gio.ApplicationFlags.NON_UNIQUE)
    app.register(None)
    win = MainWindow(app, ctx)
    win.set_default_size(760, 640)
    win.present()

    def pump(seconds: float) -> None:
        context, end = GLib.MainContext.default(), time.monotonic() + seconds
        while time.monotonic() < end:
            while context.pending():
                context.iteration(False)
            time.sleep(0.01)

    def snapshot(name: str) -> None:
        pump(2.5)
        width, height = win.get_width(), win.get_height()
        paintable = Gtk.WidgetPaintable.new(win)
        snap = Gtk.Snapshot()
        paintable.snapshot(snap, width, height)
        texture = win.get_renderer().render_texture(snap.to_node(), None)
        texture.save_to_png(str(out / f"{name}.png"))
        print(out / f"{name}.png")

    snapshot("book-list")
    book = next(b for b in ctx.books.search() if b.title.startswith("Introduction"))
    edit = EditDialog(ctx, win.covers, win.refresh, book=book)
    edit.present(win)
    snapshot("edit-book")
    edit.location.ask(Location.LOANED)
    snapshot("loaned-prompt")
    edit.location.last_prompt.force_close()
    edit.force_close()
    scan = ScanDialog(ctx, lambda d: None)
    scan.present(win)
    snapshot("scan-barcode")
    scan.force_close()
    prefs = PreferencesDialog(ctx)
    prefs.present(win)
    snapshot("preferences")
    prefs.force_close()
    # Syncing stays off, so no server is started; one paired phone shows how the list looks.
    sync = SyncController(ctx, win.refresh)
    sync._pairing.pair("Alice's phone")
    phones = PreferencesDialog(ctx, sync)
    phones.set_visible_page(phones.phones)
    phones.present(win)
    snapshot("phones")
    phones.force_close()
    sync.shutdown()
    ctx.books.close()
    shutil.rmtree(tmp, ignore_errors=True)
    return 0


if __name__ == "__main__":
    sys.exit(main(Path(sys.argv[1] if len(sys.argv) > 1 else "screenshots")))
