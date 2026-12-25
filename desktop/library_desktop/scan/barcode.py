"""Barcode decoding with ZBar (``python3-pyzbar``)."""

from PIL import Image

from ..lookup.barcode import BarcodeResult, classify

_SYMBOLOGIES = {"EAN13": "EAN_13", "UPCA": "UPC_A"}


class BarcodeUnavailable(RuntimeError):
    """ZBar or its Python binding is not installed."""


def decode(image: Image.Image) -> list[tuple[str, str]]:
    """EAN-13 and UPC-A codes in ``image`` as (symbology, digits), using the names of docs/lookup.md."""
    try:
        from pyzbar import pyzbar
    except ImportError as err:  # pragma: no cover - depends on the system
        raise BarcodeUnavailable("Install python3-pyzbar to read barcodes") from err
    found = pyzbar.decode(image.convert("L"), symbols=[pyzbar.ZBarSymbol.EAN13, pyzbar.ZBarSymbol.UPCA])
    return [(_SYMBOLOGIES[s.type], s.data.decode("ascii", "replace")) for s in found if s.type in _SYMBOLOGIES]


def first_book_code(image: Image.Image) -> BarcodeResult | None:
    """The most useful code in the image: an ISBN if there is one, else a UPC, else whatever was read."""
    results = [classify(sym, raw) for sym, raw in decode(image)]
    for kind in ("isbn", "upc", "invalid", "other"):
        for r in results:
            if r.kind.value == kind:
                return r
    return None
