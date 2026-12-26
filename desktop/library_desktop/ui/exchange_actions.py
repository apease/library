"""Import and export through file dialogs."""

import time
from pathlib import Path
from typing import Callable

from gi.repository import Adw, Gio, GLib, Gtk

from ..data.exchange import FileError, ImportReport, export_csv, export_json, import_csv, import_json
from ..flows.form import REASON_MESSAGES
from .context import AppContext

FILE_ERRORS = {
    "malformed_csv": "The CSV file is damaged: a quoted cell is never closed.",
    "missing_title_column": "The CSV file needs a column named title.",
    "not_a_library_export": "That file isn't a Home Library JSON export.",
    "unsupported_version": "That export comes from a newer version of Home Library.",
}
ROW_REASONS = {
    **{reason.value: message for reason, message in REASON_MESSAGES.items()},
    "invalid_number": "Year and pages must be whole numbers",
    "invalid_location": "Location must be home, work, ranch, loaned or other",
    "duplicate_id": "Same id as an earlier row",
}


def _filters(*patterns: tuple[str, str]) -> Gio.ListStore:
    store = Gio.ListStore.new(Gtk.FileFilter)
    for name, pattern in patterns:
        f = Gtk.FileFilter(name=name)
        f.add_pattern(pattern)
        store.append(f)
    return store


def export_library(parent: Gtk.Widget, ctx: AppContext, kind: str, toast: Callable[[str], None]) -> None:
    """Asks where to save and writes the library as ``kind`` (``csv`` or ``json``)."""
    suggested = f"library-{time.strftime('%Y-%m-%d')}.{kind}"
    dialog = Gtk.FileDialog(
        title=f"Export as {kind.upper()}", initial_name=suggested, filters=_filters((kind.upper(), f"*.{kind}"))
    )

    def chosen(d: Gtk.FileDialog, result: Gio.AsyncResult) -> None:
        try:
            path = Path(d.save_finish(result).get_path())
        except GLib.Error:
            return
        books = ctx.books.search()
        text = export_csv(books) if kind == "csv" else export_json(books, time.time_ns() // 1_000_000)
        try:
            path.write_text(text, encoding="utf-8", newline="")
        except OSError as err:
            toast(f"Couldn't save: {err.strerror}")
            return
        toast(f"Exported {len(books)} book{'' if len(books) == 1 else 's'} to {path.name}")

    dialog.save(parent.get_root(), None, chosen)


def import_library(parent: Gtk.Widget, ctx: AppContext, done: Callable[[ImportReport], None]) -> None:
    """Asks for a CSV or JSON file, imports it and shows what happened."""
    dialog = Gtk.FileDialog(
        title="Import books", filters=_filters(("CSV or JSON", "*.csv"), ("JSON", "*.json"), ("All files", "*"))
    )
    dialog.get_filters().get_item(0).add_pattern("*.json")

    def chosen(d: Gtk.FileDialog, result: Gio.AsyncResult) -> None:
        try:
            path = Path(d.open_finish(result).get_path())
        except GLib.Error:
            return
        show_import_result(parent, run_import(ctx, path), done)

    dialog.open(parent.get_root(), None, chosen)


def run_import(ctx: AppContext, path: Path) -> ImportReport | str:
    """Imports ``path`` by its extension; returns the report or a message for a rejected file."""
    try:
        text = path.read_text(encoding="utf-8")
    except (OSError, UnicodeDecodeError) as err:
        return f"Couldn't read {path.name}: {err}"
    settings = ctx.settings.load()
    try:
        if path.suffix.lower() == ".json":
            return import_json(ctx.books, text)
        return import_csv(ctx.books, text, settings.default_location, settings.default_location_detail)
    except FileError as err:
        return FILE_ERRORS[err.code]


def show_import_result(parent: Gtk.Widget, result: ImportReport | str, done: Callable[[ImportReport], None]) -> None:
    if isinstance(result, str):
        body = result
    else:
        done(result)
        lines = [result.summary() + "."]
        for e in result.errors[:12]:
            where = f"Row {e['row']}" if "row" in e else f"Record {e['index'] + 1}"
            lines.append(f"{where}: {ROW_REASONS.get(e['reason'], e['reason'])}")
        if len(result.errors) > 12:
            lines.append(f"...and {len(result.errors) - 12} more.")
        body = "\n".join(lines)
    dialog = Adw.AlertDialog(heading="Import", body=body)
    dialog.add_response("ok", "OK")
    dialog.present(parent)
