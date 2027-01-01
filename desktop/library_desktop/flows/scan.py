"""Barcode scanning flow (mirrors android ui/scan/ScanViewModel.kt).

Methods that look books up block on the network; the GTK layer runs them
in a worker thread.
"""

from dataclasses import dataclass, replace

from ..data.book import BookDraft
from ..data.isbn import normalize
from ..data.pending import PendingLookups
from ..data.settings import SettingsStore
from ..lookup.barcode import BarcodeKind, BarcodeResult
from ..lookup.service import LookupService, ProviderError


@dataclass(frozen=True)
class Scanning:
    hint: str | None = None
    upc: str | None = None


@dataclass(frozen=True)
class LookingUp:
    isbn13: str


@dataclass(frozen=True)
class UpcOnly:
    upc: str


@dataclass(frozen=True)
class NotFound:
    isbn13: str
    upc: str | None


@dataclass(frozen=True)
class Failed:
    isbn13: str
    upc: str | None
    message: str
    saved: bool = False


@dataclass(frozen=True)
class Found:
    draft: BookDraft


ScanState = Scanning | LookingUp | UpcOnly | NotFound | Failed | Found


class ScanFlow:
    def __init__(self, settings: SettingsStore, pending: PendingLookups, lookup: LookupService):
        self._settings = settings
        self._pending = pending
        self._lookup = lookup
        self.state: ScanState = Scanning()
        self._lookup_upc: str | None = None

    @property
    def waiting(self) -> bool:
        return isinstance(self.state, (Scanning, UpcOnly))

    @property
    def _upc(self) -> str | None:
        return getattr(self.state, "upc", None)

    def on_barcode(self, result: BarcodeResult) -> str | None:
        """Handles a decoded barcode. Returns the ISBN-13 to look up next, if any."""
        if not self.waiting:
            return None
        upc = self._upc
        if result.kind is BarcodeKind.ISBN:
            self._lookup_upc = upc
            self.state = LookingUp(result.isbn13)
            return result.isbn13
        if result.kind is BarcodeKind.UPC:
            if result.upc != upc:
                self.state = UpcOnly(result.upc)
        elif result.kind is BarcodeKind.INVALID:
            self.state = Scanning("Couldn't read that barcode cleanly - try a sharper picture", upc)
        else:
            self.state = Scanning("That isn't a book barcode", upc)
        return None

    def on_typed_isbn(self, text: str) -> str | None:
        """Returns the ISBN-13 to look up, or None when ``text`` is not a valid ISBN."""
        number = normalize(text)
        if number is None:
            return None
        self._lookup_upc = self._upc
        self.state = LookingUp(number.isbn13)
        return number.isbn13

    def look_up(self, isbn13: str) -> ScanState:
        """Blocking lookup of the ISBN returned by ``on_barcode``/``on_typed_isbn``; sets and returns the new state."""
        upc = self._lookup_upc
        defaults = self._settings.load()
        try:
            found = self._lookup.by_isbn(isbn13)
        except ProviderError as err:
            self.state = Failed(isbn13, upc, str(err) or "Lookup failed")
            return self.state
        if found is None:
            self.state = NotFound(isbn13, upc)
        else:
            self.state = Found(
                found.to_draft(
                    defaults.default_location, defaults.default_location_detail, upc, defaults.default_sub_location
                )
            )
        return self.state

    def save_for_later(self) -> None:
        if isinstance(self.state, Failed):
            self._pending.add(self.state.isbn13)
            self.state = replace(self.state, saved=True)

    def enter_manually(self) -> BookDraft:
        isbn = getattr(self.state, "isbn13", None)
        number = normalize(isbn) if isbn else None
        defaults = self._settings.load()
        draft = BookDraft(
            title="",
            isbn13=number.isbn13 if number else None,
            isbn10=number.isbn10 if number else None,
            upc=self._upc,
            location=defaults.default_location,
            location_detail=defaults.default_location_detail,
            sub_location=defaults.default_sub_location,
        )
        self.state = Found(draft)
        return draft

    def scan_again(self) -> None:
        self.state = Scanning()
