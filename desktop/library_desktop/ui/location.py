"""Location chooser: location, room (for locations that have rooms) and detail rows.

Loaned and Other ask for text first.
"""

from typing import Callable

from gi.repository import Adw, GObject, Gtk

from ..data.location import SUB_LOCATION_LABELS, Location
from ..flows.form import LABELS, detail_prompt

_ORDER = list(Location)


class LocationRows(GObject.Object):
    """Preferences rows to add to an ``Adw.PreferencesGroup``. ``on_change(location, detail, room)``
    is called whenever the user settles on a new location or room."""

    def __init__(
        self,
        location: Location,
        detail: str,
        on_change: Callable[[Location, str, str | None], None],
        sub_location: str | None = None,
    ):
        super().__init__()
        self.location = location
        self.detail = detail
        self.sub_location = sub_location if sub_location in location.sub_locations else None
        self._on_change = on_change
        self._reverting = False
        self.last_prompt: Adw.AlertDialog | None = None
        self.last_prompt_entry: Gtk.Entry | None = None
        self.combo = Adw.ComboRow(title="Location", model=Gtk.StringList.new([LABELS[loc] for loc in _ORDER]))
        self.combo.set_selected(_ORDER.index(location))
        self.combo.connect("notify::selected", self._selected)
        self.detail_row = Adw.ActionRow(title=detail_prompt(location) or "Detail", use_markup=False)
        change = Gtk.Button(label="Change", valign=Gtk.Align.CENTER)
        change.add_css_class("flat")
        change.connect("clicked", lambda *_: self.ask(self.location))
        self.detail_row.add_suffix(change)
        self.room = Adw.ComboRow(title="Room")
        self.room.connect("notify::selected", self._room_selected)
        self._refresh()

    def rows(self) -> list[Gtk.Widget]:
        return [self.combo, self.room, self.detail_row]

    def _room_codes(self) -> list[str | None]:
        return [None, *self.location.sub_locations]

    def _room_selected(self, *_: object) -> None:
        if self._reverting:
            return
        codes = self._room_codes()
        index = self.room.get_selected()
        if index < len(codes) and codes[index] != self.sub_location:
            self.sub_location = codes[index]
            self._on_change(self.location, self.detail, self.sub_location)

    def select_room(self, code: str | None) -> None:
        """Choose a room (None for not set), as if the user had picked it."""
        self.room.set_selected(self._room_codes().index(code))

    def set_error(self, message: str | None) -> None:
        for row in self.rows():
            (row.add_css_class if message else row.remove_css_class)("error")

    def ask(self, target: Location) -> None:
        """Shows the prompt for ``target``; the location only changes if text is entered."""
        dialog = Adw.AlertDialog(heading=detail_prompt(target))
        entry = Gtk.Entry(text=self.detail if target == self.location else "", activates_default=True)
        entry.set_placeholder_text("Name, and date if you like" if target is Location.LOANED else "e.g. Storage unit")
        dialog.set_extra_child(entry)
        dialog.add_response("cancel", "Cancel")
        dialog.add_response("ok", "OK")
        dialog.set_response_appearance("ok", Adw.ResponseAppearance.SUGGESTED)
        dialog.set_default_response("ok")
        dialog.set_close_response("cancel")
        dialog.set_response_enabled("ok", bool(entry.get_text().strip()))
        entry.connect("changed", lambda e: dialog.set_response_enabled("ok", bool(e.get_text().strip())))

        def responded(_d: Adw.AlertDialog, response: str) -> None:
            if response == "ok" and entry.get_text().strip():
                self._set(target, entry.get_text().strip())
            else:
                self._revert()

        dialog.connect("response", responded)
        dialog.present(self.combo)
        self.last_prompt = dialog
        self.last_prompt_entry = entry

    def _selected(self, *_: object) -> None:
        if self._reverting:
            return
        target = _ORDER[self.combo.get_selected()]
        if target == self.location:
            return
        if target.requires_detail:
            self.ask(target)
        else:
            self._set(target, "")

    def _set(self, location: Location, detail: str) -> None:
        if self.sub_location not in location.sub_locations:
            self.sub_location = None
        self.location, self.detail = location, detail
        self._revert()
        self._refresh()
        self._on_change(location, detail, self.sub_location)

    def _revert(self) -> None:
        self._reverting = True
        self.combo.set_selected(_ORDER.index(self.location))
        self._reverting = False

    def _refresh(self) -> None:
        self._reverting = True
        rooms = self.location.sub_locations
        self.room.set_model(Gtk.StringList.new(["Not set", *(SUB_LOCATION_LABELS[r] for r in rooms)]))
        self.room.set_selected(self._room_codes().index(self.sub_location))
        self.room.set_visible(bool(rooms))
        self._reverting = False
        self.detail_row.set_visible(self.location.requires_detail)
        self.detail_row.set_title(detail_prompt(self.location) or "Detail")
        self.detail_row.set_subtitle(self.detail or "(not given)")
