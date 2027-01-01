"""Book locations, mirroring ``org.home.library.data.Location`` on Android."""

import re
from enum import Enum

SUB_LOCATIONS: dict[str, tuple[str, ...]] = {"home": ("bedroom", "office", "living_room", "dining_room")}
SUB_LOCATION_LABELS = {
    "bedroom": "Bedroom",
    "office": "Office",
    "living_room": "Living rm",
    "dining_room": "Dining room",
}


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

    @property
    def sub_locations(self) -> tuple[str, ...]:
        """Room codes allowed within this location (sync-protocol 5.1); empty when it has none."""
        return SUB_LOCATIONS.get(self.value, ())

    def is_valid_sub_location(self, sub: str | None) -> bool:
        return sub is None or sub in self.sub_locations

    @classmethod
    def from_code(cls, code: str) -> "Location | None":
        try:
            return cls(code)
        except ValueError:
            return None


def parse_sub_location(text: str) -> str | None:
    """A room code from loose text such as "Living rm" or "living room" (docs/exchange.md); None if unknown."""
    key = re.sub(r"[^a-z0-9]", "", text.lower())
    key = key[:-2] + "room" if key.endswith("rm") else key
    return next((code for code in SUB_LOCATION_LABELS if code.replace("_", "") == key), None)
