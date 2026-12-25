"""Book identification: barcodes, bibliographic providers and cover search (docs/lookup.md)."""

from .barcode import BarcodeKind, BarcodeResult, classify
from .candidate import Candidate
from .cover import CoverQuery, OcrLine, build_query, rank
from .service import LookupService, ProviderError

__all__ = [
    "BarcodeKind",
    "BarcodeResult",
    "Candidate",
    "CoverQuery",
    "LookupService",
    "ProviderError",
    "OcrLine",
    "build_query",
    "classify",
    "rank",
]
