"""Cover search flow (mirrors android ui/cover/CoverViewModel.kt). Network methods block."""

from dataclasses import dataclass

from ..data.book import BookDraft, BookSource
from ..data.settings import SettingsStore
from ..lookup.candidate import Candidate
from ..lookup.cover import CoverQuery, OcrLine, build_query
from ..lookup.service import LookupService, ProviderError


@dataclass(frozen=True)
class Capture:
    pass


@dataclass(frozen=True)
class Query:
    """Editable search text; ``no_text`` when OCR found nothing usable."""

    text: str
    no_text: bool = False


@dataclass(frozen=True)
class Results:
    query: CoverQuery
    candidates: tuple[Candidate, ...]


@dataclass(frozen=True)
class Editions:
    work: Candidate
    editions: tuple[Candidate, ...]


@dataclass(frozen=True)
class Failed:
    message: str
    query: CoverQuery


@dataclass(frozen=True)
class Found:
    draft: BookDraft


CoverState = Capture | Query | Results | Editions | Failed | Found


class CoverFlow:
    def __init__(self, settings: SettingsStore, lookup: LookupService):
        self._settings = settings
        self._lookup = lookup
        self.state: CoverState = Capture()
        self._last_results: Results | None = None
        self._query: CoverQuery | None = None

    @property
    def evidence(self) -> tuple[str, ...]:
        """Every usable line read from the cover so far."""
        return self._query.evidence if self._query else ()

    def on_ocr(self, lines: list[OcrLine]) -> CoverState:
        self._query = build_query(lines)
        self.state = Query(self._query.text) if self._query else Query("", no_text=True)
        return self.state

    def search(self, text: str) -> CoverState:
        """Searches with the cover evidence; an edited ``text`` is added to the evidence."""
        text = " ".join(text.split())
        if not text:
            return self.state
        if self._query is None:
            query = CoverQuery.typed(text)
        elif text == self._query.text:
            query = self._query
        else:
            query = self._query.edited(text)
        self._query = query
        try:
            self.state = self._last_results = Results(query, tuple(self._lookup.search_cover(query)))
        except ProviderError as err:
            self.state = Failed(str(err) or "Search failed", query)
        return self.state

    def choose(self, candidate: Candidate) -> CoverState:
        """A work leads to its editions; an edition is the answer."""
        if candidate.work_key is None:
            self.state = Found(self._draft(candidate))
            return self.state
        try:
            editions = self._lookup.editions(candidate)
        except ProviderError as err:
            query = self._last_results.query if self._last_results else CoverQuery.typed(candidate.title)
            self.state = Failed(str(err) or "Could not list editions", query)
            return self.state
        self.state = Editions(candidate, tuple(editions)) if editions else Found(self._draft(candidate))
        return self.state

    def enter_manually(self, query: CoverQuery) -> BookDraft:
        defaults = self._settings.load()
        draft = BookDraft(
            title=query.text,
            location=defaults.default_location,
            location_detail=defaults.default_location_detail,
            sub_location=defaults.default_sub_location,
            source=BookSource.MANUAL,
        )
        self.state = Found(draft)
        return draft

    def use_work(self, work: Candidate) -> BookDraft:
        """ "Not listed": start from the work's title and authors without an edition."""
        draft = self._draft(work)
        self.state = Found(draft)
        return draft

    def back(self) -> bool:
        s = self.state
        if isinstance(s, Editions) and self._last_results:
            self.state = self._last_results
        elif isinstance(s, (Results, Failed)):
            self.state = Query(s.query.text)
        elif isinstance(s, Query):
            self.state = Capture()
        else:
            return False
        return True

    def _draft(self, candidate: Candidate) -> BookDraft:
        defaults = self._settings.load()
        return candidate.to_draft(
            defaults.default_location, defaults.default_location_detail, sub_location=defaults.default_sub_location
        )
