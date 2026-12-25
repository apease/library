"""Cover text recognition with the Tesseract C API (``libtesseract5`` + ``tesseract-ocr-eng``).

The C API is used through ctypes rather than the ``tesseract`` command so
that each text line comes with its bounding box, which the cover query
needs (docs/lookup.md 6.1), without extra Python packages.
"""

import ctypes
import ctypes.util
import os
from pathlib import Path

from PIL import Image, ImageOps

from ..lookup.cover import OcrLine

_RIL_TEXTLINE = 2
_MIN_LONG_SIDE = 1600
_MAX_LONG_SIDE = 3000
_TESSDATA_DIRS = (
    "/usr/share/tesseract-ocr/5/tessdata",
    "/usr/share/tesseract-ocr/4.00/tessdata",
    "/usr/share/tessdata",
)


class OcrUnavailable(RuntimeError):
    """libtesseract or its English language data is missing."""


def _find_tessdata(lang: str) -> str | None:
    candidates = [os.environ.get("TESSDATA_PREFIX", ""), *_TESSDATA_DIRS]
    return next((d for d in candidates if d and (Path(d) / f"{lang}.traineddata").is_file()), None)


class Tesseract:
    """One Tesseract engine. Not thread-safe; use one instance per thread."""

    def __init__(self, lang: str = "eng"):
        name = ctypes.util.find_library("tesseract") or "libtesseract.so.5"
        try:
            lib = ctypes.CDLL(name)
        except OSError as err:
            raise OcrUnavailable("Install libtesseract5 to read covers") from err
        tessdata = _find_tessdata(lang)
        if tessdata is None:
            raise OcrUnavailable(f"Install tesseract-ocr-{lang} to read covers")
        p = ctypes.c_void_p
        lib.TessBaseAPICreate.restype = p
        lib.TessBaseAPIInit3.argtypes = [p, ctypes.c_char_p, ctypes.c_char_p]
        lib.TessBaseAPISetImage.argtypes = [p, ctypes.c_char_p, ctypes.c_int, ctypes.c_int, ctypes.c_int, ctypes.c_int]
        lib.TessBaseAPIRecognize.argtypes = [p, p]
        lib.TessBaseAPIGetIterator.argtypes = [p]
        lib.TessBaseAPIGetIterator.restype = p
        lib.TessResultIteratorGetPageIterator.argtypes = [p]
        lib.TessResultIteratorGetPageIterator.restype = p
        lib.TessResultIteratorGetUTF8Text.argtypes = [p, ctypes.c_int]
        lib.TessResultIteratorGetUTF8Text.restype = p
        lib.TessPageIteratorBoundingBox.argtypes = [p, ctypes.c_int] + [ctypes.POINTER(ctypes.c_int)] * 4
        lib.TessPageIteratorNext.argtypes = [p, ctypes.c_int]
        lib.TessResultIteratorConfidence.argtypes = [p, ctypes.c_int]
        lib.TessResultIteratorConfidence.restype = ctypes.c_float
        lib.TessResultIteratorDelete.argtypes = [p]
        lib.TessDeleteText.argtypes = [p]
        lib.TessBaseAPIEnd.argtypes = [p]
        lib.TessBaseAPIDelete.argtypes = [p]
        self._lib = lib
        self._api = lib.TessBaseAPICreate()
        if lib.TessBaseAPIInit3(self._api, tessdata.encode(), lang.encode()) != 0:
            lib.TessBaseAPIDelete(self._api)
            raise OcrUnavailable(f"Tesseract could not load {lang} from {tessdata}")

    def close(self) -> None:
        if self._api:
            self._lib.TessBaseAPIEnd(self._api)
            self._lib.TessBaseAPIDelete(self._api)
            self._api = None

    def __enter__(self) -> "Tesseract":
        return self

    def __exit__(self, *exc: object) -> None:
        self.close()

    def lines(self, image: Image.Image) -> list[OcrLine]:
        """Text lines in reading order with each line's box height and confidence."""
        gray = image.convert("L")
        width, height = gray.size
        lib, api = self._lib, self._api
        lib.TessBaseAPISetImage(api, gray.tobytes(), width, height, 1, width)
        if lib.TessBaseAPIRecognize(api, None) != 0:
            return []
        it = lib.TessBaseAPIGetIterator(api)
        if not it:
            return []
        out = []
        try:
            page = lib.TessResultIteratorGetPageIterator(it)
            box = [ctypes.c_int() for _ in range(4)]
            while True:
                ptr = lib.TessResultIteratorGetUTF8Text(it, _RIL_TEXTLINE)
                if ptr:
                    text = ctypes.string_at(ptr).decode("utf-8", "replace").strip()
                    lib.TessDeleteText(ptr)
                    confidence = float(lib.TessResultIteratorConfidence(it, _RIL_TEXTLINE))
                    if text and lib.TessPageIteratorBoundingBox(page, _RIL_TEXTLINE, *map(ctypes.byref, box)):
                        out.append(OcrLine(text, float(box[3].value - box[1].value), confidence))
                if not lib.TessPageIteratorNext(page, _RIL_TEXTLINE):
                    break
        finally:
            lib.TessResultIteratorDelete(it)
        return out


def prepare(image: Image.Image) -> Image.Image:
    """Grayscale, with the long side scaled into the range where Tesseract reads cover type best."""
    gray = image.convert("L")
    long_side = max(gray.size)
    if long_side < _MIN_LONG_SIDE or long_side > _MAX_LONG_SIDE:
        scale = (_MIN_LONG_SIDE if long_side < _MIN_LONG_SIDE else _MAX_LONG_SIDE) / long_side
        gray = gray.resize((round(gray.width * scale), round(gray.height * scale)), Image.LANCZOS)
    return gray


def read_cover(image: Image.Image) -> list[OcrLine]:
    """Lines from the photo and from an inverted copy, which catches light text on dark covers."""
    gray = prepare(image)
    with Tesseract() as engine:
        return engine.lines(gray) + engine.lines(ImageOps.invert(gray))
