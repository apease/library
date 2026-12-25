"""Barcode scanning dialog: webcam or photo, plus typed ISBN."""

from typing import Callable

from gi.repository import Adw, Gtk
from PIL import Image

from ..data.book import BookDraft
from ..flows import scan
from ..scan.barcode import BarcodeUnavailable, first_book_code
from .background import run_in_thread
from .camera_view import CameraView
from .context import AppContext
from .images import choose_image


class ScanDialog(Adw.Dialog):
    """Calls ``on_found(draft)`` (after closing) when a book is identified or the user chooses manual entry."""

    def __init__(self, ctx: AppContext, on_found: Callable[[BookDraft], None]):
        super().__init__(title="Scan barcode", content_width=640, content_height=620)
        self.flow = scan.ScanFlow(ctx.settings, ctx.pending, ctx.lookup())
        self._on_found = on_found
        self._decoding = False

        header = Adw.HeaderBar()
        open_button = Gtk.Button(label="Open Photo...")
        open_button.connect("clicked", lambda *_: choose_image(self, self._decode, self._hint))
        header.pack_start(open_button)
        type_button = Gtk.Button(label="Type ISBN")
        type_button.connect("clicked", lambda *_: self._ask_isbn())
        header.pack_end(type_button)

        self.camera = CameraView(self._frame)
        self.status = Gtk.Label(wrap=True, xalign=0)
        self.actions = Gtk.Box(spacing=8)
        status_box = Gtk.Box(
            orientation=Gtk.Orientation.VERTICAL,
            spacing=8,
            margin_start=16,
            margin_end=16,
            margin_top=12,
            margin_bottom=16,
        )
        status_box.append(self.status)
        status_box.append(self.actions)
        body = Gtk.Box(orientation=Gtk.Orientation.VERTICAL)
        body.append(self.camera)
        body.append(status_box)
        view = Adw.ToolbarView(content=body)
        view.add_top_bar(header)
        self.set_child(view)
        self.camera.stop_when_closing(self)
        self.connect("map", lambda *_: self.camera.start())
        self._render()

    # Input

    def _frame(self, frame: Image.Image) -> None:
        if self._decoding or not self.flow.waiting:
            return
        self._decode(frame, quiet=True)

    def _decode(self, image: Image.Image, quiet: bool = False) -> None:
        self._decoding = True

        def done(result, error) -> None:
            self._decoding = False
            if isinstance(error, BarcodeUnavailable):
                self._hint(str(error))
            elif result is not None:
                self.on_barcode(result)
            elif not quiet:
                self._hint("No barcode found in that photo")

        run_in_thread(lambda: first_book_code(image), done)

    def on_barcode(self, result) -> None:
        isbn = self.flow.on_barcode(result)
        self._render()
        if isbn:
            self._look_up(isbn)

    def _ask_isbn(self) -> None:
        dialog = Adw.AlertDialog(heading="Type the ISBN", body="ISBN-10 or ISBN-13, with or without hyphens")
        entry = Gtk.Entry(activates_default=True, input_purpose=Gtk.InputPurpose.DIGITS)
        dialog.set_extra_child(entry)
        dialog.add_response("cancel", "Cancel")
        dialog.add_response("ok", "Look up")
        dialog.set_default_response("ok")
        dialog.set_response_appearance("ok", Adw.ResponseAppearance.SUGGESTED)

        def responded(_d, response: str) -> None:
            if response != "ok":
                return
            isbn = self.flow.on_typed_isbn(entry.get_text())
            if isbn is None:
                self._hint("That isn't a valid ISBN")
            else:
                self._render()
                self._look_up(isbn)

        dialog.connect("response", responded)
        dialog.present(self)

    def _look_up(self, isbn: str) -> None:
        run_in_thread(lambda: self.flow.look_up(isbn), lambda *_: self._render())

    def _hint(self, text: str) -> None:
        if isinstance(self.flow.state, (scan.Scanning, scan.UpcOnly)):
            self.flow.state = scan.Scanning(text, getattr(self.flow.state, "upc", None))
        self._render()

    # Output

    def _button(self, label: str, action: Callable[[], None], suggested: bool = False) -> None:
        button = Gtk.Button(label=label)
        if suggested:
            button.add_css_class("suggested-action")
        button.connect("clicked", lambda *_: action())
        self.actions.append(button)

    def _render(self) -> None:
        while child := self.actions.get_first_child():
            self.actions.remove(child)
        s = self.flow.state
        if isinstance(s, scan.Scanning):
            self.status.set_label(
                "Hold the barcode on the back cover up to the camera, or open a photo of it."
                + (f"\n{s.hint}" if s.hint else "")
            )
        elif isinstance(s, scan.LookingUp):
            self.status.set_label(f"Looking up ISBN {s.isbn13}...")
        elif isinstance(s, scan.UpcOnly):
            self.status.set_label(
                f"That's a store barcode (UPC {s.upc}), which can't identify the edition. "
                "Scan the ISBN barcode instead - usually inside the front cover or on the copyright page - "
                "or type the ISBN."
            )
        elif isinstance(s, scan.NotFound):
            self.status.set_label(f"No book found for ISBN {s.isbn13}.")
            self._button("Enter Details", self._manual, suggested=True)
            self._button("Scan Again", self._again)
        elif isinstance(s, scan.Failed):
            if s.saved:
                self.status.set_label("Saved. Use Retry Pending Lookups from the menu when you're back online.")
                self._button("Scan Another", self._again)
            else:
                self.status.set_label(f"Couldn't reach the book services: {s.message}")
                self._button("Save for Later", self._save_for_later, suggested=True)
                self._button("Enter Details", self._manual)
        elif isinstance(s, scan.Found):
            self.close()
            self._on_found(s.draft)

    def _manual(self) -> None:
        self.flow.enter_manually()
        self._render()

    def _again(self) -> None:
        self.flow.scan_again()
        self._render()

    def _save_for_later(self) -> None:
        self.flow.save_for_later()
        self._render()
