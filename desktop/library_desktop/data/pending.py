"""ISBNs scanned while lookups were failing, kept in a JSON file until a retry resolves them."""

import json
import os
from pathlib import Path


class PendingLookups:
    def __init__(self, path: Path):
        self.path = path

    def isbns(self) -> list[str]:
        try:
            data = json.loads(self.path.read_text(encoding="utf-8"))
        except (OSError, ValueError):
            return []
        return [i for i in data if isinstance(i, str)] if isinstance(data, list) else []

    def add(self, isbn13: str) -> None:
        current = self.isbns()
        if isbn13 not in current:
            self._write(current + [isbn13])

    def remove(self, isbn13: str) -> None:
        self._write([i for i in self.isbns() if i != isbn13])

    def _write(self, isbns: list[str]) -> None:
        self.path.parent.mkdir(parents=True, exist_ok=True)
        tmp = self.path.with_suffix(".tmp")
        tmp.write_text(json.dumps(isbns) + "\n", encoding="utf-8")
        os.replace(tmp, self.path)
