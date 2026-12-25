"""Barcode and OCR backends against generated images. Skipped when the system libraries are missing."""

import importlib.util

import pytest
from PIL import Image, ImageDraw, ImageFont

from library_desktop.lookup import BarcodeKind, build_query
from library_desktop.scan import ocr

_L = ["0001101", "0011001", "0010011", "0111101", "0100011", "0110001", "0101111", "0111011", "0110111", "0001011"]
_G = ["0100111", "0110011", "0011011", "0100001", "0011101", "0111001", "0000101", "0010001", "0001001", "0010111"]
_R = ["1110010", "1100110", "1101100", "1000010", "1011100", "1001110", "1010000", "1000100", "1001000", "1110100"]
_PARITY = ["LLLLLL", "LLGLGG", "LLGGLG", "LLGGGL", "LGLLGG", "LGGLLG", "LGGGLL", "LGLGLG", "LGLGGL", "LGGLGL"]


def ean13_image(code: str, module: int = 4) -> Image.Image:
    """Renders an EAN-13 barcode (a UPC-A is the same with a leading 0)."""
    bits = "101"
    for i, d in enumerate(code[1:7]):
        bits += (_L if _PARITY[int(code[0])][i] == "L" else _G)[int(d)]
    bits += "01010" + "".join(_R[int(d)] for d in code[7:]) + "101"
    quiet = 12 * module
    img = Image.new("L", (len(bits) * module + 2 * quiet, 70 * module), 255)
    draw = ImageDraw.Draw(img)
    for i, bit in enumerate(bits):
        if bit == "1":
            draw.rectangle([quiet + i * module, 8, quiet + (i + 1) * module - 1, img.height - 8], fill=0)
    return img


needs_zbar = pytest.mark.skipif(importlib.util.find_spec("pyzbar") is None, reason="python3-pyzbar is not installed")


@needs_zbar
@pytest.mark.parametrize(
    "code,kind,value",
    [
        ("9780262033848", BarcodeKind.ISBN, "9780262033848"),
        ("0070999602004", BarcodeKind.UPC, "070999602004"),
        ("5901234123457", BarcodeKind.OTHER, None),
    ],
)
def test_barcode_from_image(code, kind, value):
    from library_desktop.scan.barcode import first_book_code

    result = first_book_code(ean13_image(code).convert("RGB"))
    assert result.kind is kind
    assert (result.isbn13 or result.upc) == value


@needs_zbar
def test_isbn_preferred_over_upc_in_same_photo():
    from library_desktop.scan.barcode import first_book_code

    upc, isbn = ean13_image("0070999602004"), ean13_image("9780262033848")
    both = Image.new("L", (upc.width + isbn.width + 40, upc.height), 255)
    both.paste(upc, (0, 0))
    both.paste(isbn, (upc.width + 40, 0))
    assert first_book_code(both).isbn13 == "9780262033848"


@needs_zbar
def test_blank_image_has_no_code():
    from library_desktop.scan.barcode import first_book_code

    assert first_book_code(Image.new("RGB", (300, 200), "white")) is None


def _tesseract_ready() -> bool:
    try:
        ocr.Tesseract().close()
        return True
    except ocr.OcrUnavailable:
        return False


def _font(size):
    for path in (
        "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf",
        "/usr/share/fonts/truetype/liberation/LiberationSans-Bold.ttf",
    ):
        try:
            return ImageFont.truetype(path, size)
        except OSError:
            continue
    pytest.skip("no TrueType font to draw a test cover")


@pytest.mark.skipif(not _tesseract_ready(), reason="libtesseract5 and tesseract-ocr-eng are needed")
def test_cover_ocr_feeds_the_query():
    img = Image.new("RGB", (900, 1350), (120, 20, 30))
    d = ImageDraw.Draw(img)
    d.text((60, 80), "PENGUIN CLASSICS", font=_font(36), fill=(240, 230, 200))
    d.text((60, 420), "CRIME AND", font=_font(110), fill="white")
    d.text((60, 560), "PUNISHMENT", font=_font(110), fill="white")
    d.text((60, 900), "FYODOR DOSTOEVSKY", font=_font(56), fill=(240, 220, 160))
    d.text((60, 1000), "Translated by David McDuff", font=_font(30), fill=(220, 220, 220))
    lines = ocr.read_cover(img)
    assert all(line.confidence is not None for line in lines)
    query = build_query(lines)
    assert query is not None
    assert set(query.searches[0].split()) == {"crime", "punishment"}
    assert "FYODOR DOSTOEVSKY" in [e.upper() for e in query.evidence]
    assert "PENGUIN CLASSICS" in [e.upper() for e in query.evidence]
    assert not any("translated" in e.lower() for e in query.evidence)


def test_prepare_scales_into_range():
    assert max(ocr.prepare(Image.new("RGB", (140, 215))).size) == 1600
    assert max(ocr.prepare(Image.new("RGB", (4000, 3000))).size) == 3000
    assert ocr.prepare(Image.new("RGB", (1200, 2000))).size == (1200, 2000)


def test_missing_language_data_is_reported(monkeypatch, tmp_path):
    monkeypatch.setattr(ocr, "_TESSDATA_DIRS", (str(tmp_path),))
    monkeypatch.setenv("TESSDATA_PREFIX", str(tmp_path))
    with pytest.raises(ocr.OcrUnavailable, match="tesseract-ocr-eng|libtesseract5"):
        ocr.Tesseract()
