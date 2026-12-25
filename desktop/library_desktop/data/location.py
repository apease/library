"""Book locations, mirroring ``org.home.library.data.Location`` on Android."""

from enum import Enum


class Location(Enum):
    """Where a book is kept. The value is what is stored and synced."""

    HOME = "home"
    WORK = "work"
    RANCH = "ranch"
    LOANED = "loaned"
    OTHER = "other"

    @property
    def requires_detail(self) -> bool:
        return self in (Location.LOANED, Location.OTHER)

    def is_valid_detail(self, detail: str | None) -> bool:
        """True when ``detail`` satisfies this location's free-text requirement."""
        return not self.requires_detail or bool(detail and detail.strip())

    @classmethod
    def from_code(cls, code: str) -> "Location | None":
        try:
            return cls(code)
        except ValueError:
            return None
