package org.home.library.ui.list

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.home.library.data.Book
import org.home.library.data.BookRepository
import org.home.library.data.Location
import org.home.library.data.PendingLookups
import org.home.library.data.SaveResult
import org.home.library.data.SettingsRepository
import org.home.library.lookup.LookupService
import org.home.library.lookup.ProviderException

data class BookListState(
    val query: String = "",
    val location: Location? = null,
    val books: List<Book> = emptyList(),
    val pendingCount: Int = 0,
    val retrying: Boolean = false,
    val message: String? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
class BookListViewModel(
    private val books: BookRepository,
    private val settings: SettingsRepository,
    private val pending: PendingLookups,
    private val lookup: suspend () -> LookupService,
) : ViewModel() {
    private val query = MutableStateFlow("")
    private val location = MutableStateFlow<Location?>(null)
    private val retrying = MutableStateFlow(false)
    private val message = MutableStateFlow<String?>(null)

    private val listed = combine(query, location, ::Pair).flatMapLatest { (q, loc) -> books.observe(q, loc) }

    val state: StateFlow<BookListState> = combine(
        combine(query, location, ::Pair), listed, pending.isbns, retrying, message,
    ) { (q, loc), list, isbns, busy, msg ->
        BookListState(q, loc, list, isbns.size, busy, msg)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BookListState())

    fun setQuery(value: String) {
        query.value = value
    }

    fun setLocationFilter(value: Location?) {
        location.value = value
    }

    fun messageShown() {
        message.value = null
    }

    /**
     * Looks up every pending ISBN. Found books are added at the default
     * location; ISBNs no provider knows are dropped; network failures stay pending.
     */
    fun retryPending() {
        if (retrying.value) return
        viewModelScope.launch {
            retrying.value = true
            var added = 0
            var unknown = 0
            var failed = 0
            val defaults = settings.settings.first()
            val service = lookup()
            for (isbn in pending.isbns.first()) {
                try {
                    val found = service.byIsbn(isbn)
                    if (found == null) {
                        unknown++
                    } else if (books.add(found.toDraft(defaults.defaultLocation, defaults.defaultLocationDetail, subLocation = defaults.defaultSubLocation)) is SaveResult.Saved) {
                        added++
                    } else {
                        unknown++
                    }
                    pending.remove(isbn)
                } catch (e: ProviderException) {
                    failed++
                }
            }
            retrying.value = false
            message.value = buildList {
                if (added > 0) add("Added $added book${if (added == 1) "" else "s"}")
                if (unknown > 0) add("$unknown not found")
                if (failed > 0) add("$failed still waiting (no connection?)")
            }.joinToString("; ").ifEmpty { null }
        }
    }
}
