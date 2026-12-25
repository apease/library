"""Starts and stops the phone sync server to match the preferences."""

from typing import Callable

from gi.repository import GLib

from ..data.pairing import PairedDevice, PairingStore
from ..sync.http import SyncServer, lan_address, pairing_uri
from .context import AppContext


class SyncController:
    """``on_change`` runs on the main loop after a phone changed the library."""

    def __init__(self, ctx: AppContext, on_change: Callable[[], None]):
        if ctx.db_path is None:
            raise ValueError("syncing needs the library's database path")
        self._ctx = ctx
        self._on_change = on_change
        self._pairing = PairingStore(ctx.db_path)
        self.server: SyncServer | None = None
        self.error: str | None = None

    @property
    def running(self) -> bool:
        return self.server is not None

    @property
    def address(self) -> str:
        port = self.server.port if self.server else self._ctx.settings.load().sync_port
        return f"{lan_address()}:{port}"

    def apply_settings(self) -> None:
        """Starts or stops the server to match the saved settings; ``error`` says why it couldn't start."""
        settings = self._ctx.settings.load()
        if settings.sync_enabled and self.server is None:
            try:
                self.server = SyncServer(
                    self._ctx.db_path,
                    self._ctx.settings.device_id(),
                    port=settings.sync_port,
                    on_change=lambda: GLib.idle_add(self._changed),
                )
            except OSError as err:
                self.error = f"Couldn't listen on port {settings.sync_port}: {err.strerror or err}"
                return
            self.server.start()
            self.error = None
        elif not settings.sync_enabled and self.server is not None:
            self.server.stop()
            self.server = None

    def set_enabled(self, enabled: bool) -> None:
        self._ctx.settings.set_sync(enabled)
        self.apply_settings()

    def pair(self, label: str) -> str:
        """Turns syncing on if needed and returns the pairing text for a new phone."""
        if not self.running:
            self.set_enabled(True)
        token = self._pairing.pair(label)
        port = self.server.port if self.server else self._ctx.settings.load().sync_port
        return pairing_uri(lan_address(), port, token, self._ctx.books.server_id)

    def devices(self) -> list[PairedDevice]:
        return self._pairing.devices()

    def revoke(self, device: PairedDevice) -> None:
        self._pairing.revoke(device.token_sha256)

    def shutdown(self) -> None:
        if self.server:
            self.server.stop()
            self.server = None
        self._pairing.close()

    def _changed(self) -> bool:
        self._on_change()
        return GLib.SOURCE_REMOVE
