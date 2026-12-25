"""Preferences page for pairing phones and turning the sync server on or off."""

import datetime

from gi.repository import Adw, Gtk

from .qr import qr_texture
from .sync_controller import SyncController


class PhonesPage(Adw.PreferencesPage):
    def __init__(self, sync: SyncController):
        super().__init__(title="Phones", icon_name="phone-symbolic")
        self._sync = sync
        server = Adw.PreferencesGroup(
            title="Sync with phones",
            description="Paired phones on the same network send and receive changes when they sync. "
            "Turn this off to stop the computer listening for them.",
        )
        self.switch = Adw.SwitchRow(title="Let paired phones sync")
        self.switch.set_active(sync.running)
        self.switch.connect("notify::active", self._toggled)
        server.add(self.switch)
        self.add(server)

        self.phones = Adw.PreferencesGroup(title="Paired phones")
        pair = Gtk.Button(label="Pair a Phone...", valign=Gtk.Align.CENTER)
        pair.add_css_class("suggested-action")
        pair.connect("clicked", lambda *_: self.ask_label())
        self.phones.set_header_suffix(pair)
        self.add(self.phones)
        self._rows: list[Gtk.Widget] = []
        self.last_pairing_text: str | None = None
        self.refresh()

    def refresh(self) -> None:
        self.switch.set_subtitle(
            self._sync.error or (f"Listening on {self._sync.address}" if self._sync.running else "Off")
        )
        for row in self._rows:
            self.phones.remove(row)
        self._rows = []
        devices = self._sync.devices()
        if not devices:
            row = Adw.ActionRow(
                title="No phones paired yet", subtitle="Use Pair a Phone, then scan the code in the phone app."
            )
            self._rows.append(row)
            self.phones.add(row)
        for device in devices:
            when = (
                datetime.datetime.fromtimestamp(device.last_sync_at / 1000).strftime("last synced %Y-%m-%d %H:%M")
                if device.last_sync_at
                else "never synced"
            )
            row = Adw.ActionRow(title=device.label, subtitle=when, use_markup=False)
            remove = Gtk.Button(icon_name="user-trash-symbolic", tooltip_text="Unpair", valign=Gtk.Align.CENTER)
            remove.add_css_class("flat")
            remove.connect("clicked", lambda _b, d=device: self._revoke(d))
            row.add_suffix(remove)
            self._rows.append(row)
            self.phones.add(row)

    def _toggled(self, *_: object) -> None:
        if self.switch.get_active() != self._sync.running:
            self._sync.set_enabled(self.switch.get_active())
            if self._sync.error:
                self.switch.set_active(False)
        self.refresh()

    def _revoke(self, device) -> None:
        self._sync.revoke(device)
        self.refresh()

    def ask_label(self) -> None:
        dialog = Adw.AlertDialog(
            heading="Pair a phone", body="Give the phone a name you'll recognise, such as \"Alice's phone\"."
        )
        entry = Gtk.Entry(text="Phone", activates_default=True)
        dialog.set_extra_child(entry)
        dialog.add_response("cancel", "Cancel")
        dialog.add_response("pair", "Pair")
        dialog.set_default_response("pair")
        dialog.set_response_appearance("pair", Adw.ResponseAppearance.SUGGESTED)
        dialog.connect("response", lambda _d, r: r == "pair" and self.show_pairing(entry.get_text()))
        dialog.present(self)

    def show_pairing(self, label: str) -> None:
        text = self._sync.pair(label)
        self.last_pairing_text = text
        self.switch.set_active(self._sync.running)
        self.refresh()
        box = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=12)
        texture = qr_texture(text)
        if texture is not None:
            box.append(Gtk.Picture(paintable=texture, can_shrink=True, width_request=240, height_request=240))
        else:
            box.append(Gtk.Label(label="(Install python3-qrcode to show a QR code here.)", css_classes=["dim-label"]))
        selectable = Gtk.Label(label=text, selectable=True, wrap=True, wrap_mode=2, css_classes=["monospace"])
        box.append(selectable)
        dialog = Adw.AlertDialog(
            heading=f"Pair {label.strip() or 'Phone'}",
            body="In the phone app open Settings, choose Pair with computer and scan this code, or type the text. "
            "It is shown only once and lets the phone read and change your library, so keep it private.",
            extra_child=box,
        )
        dialog.add_response("done", "Done")
        dialog.present(self)
