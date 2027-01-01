package org.home.library.ui.cover

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.home.library.data.BookDraft
import org.home.library.data.BookSource
import org.home.library.data.SettingsRepository
import org.home.library.lookup.Candidate
import org.home.library.lookup.CoverQuery
import org.home.library.lookup.CoverSearch
import org.home.library.lookup.LookupService
import org.home.library.lookup.OcrLine
import org.home.library.lookup.ProviderException

sealed interface CoverState {
    data object Camera : CoverState
    data object Reading : CoverState

    /** Editable search text; [noText] when OCR found nothing usable. [evidence] is everything read from the cover. */
    data class Query(val text: String, val evidence: List<String> = emptyList(), val noText: Boolean = false) : CoverState
    data class Searching(val query: CoverQuery) : CoverState
    data class Results(val query: CoverQuery, val candidates: List<Candidate>) : CoverState
    data class LoadingEditions(val work: Candidate) : CoverState
    data class Editions(val work: Candidate, val editions: List<Candidate>) : CoverState
    data class Failed(val message: String, val query: CoverQuery) : CoverState
    data class Found(val draft: BookDraft) : CoverState
}

class CoverViewModel(
    private val settings: SettingsRepository,
    private val lookup: suspend () -> LookupService,
) : ViewModel() {
    private val _state = MutableStateFlow<CoverState>(CoverState.Camera)
    val state: StateFlow<CoverState> = _state.asStateFlow()
    private var lastResults: CoverState.Results? = null
    private var query: CoverQuery? = null

    fun onReading() {
        _state.value = CoverState.Reading
    }

    fun onOcr(lines: List<OcrLine>) {
        query = CoverSearch.buildQuery(lines)
        _state.value = query?.let { CoverState.Query(it.text, it.evidence) } ?: CoverState.Query("", noText = true)
    }

    fun onOcrFailed() {
        query = null
        _state.value = CoverState.Query("", noText = true)
    }

    /** Searches with the cover evidence; an edited [text] is added to the evidence. */
    fun search(text: String) {
        val trimmed = text.trim().replace(Regex("\\s+"), " ")
        if (trimmed.isEmpty()) return
        val current = query
        val query = when {
            current == null -> CoverQuery.typed(trimmed)
            current.text == trimmed -> current
            else -> current.edited(trimmed)
        }
        this.query = query
        _state.value = CoverState.Searching(query)
        viewModelScope.launch {
            _state.value = try {
                CoverState.Results(query, lookup().searchCover(query)).also { lastResults = it }
            } catch (e: ProviderException) {
                CoverState.Failed(e.message ?: "Search failed", query)
            }
        }
    }

    /** A work leads to its editions; an edition is the answer. */
    fun choose(candidate: Candidate) {
        if (candidate.workKey == null) {
            finish(candidate)
            return
        }
        _state.value = CoverState.LoadingEditions(candidate)
        viewModelScope.launch {
            _state.value = try {
                val editions = lookup().editions(candidate)
                if (editions.isEmpty()) {
                    finishNow(candidate)
                } else {
                    CoverState.Editions(candidate, editions)
                }
            } catch (e: ProviderException) {
                CoverState.Failed(e.message ?: "Could not list editions", lastResults?.query ?: CoverQuery.typed(candidate.title))
            }
        }
    }

    /** "None of these": start a manual entry from the search terms. */
    fun enterManually(query: CoverQuery) {
        viewModelScope.launch {
            val defaults = settings.settings.first()
            _state.value = CoverState.Found(
                BookDraft(
                    title = query.text,
                    location = defaults.defaultLocation,
                    locationDetail = defaults.defaultLocationDetail,
                    subLocation = defaults.defaultSubLocation,
                    source = BookSource.MANUAL,
                ),
            )
        }
    }

    /** "Not listed": start from the work's title and authors without an edition. */
    fun useWork(work: Candidate) = finish(work)

    fun back(): Boolean {
        val s = _state.value
        _state.value = when (s) {
            is CoverState.Editions, is CoverState.LoadingEditions -> lastResults ?: return false
            is CoverState.Results -> CoverState.Query(s.query.text, s.query.evidence)
            is CoverState.Failed -> CoverState.Query(s.query.text, s.query.evidence)
            is CoverState.Query -> CoverState.Camera
            else -> return false
        }
        return true
    }

    private fun finish(candidate: Candidate) {
        viewModelScope.launch { _state.value = finishNow(candidate) }
    }

    private suspend fun finishNow(candidate: Candidate): CoverState.Found {
        val defaults = settings.settings.first()
        return CoverState.Found(candidate.toDraft(defaults.defaultLocation, defaults.defaultLocationDetail, subLocation = defaults.defaultSubLocation))
    }
}
