"""Webcam frames through GStreamer (``v4l2src`` from gstreamer1.0-plugins-good)."""

from typing import Callable

import gi

gi.require_version("Gst", "1.0")
gi.require_version("GstApp", "1.0")
from gi.repository import GLib, Gst, GstApp  # noqa: E402
from PIL import Image  # noqa: E402

Gst.init(None)


class WebcamError(RuntimeError):
    pass


class Webcam:
    """Delivers RGB frames from the first camera, at most ``fps`` per second, on the GLib main loop."""

    def __init__(
        self,
        on_frame: Callable[[Image.Image], None],
        on_error: Callable[[str], None],
        fps: int = 10,
        device: str | None = None,
    ):
        source = f"v4l2src device={device}" if device else "v4l2src"
        description = (
            f"{source} ! videoconvert ! videoscale ! videorate "
            f"! video/x-raw,format=RGB,width=[1,1280],height=[1,960],framerate={fps}/1 "
            "! appsink name=sink max-buffers=1 drop=true emit-signals=true sync=false"
        )
        try:
            self._pipeline = Gst.parse_launch(description)
        except GLib.Error as err:
            raise WebcamError(str(err)) from err
        self._on_frame = on_frame
        self._on_error = on_error
        sink: GstApp.AppSink = self._pipeline.get_by_name("sink")
        sink.connect("new-sample", self._sample)
        bus = self._pipeline.get_bus()
        bus.add_signal_watch()
        bus.connect("message::error", self._error)

    @staticmethod
    def available() -> bool:
        monitor = Gst.DeviceMonitor.new()
        monitor.add_filter("Video/Source", None)
        if not monitor.start():
            return False
        try:
            return bool(monitor.get_devices())
        finally:
            monitor.stop()

    def start(self) -> None:
        if self._pipeline.set_state(Gst.State.PLAYING) == Gst.StateChangeReturn.FAILURE:
            raise WebcamError("The camera could not be started")

    def stop(self) -> None:
        self._pipeline.set_state(Gst.State.NULL)
        self._pipeline.get_bus().remove_signal_watch()

    def _sample(self, sink: GstApp.AppSink) -> Gst.FlowReturn:
        sample = sink.emit("pull-sample")
        if sample is None:
            return Gst.FlowReturn.OK
        caps = sample.get_caps().get_structure(0)
        width, height = caps.get_value("width"), caps.get_value("height")
        buffer = sample.get_buffer()
        ok, info = buffer.map(Gst.MapFlags.READ)
        if not ok:
            return Gst.FlowReturn.OK
        try:
            stride = len(info.data) // height
            frame = Image.frombuffer("RGB", (width, height), bytes(info.data), "raw", "RGB", stride, 1)
        finally:
            buffer.unmap(info)
        GLib.idle_add(self._deliver, frame)
        return Gst.FlowReturn.OK

    def _deliver(self, frame: Image.Image) -> bool:
        self._on_frame(frame)
        return GLib.SOURCE_REMOVE

    def _error(self, _bus: Gst.Bus, message: Gst.Message) -> None:
        err, _debug = message.parse_error()
        self.stop()
        self._on_error(err.message)
