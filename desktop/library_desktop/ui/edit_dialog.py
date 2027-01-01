"""Add/edit book dialog."""

from typing import Callable

from gi.repository import Adw, Gtk

from ..data.book import Book, BookDraft
from ..data.repository import InvalidBook
from ..flows.form import REASON_MESSAGES, BookForm
from .context import AppContext
from .covers import CoverCache
from .location import LocationRows

_FIELDS = (
    ("title", "Title"),
    ("subtitle", "Subtitle"),
    ("authors", "Authors (separate with ;)"),
    ("publisher", "Publisher"),
    ("year", "Year"),
    ("pages", "Pages"),
    ("isbn", "ISBN"),
    ("upc", "UPC"),
)


class EditDialog(Adw.Dialog):
    """Edits ``book``, or adds a new one from ``draft``. ``on_saved`` runs after a save or delete."""

    def __init__(
        self,
        ctx: AppContext,
        covers: CoverCache,
        on_saved: Callable[[], None],
        book: Book | None = None,
        draft: BookDraft | None = None,
    ):
        super().__init__(title="Edit book" if book else "Add book", content_width=520, content_height=720)
        self._ctx = ctx
        self._book = book
        self._on_saved = on_saved
        if book is not None:
            self.form = BookForm.from_book(book)
        elif draft is not None:
            self.form = BookForm.from_draft(draft)
        else:
            s = ctx.settings.load()
            self.form = BookForm(
                location=s.default_location,
                location_detail=s.default_location_detail or "",
                sub_location=s.default_sub_location,
            )

        header = Adw.HeaderBar(show_end_title_buttons=False, show_start_title_buttons=False)
        cancel = Gtk.Button(label="Cancel")
        cancel.connect("clicked", lambda *_: self.close())
        header.pack_start(cancel)
        self.save_button = Gtk.Button(label="Save")
        self.save_button.add_css_class("suggested-action")
        self.save_button.connect("clicked", lambda *_: self.save())
        header.pack_end(self.save_button)

        page = Adw.PreferencesPage()
        self.toasts = Adw.ToastOverlay(child=page)
        details = Adw.PreferencesGroup()
        cover = Gtk.Picture(content_fit=Gtk.ContentFit.CONTAIN, height_request=180, halign=Gtk.Align.CENTER)
        if self.form.cover_url:
            covers.load(self.form.cover_url, cover.set_paintable)
            page.add(self._group_of(cover))
        self.rows: dict[str, Adw.EntryRow] = {}
        for name, title in _FIELDS:
            if name == "upc" and not self.form.upc:
                continue
            row = Adw.EntryRow(title=title, text=getattr(self.form, name))
            row.connect("changed", self._changed, name)
            details.add(row)
            self.rows[name] = row
        page.add(details)

        where = Adw.PreferencesGroup(title="Location")
        self.location = LocationRows(
            self.form.location, self.form.location_detail, self._location_changed, self.form.sub_location
        )
        for row in self.location.rows():
            where.add(row)
        page.add(where)

        notes_group = Adw.PreferencesGroup(title="Notes")
        self.notes = Gtk.TextView(
            wrap_mode=Gtk.WrapMode.WORD_CHAR,
            top_margin=8,
            bottom_margin=8,
            left_margin=8,
            right_margin=8,
            height_request=80,
        )
        self.notes.get_buffer().set_text(self.form.notes)
        self.notes.add_css_class("card")
        notes_group.add(self.notes)
        page.add(notes_group)

        if book is not None:
            danger = Adw.PreferencesGroup()
            delete = Gtk.Button(label="Delete book", halign=Gtk.Align.CENTER)
            delete.add_css_class("destructive-action")
            delete.connect("clicked", lambda *_: self._confirm_delete())
            danger.add(delete)
            page.add(danger)

        view = Adw.ToolbarView(content=self.toasts)
        view.add_top_bar(header)
        self.set_child(view)

    @staticmethod
    def _group_of(widget: Gtk.Widget) -> Adw.PreferencesGroup:
        group = Adw.PreferencesGroup()
        group.add(widget)
        return group

    def _changed(self, row: Adw.EntryRow, name: str) -> None:
        self.form = self.form.with_changes(**{name: row.get_text()})
        row.remove_css_class("error")

    def _location_changed(self, location, detail, sub_location) -> None:
        self.form = self.form.with_changes(location=location, location_detail=detail, sub_location=sub_location)
        self.location.set_error(None)

    def save(self, confirm_duplicate: bool = False) -> bool:
        """Validates and saves. Returns True when the book was saved."""
        buf = self.notes.get_buffer()
        self.form = self.form.with_changes(notes=buf.get_text(buf.get_start_iter(), buf.get_end_iter(), False))
        errors = self.form.errors()
        for name, row in self.rows.items():
            (row.add_css_class if name in errors else row.remove_css_class)("error")
        self.location.set_error(errors.get("location"))
        if errors:
            self.toasts.add_toast(Adw.Toast(title=next(iter(errors.values()))))
            return False
        try:
            if self._book is not None:
                self._ctx.books.update(self.form.apply_to(self._book))
            else:
                draft = self.form.to_draft()
                dupes = self._ctx.books.find_duplicates(draft.isbn13, draft.upc)
                if dupes and not confirm_duplicate:
                    self._confirm_duplicate(dupes)
                    return False
                self._ctx.books.add(draft)
        except InvalidBook as err:
            self.toasts.add_toast(Adw.Toast(title=REASON_MESSAGES[err.reason]))
            return False
        self._remember_location()
        self._on_saved()
        self.close()
        return True

    def _remember_location(self) -> None:
        """Make this book's location the default for the next one: always for a new book, and for an
        edited book when its location, detail or room changed."""
        d = self.form.to_draft()
        before = self._book
        if before is None or (before.location, before.location_detail, before.sub_location) != (
            d.location,
            d.location_detail,
            d.sub_location,
        ):
            self._ctx.settings.set_default_location(d.location, d.location_detail, d.sub_location)

    def _confirm_duplicate(self, dupes: list[Book]) -> None:
        copies = f" ({len(dupes)} copies)" if len(dupes) > 1 else ""
        dialog = Adw.AlertDialog(
            heading="Already in your library", body=f'You already have "{dupes[0].title}"{copies}. Add another copy?'
        )
        dialog.add_response("cancel", "Cancel")
        dialog.add_response("add", "Add copy")
        dialog.set_response_appearance("add", Adw.ResponseAppearance.SUGGESTED)
        dialog.connect("response", lambda _d, r: r == "add" and self.save(confirm_duplicate=True))
        dialog.present(self)

    def _confirm_delete(self) -> None:
        dialog = Adw.AlertDialog(
            heading="Delete this book?", body="It will be removed here and, after the next sync, from your phone."
        )
        dialog.add_response("cancel", "Cancel")
        dialog.add_response("delete", "Delete")
        dialog.set_response_appearance("delete", Adw.ResponseAppearance.DESTRUCTIVE)
        dialog.connect("response", lambda _d, r: r == "delete" and self.delete())
        dialog.present(self)

    def delete(self) -> None:
        if self._book is not None:
            self._ctx.books.delete(self._book.id)
            self._on_saved()
            self.close()
