"""Retrying lookups saved while offline (mirrors BookListViewModel.retryPending)."""

from dataclasses import dataclass

from ..data.pending import PendingLookups
from ..data.repository import BookRepository, InvalidBook
from ..data.settings import SettingsStore
from ..lookup.service import LookupService, ProviderError


@dataclass(frozen=True)
class RetryReport:
    added: int = 0
    not_found: int = 0
    still_waiting: int = 0

    def message(self) -> str | None:
        parts = []
        if self.added:
            parts.append(f"Added {self.added} book{'' if self.added == 1 else 's'}")
        if self.not_found:
            parts.append(f"{self.not_found} not found")
        if self.still_waiting:
            parts.append(f"{self.still_waiting} still waiting (no connection?)")
        return "; ".join(parts) or None


def retry_pending(
    pending: PendingLookups, books: BookRepository, settings: SettingsStore, lookup: LookupService
) -> RetryReport:
    """Found books are added at the default location; unknown ISBNs are dropped; failures stay pending."""
    defaults = settings.load()
    added = not_found = waiting = 0
    for isbn in pending.isbns():
        try:
            found = lookup.by_isbn(isbn)
        except ProviderError:
            waiting += 1
            continue
        if found is None:
            not_found += 1
        else:
            try:
                books.add(
                    found.to_draft(
                        defaults.default_location,
                        defaults.default_location_detail,
                        sub_location=defaults.default_sub_location,
                    )
                )
                added += 1
            except InvalidBook:
                not_found += 1
        pending.remove(isbn)
    return RetryReport(added, not_found, waiting)
