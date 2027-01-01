"""Preferences: default location and Google Books key."""

from gi.repository import Adw

from .context import AppContext
from .location import LocationRows
from .phones_page import PhonesPage
from .sync_controller import SyncController


class PreferencesDialog(Adw.PreferencesDialog):
    def __init__(self, ctx: AppContext, sync: SyncController | None = None):
        super().__init__(title="Preferences")
        settings = ctx.settings.load()
        page = Adw.PreferencesPage(title="General", icon_name="preferences-system-symbolic")
        where = Adw.PreferencesGroup(
            title="Default location",
            description="New books start here. Saving a book also makes its location the default for the "
            "next one, so you can shelve a room at a time.",
        )
        self.location = LocationRows(
            settings.default_location,
            settings.default_location_detail or "",
            lambda loc, detail, room: ctx.settings.set_default_location(loc, detail or None, room),
            settings.default_sub_location,
        )
        for row in self.location.rows():
            where.add(row)
        page.add(where)

        books = Adw.PreferencesGroup(
            title="Google Books",
            description="Optional. Open Library is always used; with a Google Books API key the app also asks "
            "Google Books when Open Library is missing a book or details.",
        )
        self.key_row = Adw.PasswordEntryRow(
            title="API key", text=settings.google_books_api_key or "", show_apply_button=True
        )
        self.key_row.connect("apply", lambda row: ctx.settings.set_google_books_api_key(row.get_text()))
        books.add(self.key_row)
        page.add(books)
        self.add(page)
        self.phones = PhonesPage(sync) if sync else None
        if self.phones:
            self.add(self.phones)
