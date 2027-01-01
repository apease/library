package org.home.library.ui.edit

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.home.library.data.Book
import org.home.library.data.BookDraft
import org.home.library.data.BookRepository
import org.home.library.data.SaveResult
import org.home.library.data.SettingsRepository

data class EditState(
    val loading: Boolean = true,
    val isNew: Boolean = true,
    val form: BookForm = BookForm(),
    val showErrors: Boolean = false,
    /** Non-empty when saving a new book found existing copies; the user must confirm. */
    val duplicates: List<Book> = emptyList(),
    val saveError: String? = null,
    val done: Boolean = false,
)

/**
 * Edits an existing book ([bookId]) or a new one started from [draft]. A new
 * book with neither starts empty at the default location from settings.
 */
class EditBookViewModel(
    private val books: BookRepository,
    private val settings: SettingsRepository,
    private val bookId: String?,
    private val draft: BookDraft?,
) : ViewModel() {
    private val _state = MutableStateFlow(EditState())
    val state: StateFlow<EditState> = _state.asStateFlow()
    private var original: Book? = null

    init {
        viewModelScope.launch {
            val form = when {
                bookId != null -> books.get(bookId)?.also { original = it }?.let(BookForm::from)
                draft != null -> BookForm.from(draft)
                else -> settings.settings.first().let {
                    BookForm(location = it.defaultLocation, locationDetail = it.defaultLocationDetail.orEmpty(), subLocation = it.defaultSubLocation)
                }
            }
            _state.value = if (form == null) EditState(loading = false, saveError = "This book no longer exists", done = true)
            else EditState(loading = false, isNew = bookId == null, form = form)
        }
    }

    fun update(transform: (BookForm) -> BookForm) = _state.update { it.copy(form = transform(it.form), saveError = null) }

    /** Validates and saves; a new book with existing copies first asks via [EditState.duplicates]. */
    fun save(confirmDuplicate: Boolean = false) {
        val current = _state.value
        if (current.form.errors().isNotEmpty()) {
            _state.update { it.copy(showErrors = true) }
            return
        }
        viewModelScope.launch {
            val existing = original
            val result = if (existing != null) {
                books.update(current.form.applyTo(existing))
            } else {
                val newDraft = current.form.toDraft()
                if (!confirmDuplicate) {
                    val dupes = books.findDuplicates(newDraft.isbn13, newDraft.upc)
                    if (dupes.isNotEmpty()) {
                        _state.update { it.copy(duplicates = dupes) }
                        return@launch
                    }
                }
                books.add(newDraft)
            }
            if (result is SaveResult.Saved) rememberLocation(existing, result.book)
            _state.update {
                when (result) {
                    is SaveResult.Saved -> it.copy(done = true, duplicates = emptyList())
                    is SaveResult.Invalid -> it.copy(saveError = result.reason.message(), duplicates = emptyList())
                }
            }
        }
    }

    /**
     * Makes the saved book's location the default for the next one: always for a new book, and for an
     * edited book when its location, detail or room changed.
     */
    private suspend fun rememberLocation(before: Book?, saved: Book) {
        val place = Triple(saved.location, saved.locationDetail, saved.subLocation)
        if (before == null || Triple(before.location, before.locationDetail, before.subLocation) != place) {
            settings.setDefaultLocation(saved.location, saved.locationDetail, saved.subLocation)
        }
    }

    fun dismissDuplicates() = _state.update { it.copy(duplicates = emptyList()) }

    fun delete() {
        val id = original?.id ?: return
        viewModelScope.launch {
            books.delete(id)
            _state.update { it.copy(done = true) }
        }
    }
}
