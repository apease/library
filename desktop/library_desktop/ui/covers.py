"""Cover thumbnails, downloaded once and cached on disk."""

import hashlib
import urllib.request
from pathlib import Path
from typing import Callable

from gi.repository import Gdk, GLib, Gtk

from ..lookup.service import TIMEOUT_S, USER_AGENT
from .background import run_in_thread


class CoverCache:
    def __init__(self, directory: Path):
        self._dir = directory / "covers"
        self._memory: dict[str, Gdk.Texture] = {}

    def load(self, url: str | None, done: Callable[[Gdk.Texture], None]) -> None:
        """Calls ``done`` with the cover texture (on the main loop); does nothing if it can't be had."""
        if not url:
            return
        if url in self._memory:
            done(self._memory[url])
            return
        path = self._dir / (hashlib.sha1(url.encode()).hexdigest() + ".img")

        def fetch() -> bytes:
            if path.is_file():
                return path.read_bytes()
            request = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
            with urllib.request.urlopen(request, timeout=TIMEOUT_S) as response:
                data = response.read()
            self._dir.mkdir(parents=True, exist_ok=True)
            path.write_bytes(data)
            return data

        def finished(data: bytes | None, error: BaseException | None) -> None:
            if error or not data:
                return
            try:
                texture = Gdk.Texture.new_from_bytes(GLib.Bytes.new(data))
            except GLib.Error:
                return
            self._memory[url] = texture
            done(texture)

        run_in_thread(fetch, finished)

    def thumbnail(self, url: str | None, size: int = 56) -> Gtk.Image:
        """A fixed-size square image showing the cover, or a book icon until (or unless) it loads."""
        image = Gtk.Image(icon_name="accessories-dictionary-symbolic", pixel_size=size, css_classes=["dim-label"])
        image.set_size_request(size, size)

        def loaded(texture: Gdk.Texture) -> None:
            image.set_from_paintable(texture)
            image.remove_css_class("dim-label")

        self.load(url, loaded)
        return image
