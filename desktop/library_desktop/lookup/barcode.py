"""Classifying decoded barcodes (docs/lookup.md section 2)."""

from dataclasses import dataclass
from enum import Enum

from ..data.isbn import is_valid_ean13, is_valid_upc_a


class BarcodeKind(Enum):
    ISBN = "isbn"
    UPC = "upc"
    INVALID = "invalid"
    OTHER = "other"


@dataclass(frozen=True)
class BarcodeResult:
    kind: BarcodeKind
    isbn13: str | None = None
    upc: str | None = None


def classify(symbology: str, raw: str) -> BarcodeResult:
    """Classify a barcode given its symbology name (``EAN_13``, ``UPC_A``, ...) and text."""
    if symbology == "EAN_13":
        if not is_valid_ean13(raw):
            return BarcodeResult(BarcodeKind.INVALID)
        if raw[:3] in ("978", "979"):
            return BarcodeResult(BarcodeKind.ISBN, isbn13=raw)
        if raw.startswith("0"):
            return BarcodeResult(BarcodeKind.UPC, upc=raw[1:])
        return BarcodeResult(BarcodeKind.OTHER)
    if symbology == "UPC_A":
        if is_valid_upc_a(raw):
            return BarcodeResult(BarcodeKind.UPC, upc=raw)
        return BarcodeResult(BarcodeKind.INVALID)
    return BarcodeResult(BarcodeKind.OTHER)
