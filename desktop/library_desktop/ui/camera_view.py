"""Webcam preview widget feeding frames to a callback."""

import os
from typing import Callable

from gi.repository import Adw, Gdk, GLib, Gtk
from PIL import Image

from ..scan.webcam import Webcam, WebcamError


class CameraView(Gtk.Stack):
    """Shows the live camera, or a message when there is none. ``on_frame`` gets every frame."""

    def __init__(self, on_frame: Callable[[Image.Image], None] | None = None):
        super().__init__(vexpand=True, hexpand=True)
        self.picture = Gtk.Picture(content_fit=Gtk.ContentFit.CONTAIN, vexpand=True)
        self.message = Gtk.Label(wrap=True, justify=Gtk.Justification.CENTER, margin_start=24, margin_end=24)
        self.message.add_css_class("dim-label")
        self.add_named(self.picture, "camera")
        self.add_named(self.message, "message")
        self._on_frame = on_frame
        self._camera: Webcam | None = None
        self.last_frame: Image.Image | None = None
        self.connect("unrealize", lambda *_: self.stop())

    def stop_when_closing(self, dialog: Adw.Dialog) -> None:
        """Releases the camera as soon as ``dialog`` is asked to close.

        ``Adw.Dialog::closed`` only fires once the close animation has finished,
        which can be much later (or, without a running frame clock, never), and
        the camera must not stay on in the meantime.
        """

        def attempt(d: Adw.Dialog) -> None:
            self.stop()
            d.force_close()

        dialog.set_can_close(False)
        dialog.connect("close-attempt", attempt)

    def start(self) -> bool:
        """Starts the camera; returns False (showing a message) when there is none.

        ``LIBRARY_CAMERA`` selects a device such as ``/dev/video2``, or ``off`` to never open one.
        """
        if self._camera is not None:
            return True
        choice = os.environ.get("LIBRARY_CAMERA", "").strip()
        try:
            if choice == "off":
                raise WebcamError("The camera is turned off (LIBRARY_CAMERA=off).")
            if not choice and not Webcam.available():
                raise WebcamError("No camera found.")
            self._camera = Webcam(self._frame, self._error, device=choice or None)
            self._camera.start()
        except WebcamError as err:
            self._error(str(err))
            return False
        self.set_visible_child_name("camera")
        return True

    def stop(self) -> None:
        if self._camera:
            self._camera.stop()
            self._camera = None

    def _frame(self, frame: Image.Image) -> None:
        self.last_frame = frame
        data = GLib.Bytes.new(frame.tobytes())
        texture = Gdk.MemoryTexture.new(frame.width, frame.height, Gdk.MemoryFormat.R8G8B8, data, frame.width * 3)
        self.picture.set_paintable(texture)
        if self._on_frame:
            self._on_frame(frame)

    def _error(self, message: str) -> None:
        self.stop()
        self.message.set_label(f"{message}\nOpen a photo instead.")
        self.set_visible_child_name("message")
