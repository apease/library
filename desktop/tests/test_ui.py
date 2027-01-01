"""GTK UI tests on a private Broadway display; the real camera is never opened."""

import atexit
import os
import shutil
import subprocess
import time

import pytest

BROADWAYD = shutil.which("gtk4-broadwayd")
pytestmark = pytest.mark.skipif(BROADWAYD is None, reason="gtk4-broadwayd (libgtk-4-bin) is needed for UI tests")

if BROADWAYD:
    _display = ":17"
    _server = subprocess.Popen(
        [BROADWAYD, "--port", "8097", "--address", "127.0.0.1", _display],
        stdout=subprocess.DEVNULL,
        stderr=subprocess.DEVNULL,
    )
    atexit.register(_server.terminate)
    time.sleep(0.5)
    os.environ.update(GDK_BACKEND="broadway", BROADWAY_DISPLAY=_display, LIBRARY_CAMERA="off", GTK_A11Y="none")

    import gi

    gi.require_version("Gtk", "4.0")
    gi.require_version("Adw", "1")
    from gi.repository import Adw, Gio, GLib  # noqa: E402

    Adw.init()
    # Broadway reports no DPI until a browser connects, which collapses libadwaita's clamps.
    from gi.repository import Gtk  # noqa: E402

    Gtk.Settings.get_default().set_property("gtk-xft-dpi", 96 * 1024)
    Gtk.Settings.get_default().set_property("gtk-enable-animations", False)

from fakes import OL_ISBN, FakeNet, fixture  # noqa: E402

from library_desktop.data import BookDraft, BookRepository, Location, SettingsStore  # noqa: E402
from library_desktop.data.pending import PendingLookups  # noqa: E402
from library_desktop.lookup import classify  # noqa: E402


def pump(until=lambda: False, timeout=5.0):
    """Runs the main loop until ``until()`` is true or ``timeout`` passes."""
    context = GLib.MainContext.default()
    end = time.monotonic() + timeout
    while time.monotonic() < end:
        while context.pending():
            context.iteration(False)
        if until():
            return True
        time.sleep(0.01)
    return until()


@pytest.fixture
def ctx(tmp_path):
    from library_desktop.ui.context import AppContext

    net = FakeNet()
    settings = SettingsStore(tmp_path / "settings.json")
    c = AppContext(
        BookRepository(tmp_path / "db", "desk-1"),
        settings,
        PendingLookups(tmp_path / "pending.json"),
        tmp_path / "cache",
    )
    c.lookup = lambda: net.service()
    c.net = net
    yield c
    c.books.close()


@pytest.fixture(scope="module")
def app():
    application = Adw.Application(flags=Gio.ApplicationFlags.NON_UNIQUE)
    application.register(None)
    return application


@pytest.fixture
def window(app, ctx):
    from library_desktop.ui.window import MainWindow

    win = MainWindow(app, ctx)
    win.present()
    pump(timeout=0.2)
    yield win
    win.destroy()
    pump(timeout=0.1)


def rows(win):
    out, row = [], win.list.get_first_child()
    while row:
        out.append(row.book.title)
        row = row.get_next_sibling()
    return out


def test_list_search_and_filter(window, ctx):
    assert window.stack.get_visible_child_name() == "empty"
    ctx.books.add(BookDraft(title="Emma", authors=("Jane Austen",), location=Location.HOME))
    ctx.books.add(BookDraft(title="Dune", location=Location.LOANED, location_detail="Bob"))
    window.refresh()
    assert rows(window) == ["Dune", "Emma"]
    window.search.set_text("austen")
    pump(lambda: rows(window) == ["Emma"])
    window.search.set_text("")
    window.filter.set_selected(1 + list(Location).index(Location.LOANED))
    pump(lambda: rows(window) == ["Dune"])


def test_new_book_with_loaned_prompt(window, ctx):
    from library_desktop.ui.edit_dialog import EditDialog

    dialog = EditDialog(ctx, window.covers, window.refresh)
    dialog.present(window)
    dialog.rows["title"].set_text("Dune")
    loc = dialog.location
    loc.combo.set_selected(list(Location).index(Location.LOANED))
    assert loc.last_prompt is not None and loc.location is Location.HOME
    loc.last_prompt_entry.set_text("  Alice ")
    loc.last_prompt.emit("response", "ok")
    assert (loc.location, loc.detail) == (Location.LOANED, "Alice")
    assert dialog.save()
    pump(timeout=0.2)
    book = ctx.books.search()[0]
    assert (book.title, book.location, book.location_detail) == ("Dune", Location.LOANED, "Alice")
    assert rows(window) == ["Dune"]


def test_cancelled_prompt_keeps_location(window, ctx):
    from library_desktop.ui.edit_dialog import EditDialog

    ctx.settings.set_default_location(Location.WORK, None)
    dialog = EditDialog(ctx, window.covers, window.refresh)
    dialog.present(window)
    loc = dialog.location
    assert loc.location is Location.WORK
    loc.combo.set_selected(list(Location).index(Location.OTHER))
    loc.last_prompt.emit("response", "cancel")
    assert loc.location is Location.WORK and loc.combo.get_selected() == list(Location).index(Location.WORK)
    assert not loc.detail_row.get_visible()


def test_save_refuses_invalid_form_and_warns_on_duplicates(window, ctx):
    from library_desktop.ui.edit_dialog import EditDialog

    dialog = EditDialog(ctx, window.covers, window.refresh)
    dialog.present(window)
    assert not dialog.save()
    assert dialog.rows["title"].has_css_class("error")
    ctx.books.add(BookDraft(title="Emma", isbn13="9780141439587", location=Location.HOME))
    dialog.rows["title"].set_text("Emma")
    dialog.rows["isbn"].set_text("9780141439587")
    assert not dialog.save()
    assert len(ctx.books.search()) == 1
    assert dialog.save(confirm_duplicate=True)
    assert len(ctx.books.search()) == 2


def test_edit_and_delete_existing(window, ctx):
    from library_desktop.ui.edit_dialog import EditDialog

    book = ctx.books.add(BookDraft(title="Dune", location=Location.HOME))
    dialog = EditDialog(ctx, window.covers, window.refresh, book=book)
    dialog.present(window)
    dialog.rows["publisher"].set_text("Chilton")
    assert dialog.save()
    assert ctx.books.get(book.id).publisher == "Chilton"
    again = EditDialog(ctx, window.covers, window.refresh, book=ctx.books.get(book.id))
    again.present(window)
    again.delete()
    assert ctx.books.get(book.id) is None and rows(window) == []


def test_scan_dialog_looks_up_and_hands_over_draft(window, ctx):
    from library_desktop.ui.scan_dialog import ScanDialog

    ctx.net.routes[OL_ISBN] = fixture("openlibrary/books-9780262033848.json")
    found = []
    dialog = ScanDialog(ctx, found.append)
    dialog.present(window)
    pump(timeout=0.2)
    assert dialog.camera.get_visible_child_name() == "message"
    dialog.on_barcode(classify("EAN_13", "9780262033848"))
    assert pump(lambda: bool(found))
    assert found[0].title == "Introduction to Algorithms"


@pytest.mark.parametrize("kind", ["scan", "cover"])
def test_closing_camera_dialogs_stops_camera(window, ctx, monkeypatch, kind):
    import library_desktop.ui.camera_view as camera_view
    from library_desktop.ui.cover_dialog import CoverDialog
    from library_desktop.ui.scan_dialog import ScanDialog

    events = []

    class FakeWebcam:
        def __init__(self, on_frame, on_error, fps=10, device=None):
            events.append("created")

        @staticmethod
        def available():
            return True

        def start(self):
            events.append("start")

        def stop(self):
            events.append("stop")

    monkeypatch.setattr(camera_view, "Webcam", FakeWebcam)
    monkeypatch.delenv("LIBRARY_CAMERA")
    dialog = ScanDialog(ctx, lambda d: None) if kind == "scan" else CoverDialog(ctx, window.covers, lambda d: None)
    dialog.present(window)
    assert pump(lambda: "start" in events)
    dialog.close()
    assert pump(lambda: "stop" in events), events
    assert events.count("start") == 1


def test_preferences_default_location(ctx):
    from library_desktop.ui.preferences import PreferencesDialog

    prefs = PreferencesDialog(ctx)
    prefs.location.combo.set_selected(list(Location).index(Location.OTHER))
    prefs.location.last_prompt_entry.set_text("Storage unit 14")
    prefs.location.last_prompt.emit("response", "ok")
    assert ctx.settings.load().default_location is Location.OTHER
    assert ctx.settings.load().default_location_detail == "Storage unit 14"
    prefs.key_row.set_text("abc")
    prefs.key_row.emit("apply")
    assert ctx.settings.load().google_books_api_key == "abc"


def _free_port():
    import socket

    with socket.socket() as s:
        s.bind(("127.0.0.1", 0))
        return s.getsockname()[1]


def test_phones_page_pairs_syncs_and_refreshes_the_list(window, ctx, tmp_path):
    import json
    import urllib.parse
    import urllib.request

    from library_desktop.ui.preferences import PreferencesDialog
    from library_desktop.ui.sync_controller import SyncController

    ctx.db_path = tmp_path / "db"
    port = _free_port()
    ctx.settings.set_sync(False, port)
    sync = SyncController(ctx, window.refresh)
    try:
        prefs = PreferencesDialog(ctx, sync)
        page = prefs.phones
        assert not sync.running and page.switch.get_subtitle() == "Off"
        page.show_pairing("Test phone")
        assert sync.running and ctx.settings.load().sync_enabled
        uri = urllib.parse.urlsplit(page.last_pairing_text)
        assert uri.scheme == "libsync" and uri.port == port
        token = urllib.parse.parse_qs(uri.query)["token"][0]
        book = {
            "id": "00000000-0000-4000-8000-000000000009", "title": "From the phone", "authors": [], "publisher": "",
            "location": "work", "created_at": 1, "updated_at": 2, "updated_by": "phone", "deleted": False,
        }  # fmt: skip
        body = {
            "protocol": 1,
            "device_id": "phone",
            "server_id": ctx.books.server_id,
            "since_seq": 0,
            "changes": [book],
        }
        req = urllib.request.Request(
            f"http://127.0.0.1:{port}/api/v1/sync",
            data=json.dumps(body).encode(),
            headers={"Authorization": f"Bearer {token}", "Content-Type": "application/json"},
        )
        with urllib.request.urlopen(req, timeout=5) as r:
            assert r.status == 200
        assert pump(lambda: rows(window) == ["From the phone"])
        page.refresh()
        assert [d.label for d in sync.devices()] == ["Test phone"]
        sync.revoke(sync.devices()[0])
        assert sync.devices() == []
        page.switch.set_active(False)
        assert not sync.running and not ctx.settings.load().sync_enabled
    finally:
        sync.shutdown()


def test_import_result_dialog_and_file_handling(window, ctx, tmp_path):
    from library_desktop.ui.exchange_actions import run_import, show_import_result

    csv_file = tmp_path / "books.csv"
    csv_file.write_text("title,location\nDune,work\nBad,garage\n", encoding="utf-8")
    report = run_import(ctx, csv_file)
    assert (report.added, len(report.errors)) == (1, 1)
    refreshed = []
    show_import_result(window, report, lambda r: (refreshed.append(r), window.refresh()))
    assert refreshed and rows(window) == ["Dune"]
    (tmp_path / "x.json").write_text("[]", encoding="utf-8")
    assert run_import(ctx, tmp_path / "x.json") == "That file isn't a Home Library JSON export."
    (tmp_path / "bad.csv").write_bytes(b"\xff\xfe\x00")
    assert run_import(ctx, tmp_path / "bad.csv").startswith("Couldn't read bad.csv")


def test_room_picker_only_for_home_and_clears_when_leaving_home(window, ctx):
    from library_desktop.ui.edit_dialog import EditDialog

    ctx.settings.set_default_location(Location.HOME, None)
    dialog = EditDialog(ctx, window.covers, window.refresh)
    dialog.present(window)
    loc = dialog.location
    assert loc.room.get_visible()
    assert [loc.room.get_model().get_string(i) for i in range(loc.room.get_model().get_n_items())] == [
        "Not set", "Bedroom", "Office", "Living rm", "Dining room",
    ]  # fmt: skip
    loc.select_room("living_room")
    assert dialog.form.sub_location == "living_room"
    loc.combo.set_selected(list(Location).index(Location.WORK))
    assert not loc.room.get_visible() and dialog.form.sub_location is None


def test_saved_location_becomes_the_next_default(window, ctx):
    from library_desktop.ui.edit_dialog import EditDialog

    first = EditDialog(ctx, window.covers, window.refresh)
    first.present(window)
    first.rows["title"].set_text("Dune")
    first.location.select_room("bedroom")
    assert first.save()
    assert rows(window) == ["Dune"]
    s = ctx.settings.load()
    assert (s.default_location, s.default_sub_location) == (Location.HOME, "bedroom")
    second = EditDialog(ctx, window.covers, window.refresh)
    second.present(window)
    assert (second.location.location, second.location.sub_location) == (Location.HOME, "bedroom")
    assert second.location.room.get_selected() == 1
    book = ctx.books.search()[0]
    assert book.sub_location == "bedroom"
    from library_desktop.flows.form import location_text

    assert location_text(book.location, book.location_detail, book.sub_location) == "Home: Bedroom"


def test_editing_other_fields_keeps_the_default(window, ctx):
    from library_desktop.ui.edit_dialog import EditDialog

    book = ctx.books.add(BookDraft(title="Emma", location=Location.RANCH))
    ctx.settings.set_default_location(Location.HOME, None, "office")
    dialog = EditDialog(ctx, window.covers, window.refresh, book=book)
    dialog.present(window)
    dialog.rows["publisher"].set_text("Penguin")
    assert dialog.save()
    assert ctx.settings.load().default_sub_location == "office"
    moved = EditDialog(ctx, window.covers, window.refresh, book=ctx.books.get(book.id))
    moved.present(window)
    moved.location.combo.set_selected(list(Location).index(Location.WORK))
    assert moved.save()
    assert (ctx.settings.load().default_location, ctx.settings.load().default_sub_location) == (Location.WORK, None)
