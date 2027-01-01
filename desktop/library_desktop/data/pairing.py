"""Phones allowed to sync (the ``paired_device`` table). Only SHA-256 digests of tokens are stored."""

import hashlib
import secrets
import sqlite3
import time
from dataclasses import dataclass
from importlib import resources
from pathlib import Path

from .repository import migrate


@dataclass(frozen=True)
class PairedDevice:
    token_sha256: str
    label: str
    device_id: str | None
    created_at: int
    last_sync_at: int | None
    revoked: bool


def _digest(token: str) -> str:
    return hashlib.sha256(token.encode()).hexdigest()


def _now_ms() -> int:
    return time.time_ns() // 1_000_000


class PairingStore:
    """Opens its own connection, so it can be used from the sync server's thread."""

    def __init__(self, path: Path | str):
        self._db = sqlite3.connect(path, isolation_level=None, check_same_thread=False, timeout=10)
        self._db.row_factory = sqlite3.Row
        self._db.executescript(resources.files(__package__).joinpath("schema.sql").read_text())
        migrate(self._db)

    def close(self) -> None:
        self._db.close()

    def pair(self, label: str) -> str:
        """Creates a token for a new phone and returns it. The token is not stored and cannot be shown again."""
        token = secrets.token_urlsafe(32)
        self._db.execute(
            "INSERT INTO paired_device (token_sha256, label, created_at) VALUES (?, ?, ?)",
            (_digest(token), label.strip() or "Phone", _now_ms()),
        )
        return token

    def authenticate(self, token: str) -> PairedDevice | None:
        row = self._db.execute(
            "SELECT * FROM paired_device WHERE token_sha256 = ? AND revoked = 0", (_digest(token),)
        ).fetchone()
        return _device(row) if row else None

    def record_sync(self, token: str, device_id: str) -> None:
        self._db.execute(
            "UPDATE paired_device SET device_id = ?, last_sync_at = ? WHERE token_sha256 = ?",
            (device_id, _now_ms(), _digest(token)),
        )

    def devices(self) -> list[PairedDevice]:
        rows = self._db.execute("SELECT * FROM paired_device WHERE revoked = 0 ORDER BY created_at")
        return [_device(r) for r in rows]

    def revoke(self, token_sha256: str) -> None:
        self._db.execute("UPDATE paired_device SET revoked = 1 WHERE token_sha256 = ?", (token_sha256,))


def _device(row: sqlite3.Row) -> PairedDevice:
    return PairedDevice(
        row["token_sha256"],
        row["label"],
        row["device_id"],
        row["created_at"],
        row["last_sync_at"],
        bool(row["revoked"]),
    )
