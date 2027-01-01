"""Persistent user settings, stored as JSON under the XDG config directory."""

import json
import os
import uuid
from dataclasses import dataclass
from pathlib import Path

from .location import Location


def default_config_dir() -> Path:
    base = os.environ.get("XDG_CONFIG_HOME") or Path.home() / ".config"
    return Path(base) / "library"


def default_data_dir() -> Path:
    base = os.environ.get("XDG_DATA_HOME") or Path.home() / ".local" / "share"
    return Path(base) / "library"


@dataclass(frozen=True)
class LibrarySettings:
    """``default_location_detail`` is non-blank whenever ``default_location`` requires detail, and
    ``default_sub_location`` is a room allowed at ``default_location`` (or None)."""

    default_location: Location = Location.HOME
    default_location_detail: str | None = None
    google_books_api_key: str | None = None
    sync_enabled: bool = False
    sync_port: int = 8765
    default_sub_location: str | None = None


class SettingsStore:
    """Reads and atomically rewrites ``settings.json``. Unreadable files fall back to defaults."""

    def __init__(self, path: Path | None = None):
        self.path = path or default_config_dir() / "settings.json"

    def load(self) -> LibrarySettings:
        raw = self._read()
        location = Location.from_code(str(raw.get("default_location", ""))) or Location.HOME
        detail = raw.get("default_location_detail")
        detail = detail if isinstance(detail, str) else None
        if not location.is_valid_detail(detail):
            location, detail = Location.HOME, None
        sub = raw.get("default_sub_location")
        sub = sub if isinstance(sub, str) and location.is_valid_sub_location(sub) else None
        key = raw.get("google_books_api_key")
        port = raw.get("sync_port")
        return LibrarySettings(
            location,
            detail,
            key if isinstance(key, str) and key else None,
            raw.get("sync_enabled") is True,
            port if type(port) is int and 0 < port < 65536 else 8765,
            sub,
        )

    def set_default_location(self, location: Location, detail: str | None, sub_location: str | None = None) -> bool:
        """Set the location (with its detail and room) given to new books. Returns False, changing
        nothing, if ``detail`` is required but blank or the room does not belong to ``location``."""
        detail = (detail or "").strip() or None
        if not location.is_valid_detail(detail) or not location.is_valid_sub_location(sub_location):
            return False
        self._update(
            default_location=location.value,
            default_location_detail=detail if location.requires_detail else None,
            default_sub_location=sub_location,
        )
        return True

    def set_google_books_api_key(self, key: str | None) -> None:
        self._update(google_books_api_key=(key or "").strip() or None)

    def set_sync(self, enabled: bool, port: int | None = None) -> None:
        """Turns the phone sync server on or off; ``port`` None keeps the current one."""
        self._update(sync_enabled=enabled, **({"sync_port": port} if port else {}))

    def device_id(self) -> str:
        """This installation's sync identity, created on first use and then fixed."""
        existing = self._read().get("device_id")
        if isinstance(existing, str) and existing:
            return existing
        new_id = str(uuid.uuid4())
        self._update(device_id=new_id)
        return new_id

    def _read(self) -> dict:
        try:
            data = json.loads(self.path.read_text(encoding="utf-8"))
        except (OSError, ValueError):
            return {}
        return data if isinstance(data, dict) else {}

    def _update(self, **values: object) -> None:
        data = self._read()
        for k, v in values.items():
            if v is None:
                data.pop(k, None)
            else:
                data[k] = v
        self.path.parent.mkdir(parents=True, exist_ok=True)
        tmp = self.path.with_suffix(".tmp")
        tmp.write_text(json.dumps(data, indent=2, sort_keys=True) + "\n", encoding="utf-8")
        os.replace(tmp, self.path)
