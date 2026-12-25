"""Server side of a sync request (docs/sync-protocol.md 6.2), independent of HTTP."""

import time
from dataclasses import dataclass
from typing import Any, Callable

from ..data.book import Book
from ..data.pairing import PairingStore
from ..data.repository import BookRepository
from ..data.version import compare_versions

PROTOCOL = 1
PAGE_LIMIT = 500
FUTURE_LIMIT_MS = 86_400_000


@dataclass(frozen=True)
class Reply:
    status: int
    body: dict[str, Any]
    changed: bool = False
    """True when the request wrote to the library (so open windows should refresh)."""


def _error(status: int, code: str, message: str) -> Reply:
    return Reply(status, {"error": code, "message": message})


class SyncService:
    def __init__(
        self,
        books: BookRepository,
        pairing: PairingStore,
        server_name: str = "library-desktop",
        clock: Callable[[], int] = lambda: time.time_ns() // 1_000_000,
        page_limit: int = PAGE_LIMIT,
    ):
        self._books = books
        self._pairing = pairing
        self._name = server_name
        self._clock = clock
        self.page_limit = page_limit

    def hello(self) -> Reply:
        return Reply(
            200,
            {
                "app": "library-desktop",
                "protocol": PROTOCOL,
                "server_id": self._books.server_id,
                "server_name": self._name,
                "server_time": self._clock(),
            },
        )

    def sync(self, token: str | None, request: Any) -> Reply:
        """Handles ``POST /api/v1/sync``."""
        device = self._pairing.authenticate(token) if token else None
        if device is None:
            return _error(401, "unauthorized", "Pair this phone again on the computer")
        if not isinstance(request, dict) or not isinstance(request.get("changes"), list):
            return _error(400, "bad_request", "Expected a JSON object with a changes list")
        if request.get("protocol") != PROTOCOL:
            return _error(426, "protocol_unsupported", f"This computer speaks sync protocol {PROTOCOL}")
        if request.get("server_id") != self._books.server_id:
            return _error(409, "server_changed", "The library on this computer was replaced")
        since = request.get("since_seq")
        device_id = request.get("device_id")
        if type(since) is not int or since < 0 or not isinstance(device_id, str):
            return _error(400, "bad_request", "since_seq and device_id are required")

        now = self._clock()
        accepted: list[str] = []
        rejected: list[dict[str, str]] = []
        written = False
        # Pairing uses its own connection, so it must not be written inside the books transaction.
        self._pairing.record_sync(token, device_id)
        with self._books.transaction():
            for change in request["changes"]:
                result = Book.from_wire(change) if isinstance(change, dict) else None
                if not isinstance(result, Book):
                    book_id = change.get("id") if isinstance(change, dict) else None
                    reason = result.value if result is not None else "invalid_id"
                    rejected.append({"id": book_id if isinstance(book_id, str) else "", "reason": reason})
                    continue
                incoming = result
                if incoming.updated_at > now + FUTURE_LIMIT_MS:
                    incoming = incoming.with_changes(updated_at=now)
                current = self._books.get(incoming.id, include_deleted=True)
                if (
                    current is None
                    or compare_versions(
                        incoming.updated_at, incoming.updated_by, current.updated_at, current.updated_by
                    )
                    > 0
                ):
                    self._books.store(incoming)
                    written = True
                if incoming.id not in accepted:
                    accepted.append(incoming.id)

            part1 = [self._books.get(i, include_deleted=True) for i in accepted]
            later = [
                b for b in self._books.changed_since(since, self.page_limit + len(accepted) + 1) if b.id not in accepted
            ]
            more = len(later) > self.page_limit
            part2 = later[: self.page_limit]
        next_seq = max(
            [since] + [b.server_seq for b in part2] + ([] if more else [b.server_seq for b in part1 if b is not None])
        )
        return Reply(
            200,
            {
                "server_id": self._books.server_id,
                "server_time": now,
                "accepted": accepted,
                "rejected": rejected,
                "changes": [b.to_wire(include_server_seq=True) for b in part1 + part2 if b is not None],
                "next_seq": next_seq,
                "more": more,
            },
            changed=written,
        )
