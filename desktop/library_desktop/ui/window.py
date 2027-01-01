"""Main window: searchable, filterable book list."""

from gi.repository import Adw, Gio, Gtk

from ..data.book import Book, BookDraft
from ..data.location import Location
from ..flows.form import LABELS, location_text
from ..flows.pending import retry_pending
from .background import run_in_thread
from .context import AppContext
from .cover_dialog import CoverDialog
from .covers import CoverCache
from .edit_dialog import EditDialog
from .exchange_actions import export_library, import_library
from .scan_dialog import ScanDialog

_FILTERS = [None, *Location]


class MainWindow(Adw.ApplicationWindow):
    def __init__(self, app: Adw.Application, ctx: AppContext):
        super().__init__(application=app, title="Home Library", default_width=760, default_height=760)
        self.ctx = ctx
        self.covers = CoverCache(ctx.cache_dir)

        add_menu = Gio.Menu()
        add_menu.append("Scan Barcode", "win.add-barcode")
        add_menu.append("Photograph Cover", "win.add-cover")
        add_menu.append("Enter by Hand", "win.add-manual")
        main_menu = Gio.Menu()
        main_menu.append("Retry Pending Lookups", "win.retry-pending")
        main_menu.append("Import...", "win.import")
        main_menu.append("Export as CSV...", "win.export-csv")
        main_menu.append("Export as JSON (Full Backup)...", "win.export-json")
        main_menu.append("Preferences", "app.preferences")
        main_menu.append("About Home Library", "app.about")

        header = Adw.HeaderBar()
        add_button = Gtk.MenuButton(label="Add Book", menu_model=add_menu, tooltip_text="Add a book")
        add_button.add_css_class("suggested-action")
        header.pack_start(add_button)
        header.pack_end(Gtk.MenuButton(icon_name="open-menu-symbolic", menu_model=main_menu, tooltip_text="Main menu"))

        self.search = Gtk.SearchEntry(placeholder_text="Title, author, publisher or ISBN", hexpand=True)
        self.search.connect("search-changed", lambda *_: self.refresh())
        self.filter = Gtk.DropDown(model=Gtk.StringList.new(["All locations", *(LABELS[loc] for loc in Location)]))
        self.filter.connect("notify::selected", lambda *_: self.refresh())
        bar = Gtk.Box(spacing=8, margin_start=12, margin_end=12, margin_top=6, margin_bottom=6)
        bar.append(self.search)
        bar.append(self.filter)

        self.pending_banner = Adw.Banner(button_label="Retry")
        self.pending_banner.connect("button-clicked", lambda *_: self.retry_pending())

        self.list = Gtk.ListBox(
            selection_mode=Gtk.SelectionMode.NONE,
            css_classes=["boxed-list"],
            margin_start=12,
            margin_end=12,
            margin_bottom=12,
        )
        self.list.connect("row-activated", lambda _l, row: self.open_book(row.book))
        self.empty = Adw.StatusPage(icon_name="accessories-dictionary-symbolic", vexpand=True)
        self.stack = Gtk.Stack()
        self.stack.add_named(Gtk.ScrolledWindow(child=self.list, vexpand=True), "list")
        self.stack.add_named(self.empty, "empty")

        body = Gtk.Box(orientation=Gtk.Orientation.VERTICAL)
        body.append(bar)
        body.append(self.pending_banner)
        body.append(self.stack)
        self.toasts = Adw.ToastOverlay(child=body)
        view = Adw.ToolbarView(content=self.toasts)
        view.add_top_bar(header)
        self.set_content(view)

        for name, handler in (
            ("add-barcode", lambda *_: self.add_by_barcode()),
            ("add-cover", lambda *_: self.add_by_cover()),
            ("add-manual", lambda *_: self.open_draft(None)),
            ("retry-pending", lambda *_: self.retry_pending()),
            ("find", lambda *_: self.search.grab_focus()),
            ("import", lambda *_: import_library(self, self.ctx, lambda _r: self.refresh())),
            ("export-csv", lambda *_: export_library(self, self.ctx, "csv", self.toast)),
            ("export-json", lambda *_: export_library(self, self.ctx, "json", self.toast)),
        ):
            action = Gio.SimpleAction(name=name)
            action.connect("activate", handler)
            self.add_action(action)
        app.set_accels_for_action("win.add-manual", ["<Control>n"])
        app.set_accels_for_action("win.add-barcode", ["<Control>b"])
        app.set_accels_for_action("win.find", ["<Control>f"])
        self.refresh()

    def toast(self, text: str) -> None:
        self.toasts.add_toast(Adw.Toast(title=text))

    def refresh(self) -> None:
        location = _FILTERS[self.filter.get_selected()]
        books = self.ctx.books.search(self.search.get_text(), location)
        while row := self.list.get_first_child():
            self.list.remove(row)
        for book in books:
            self.list.append(self._row(book))
        if books:
            self.stack.set_visible_child_name("list")
        else:
            filtered = bool(self.search.get_text().strip()) or location is not None
            self.empty.set_title("No books match" if filtered else "No books yet")
            self.empty.set_description(None if filtered else "Use Add Book to scan your first one.")
            self.stack.set_visible_child_name("empty")
        pending = len(self.ctx.pending.isbns())
        self.pending_banner.set_title(f"{pending} scanned book{'' if pending == 1 else 's'} waiting for lookup")
        self.pending_banner.set_revealed(pending > 0)

    def _row(self, book: Book) -> Adw.ActionRow:
        row = Adw.ActionRow(title=book.title, subtitle=book.authors_display, activatable=True, use_markup=False)
        row.book = book
        row.add_prefix(self.covers.thumbnail(book.cover_url))
        where = Gtk.Label(
            label=location_text(book.location, book.location_detail, book.sub_location), css_classes=["accent"]
        )
        row.add_suffix(where)
        return row

    def open_book(self, book: Book) -> None:
        EditDialog(self.ctx, self.covers, self.refresh, book=book).present(self)

    def open_draft(self, draft: BookDraft | None) -> None:
        EditDialog(self.ctx, self.covers, self.refresh, draft=draft).present(self)

    def add_by_barcode(self) -> None:
        ScanDialog(self.ctx, self.open_draft).present(self)

    def add_by_cover(self) -> None:
        CoverDialog(self.ctx, self.covers, self.open_draft).present(self)

    def retry_pending(self) -> None:
        self.pending_banner.set_button_label(None)

        def done(report, error) -> None:
            self.pending_banner.set_button_label("Retry")
            self.refresh()
            message = str(error) if error else report.message()
            if message:
                self.toasts.add_toast(Adw.Toast(title=message))

        run_in_thread(
            lambda: retry_pending(self.ctx.pending, self.ctx.books, self.ctx.settings, self.ctx.lookup()), done
        )
