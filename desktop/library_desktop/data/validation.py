"""Record validation from sync-protocol section 7."""

import re
from enum import Enum
from typing import Any, Mapping

from . import isbn
from .location import Location

_UUID = re.compile(r"[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")


class RejectReason(Enum):
    """Rejection reasons, in the order they are checked."""

    INVALID_ID = "invalid_id"
    MISSING_TITLE = "missing_title"
    INVALID_LOCATION = "invalid_location"
    MISSING_LOCATION_DETAIL = "missing_location_detail"
    INVALID_SUB_LOCATION = "invalid_sub_location"
    INVALID_ISBN = "invalid_isbn"
    INVALID_UPC = "invalid_upc"
    INVALID_TIMESTAMP = "invalid_timestamp"


def _str(record: Mapping[str, Any], key: str) -> str | None:
    value = record.get(key)
    return value if isinstance(value, str) else None


def validate(record: Mapping[str, Any]) -> RejectReason | None:
    """Return the first failing reason for a wire-format record, or None when it is valid."""
    book_id = _str(record, "id")
    if book_id is None or not _UUID.fullmatch(book_id):
        return RejectReason.INVALID_ID
    title = _str(record, "title")
    if not title or not title.strip():
        return RejectReason.MISSING_TITLE
    location = Location.from_code(_str(record, "location") or "")
    if location is None:
        return RejectReason.INVALID_LOCATION
    if not location.is_valid_detail(_str(record, "location_detail")):
        return RejectReason.MISSING_LOCATION_DETAIL
    sub = record.get("sub_location")
    if sub is not None and not (isinstance(sub, str) and location.is_valid_sub_location(sub)):
        return RejectReason.INVALID_SUB_LOCATION
    isbn13, isbn10 = _str(record, "isbn13"), _str(record, "isbn10")
    if (isbn13 is not None and not isbn.is_valid_isbn13(isbn13)) or (
        isbn10 is not None and not isbn.is_valid_isbn10(isbn10)
    ):
        return RejectReason.INVALID_ISBN
    upc = _str(record, "upc")
    if upc is not None and not isbn.is_valid_upc_a(upc):
        return RejectReason.INVALID_UPC
    for key in ("created_at", "updated_at"):
        value = record.get(key)
        if type(value) is not int or value < 0:
            return RejectReason.INVALID_TIMESTAMP
    return None
