package org.home.library.data

import kotlinx.coroutines.flow.Flow
import java.util.UUID

/** Outcome of a local save. */
sealed interface SaveResult {
    data class Saved(val book: Book) : SaveResult
    data class Invalid(val reason: RejectReason) : SaveResult
}

/**
 * Local book store. Every local write stamps `updated_at`/`updated_by` and
 * marks the row dirty for sync. `updated_at` never goes backwards for a row,
 * so a local edit always supersedes the version it was made from even if the
 * device clock was set back.
 */
class BookRepository(
    private val dao: BookDao,
    private val deviceId: suspend () -> String,
    private val clock: () -> Long = System::currentTimeMillis,
    private val onLocalChange: () -> Unit = {},
) {
    fun observe(query: String = "", location: Location? = null): Flow<List<Book>> =
        dao.observe(query.trim(), location)

    suspend fun get(id: String): Book? = dao.get(id)?.takeUnless { it.deleted }

    /** Non-deleted books with the same ISBN-13 or UPC, for duplicate warnings. */
    suspend fun findDuplicates(isbn13: String?, upc: String?): List<Book> =
        if (isbn13 == null && upc == null) emptyList() else dao.findByIdentifier(isbn13, upc)

    /** Adds a new book; [id] keeps an id from an imported file. */
    suspend fun add(draft: BookDraft, id: String? = null): SaveResult {
        val now = clock()
        val book = Book(
            id = id ?: UUID.randomUUID().toString(),
            title = draft.title.trim(),
            subtitle = draft.subtitle?.trim()?.ifEmpty { null },
            authors = draft.authors.map(String::trim).filter(String::isNotEmpty),
            publisher = draft.publisher.trim(),
            publishedYear = draft.publishedYear,
            isbn13 = draft.isbn13,
            isbn10 = draft.isbn10,
            upc = draft.upc,
            pageCount = draft.pageCount,
            coverUrl = draft.coverUrl,
            location = draft.location,
            locationDetail = draft.locationDetail?.trim()?.ifEmpty { null },
            subLocation = draft.subLocation,
            notes = draft.notes?.trim()?.ifEmpty { null },
            source = draft.source,
            createdAt = now,
            updatedAt = now,
            updatedBy = deviceId(),
            dirty = true,
        )
        return save(book)
    }

    /**
     * Saves user edits to an existing book. Identity, creation and sync fields of [edited] are ignored.
     * [undelete] also brings back a deleted book (used when an imported row names it).
     */
    suspend fun update(edited: Book, undelete: Boolean = false): SaveResult {
        val current = dao.get(edited.id) ?: return SaveResult.Invalid(RejectReason.INVALID_ID)
        return save(
            edited.copy(
                createdAt = current.createdAt,
                updatedAt = nextTimestamp(current),
                updatedBy = deviceId(),
                deleted = current.deleted && !undelete,
                dirty = true,
                serverSeq = current.serverSeq,
            ),
        )
    }

    /** Marks a book deleted. Returns false when no such book exists. */
    suspend fun delete(id: String): Boolean {
        val current = dao.get(id) ?: return false
        dao.upsert(current.copy(updatedAt = nextTimestamp(current), updatedBy = deviceId(), deleted = true, dirty = true))
        onLocalChange()
        return true
    }

    /** Every book, including deleted ones, for import matching. */
    suspend fun getIncludingDeleted(id: String): Book? = dao.get(id)

    /**
     * Stores a backed-up version unless the library already has it or a newer one, marking it for sync.
     * Returns "added", "updated" or "unchanged" (docs/exchange.md section 1).
     */
    suspend fun importVersion(book: Book): String {
        val current = dao.get(book.id)
        val outcome = when {
            current == null -> "added"
            book.compareVersion(current) > 0 -> "updated"
            else -> return "unchanged"
        }
        dao.upsert(book.copy(dirty = true, serverSeq = current?.serverSeq ?: 0))
        onLocalChange()
        return outcome
    }

    /** Rows with local changes the sync server has not acknowledged. */
    suspend fun dirty(): List<Book> = dao.dirty()

    private suspend fun save(book: Book): SaveResult {
        BookValidator.validate(book)?.let { return SaveResult.Invalid(it) }
        dao.upsert(book)
        onLocalChange()
        return SaveResult.Saved(book)
    }

    private fun nextTimestamp(current: Book): Long = maxOf(clock(), current.updatedAt + 1)
}
