"""ISBN-10/13 and UPC-A check digits and normalisation (see spec/test-vectors/isbn.json)."""

import re
from typing import NamedTuple

_SEPARATORS = re.compile(r"[\s-]")
_THIRTEEN = re.compile(r"\d{13}")
_TEN = re.compile(r"\d{9}[\dX]")
_TWELVE = re.compile(r"\d{12}")


class IsbnNumber(NamedTuple):
    """A normalised ISBN. ``isbn10`` is None for 979 prefixes, which have no ISBN-10 form."""

    isbn13: str
    isbn10: str | None


def normalize(text: str) -> IsbnNumber | None:
    """Parse user or scanner input such as ``978-0-262-03384-8`` or ``080442957x``.

    Spaces and hyphens are ignored; anything else must be digits (plus a final
    X for ISBN-10). Only Bookland (978/979) EAN-13 codes are ISBNs.
    """
    s = _SEPARATORS.sub("", text).upper()
    if len(s) == 13 and is_valid_isbn13(s):
        return IsbnNumber(s, _to_isbn10(s) if s.startswith("978") else None)
    if len(s) == 10 and is_valid_isbn10(s):
        return IsbnNumber(_from_isbn10(s), s)
    return None


def is_valid_ean13(s: str) -> bool:
    """EAN-13 check digit only, without the Bookland prefix requirement."""
    return bool(_THIRTEEN.fullmatch(s)) and _ean13_check(s) == int(s[12])


def is_valid_isbn13(s: str) -> bool:
    return is_valid_ean13(s) and s[:3] in ("978", "979")


def is_valid_isbn10(s: str) -> bool:
    return bool(_TEN.fullmatch(s)) and _isbn10_check(s) == s[9]


def is_valid_upc_a(s: str) -> bool:
    if not _TWELVE.fullmatch(s):
        return False
    total = sum(int(c) * (3 if i % 2 == 0 else 1) for i, c in enumerate(s[:11]))
    return (10 - total % 10) % 10 == int(s[11])


def _ean13_check(s: str) -> int:
    total = sum(int(c) * (1 if i % 2 == 0 else 3) for i, c in enumerate(s[:12]))
    return (10 - total % 10) % 10


def _isbn10_check(s: str) -> str:
    r = (11 - sum(int(c) * (10 - i) for i, c in enumerate(s[:9])) % 11) % 11
    return "X" if r == 10 else str(r)


def _to_isbn10(isbn13: str) -> str:
    body = isbn13[3:12]
    return body + _isbn10_check(body)


def _from_isbn10(isbn10: str) -> str:
    body = "978" + isbn10[:9]
    return body + str(_ean13_check(body))
