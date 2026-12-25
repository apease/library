"""Choosing an image file."""

from typing import Callable

from gi.repository import Gio, GLib, Gtk
from PIL import Image, UnidentifiedImageError


def choose_image(parent: Gtk.Widget, done: Callable[[Image.Image], None], failed: Callable[[str], None]) -> None:
    """Shows a file chooser and calls ``done`` with the opened image."""
    filters = Gio.ListStore.new(Gtk.FileFilter)
    images = Gtk.FileFilter(name="Images")
    images.add_mime_type("image/*")
    filters.append(images)
    dialog = Gtk.FileDialog(title="Open photo", filters=filters)

    def opened(d: Gtk.FileDialog, result: Gio.AsyncResult) -> None:
        try:
            file = d.open_finish(result)
        except GLib.Error:
            return
        try:
            image = Image.open(file.get_path())
            image.load()
        except (OSError, UnidentifiedImageError) as err:
            failed(f"Couldn't open that image: {err}")
            return
        done(image)

    dialog.open(parent.get_root(), None, opened)
