"""Process-wide services shared by the windows."""

import os
from dataclasses import dataclass
from pathlib import Path

from ..data.pending import PendingLookups
from ..data.repository import BookRepository
from ..data.settings import SettingsStore, default_data_dir
from ..lookup.service import LookupService


@dataclass
class AppContext:
    books: BookRepository
    settings: SettingsStore
    pending: PendingLookups
    cache_dir: Path

    def lookup(self) -> LookupService:
        """A lookup service using the Google Books key currently in settings."""
        return LookupService(google_books_key=self.settings.load().google_books_api_key)

    @classmethod
    def open_default(cls) -> "AppContext":
        settings = SettingsStore()
        data = default_data_dir()
        data.mkdir(parents=True, exist_ok=True)
        cache = Path(os.environ.get("XDG_CACHE_HOME") or Path.home() / ".cache") / "library"
        return cls(
            BookRepository(data / "library.db", settings.device_id()),
            settings,
            PendingLookups(data / "pending.json"),
            cache,
        )
