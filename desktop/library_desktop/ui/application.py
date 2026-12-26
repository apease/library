"""The Adw.Application."""

from gi.repository import Adw, Gio, Gtk

from .. import __version__
from .context import AppContext
from .preferences import PreferencesDialog
from .sync_controller import SyncController
from .window import MainWindow

APP_ID = "org.home.library"


class LibraryApplication(Adw.Application):
    def __init__(self, ctx: AppContext | None = None):
        super().__init__(application_id=APP_ID, flags=Gio.ApplicationFlags.DEFAULT_FLAGS)
        self._ctx = ctx
        self.window: MainWindow | None = None
        self.sync: SyncController | None = None
        for name, handler in (
            ("preferences", self._preferences),
            ("about", self._about),
            ("quit", lambda *_: self.quit()),
        ):
            action = Gio.SimpleAction(name=name)
            action.connect("activate", handler)
            self.add_action(action)
        self.set_accels_for_action("app.quit", ["<Control>q"])
        self.set_accels_for_action("app.preferences", ["<Control>comma"])

    def do_startup(self) -> None:
        Adw.Application.do_startup(self)
        Gtk.Window.set_default_icon_name(APP_ID)

    def do_activate(self) -> None:
        if self.window is None:
            if self._ctx is None:
                self._ctx = AppContext.open_default()
            self.window = MainWindow(self, self._ctx)
            if self._ctx.db_path is not None:
                self.sync = SyncController(self._ctx, self.window.refresh)
                self.sync.apply_settings()
                if self.sync.error:
                    self.window.toasts.add_toast(Adw.Toast(title=self.sync.error))
        self.window.present()

    def do_shutdown(self) -> None:
        if self.sync:
            self.sync.shutdown()
        Adw.Application.do_shutdown(self)

    def _preferences(self, *_: object) -> None:
        dialog = PreferencesDialog(self._ctx, self.sync)
        dialog.connect("closed", lambda *_: self.window and self.window.refresh())
        dialog.present(self.window)

    def _about(self, *_: object) -> None:
        Adw.AboutDialog(
            application_name="Home Library",
            application_icon=APP_ID,
            version=__version__,
            comments="Catalogue your books and where they are. Book data from Open Library (openlibrary.org).",
            license_type=Gtk.License.MIT_X11,
            copyright="Copyright 2026 The Home Library authors",
        ).present(self.window)
