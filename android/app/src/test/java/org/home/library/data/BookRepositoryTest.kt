package org.home.library.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BookRepositoryTest {
    private lateinit var db: LibraryDatabase
    private lateinit var repo: BookRepository
    private var now = 1_000L

    private val algorithms = BookDraft(
        title = " Introduction to Algorithms ",
        authors = listOf("Thomas H. Cormen", " ", "Charles E. Leiserson"),
        publisher = "The MIT Press",
        isbn13 = "9780262033848",
        isbn10 = "0262033844",
        location = Location.HOME,
        source = BookSource.OPEN_LIBRARY,
    )

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, LibraryDatabase::class.java).allowMainThreadQueries().build()
        repo = BookRepository(db.bookDao(), { "phone-1" }, { now })
    }

    @After
    fun tearDown() = db.close()

    private suspend fun addOk(draft: BookDraft): Book = (repo.add(draft) as SaveResult.Saved).book

    @Test
    fun addStampsAndNormalisesFields() = runTest {
        val book = addOk(algorithms)
        assertEquals("Introduction to Algorithms", book.title)
        assertEquals(listOf("Thomas H. Cormen", "Charles E. Leiserson"), book.authors)
        assertEquals(1_000L, book.createdAt)
        assertEquals(1_000L, book.updatedAt)
        assertEquals("phone-1", book.updatedBy)
        assertTrue(book.dirty)
        assertEquals(book, repo.get(book.id))
    }

    @Test
    fun loanedWithoutDetailIsRejected() = runTest {
        val result = repo.add(algorithms.copy(location = Location.LOANED, locationDetail = "  "))
        assertEquals(SaveResult.Invalid(RejectReason.MISSING_LOCATION_DETAIL), result)
        assertTrue(repo.observe().first().isEmpty())
    }

    @Test
    fun loanedWithDetailIsSaved() = runTest {
        val book = addOk(algorithms.copy(location = Location.LOANED, locationDetail = "Alice"))
        assertEquals("Alice", book.locationDetail)
    }

    @Test
    fun badIsbnIsRejected() = runTest {
        assertEquals(SaveResult.Invalid(RejectReason.INVALID_ISBN), repo.add(algorithms.copy(isbn13 = "9780262033849")))
    }

    @Test
    fun updateNeverMovesTimestampBackwards() = runTest {
        val book = addOk(algorithms)
        now = 500L
        val edited = (repo.update(book.copy(location = Location.RANCH, dirty = false, createdAt = 0)) as SaveResult.Saved).book
        assertEquals(1_001L, edited.updatedAt)
        assertEquals(1_000L, edited.createdAt)
        assertEquals(Location.RANCH, edited.location)
        assertTrue(edited.dirty)
    }

    @Test
    fun updateOfUnknownBookFails() = runTest {
        val ghost = Book(id = "00000000-0000-4000-8000-000000000099", title = "X", location = Location.HOME, createdAt = 1, updatedAt = 1, updatedBy = "x")
        assertEquals(SaveResult.Invalid(RejectReason.INVALID_ID), repo.update(ghost))
    }

    @Test
    fun deleteLeavesDirtyTombstone() = runTest {
        val book = addOk(algorithms)
        now = 2_000L
        assertTrue(repo.delete(book.id))
        assertNull(repo.get(book.id))
        assertTrue(repo.observe().first().isEmpty())
        val tombstone = repo.dirty().single()
        assertTrue(tombstone.deleted)
        assertEquals(2_000L, tombstone.updatedAt)
        assertFalse(repo.delete("00000000-0000-4000-8000-000000000099"))
    }

    @Test
    fun searchAndFilter() = runTest {
        addOk(algorithms)
        addOk(BookDraft(title = "Crime and Punishment", authors = listOf("Fyodor Dostoevsky"), publisher = "Penguin", location = Location.WORK))
        addOk(BookDraft(title = "Ranch Handbook", location = Location.RANCH))
        assertEquals(listOf("Crime and Punishment", "Introduction to Algorithms", "Ranch Handbook"), repo.observe().first().map { it.title })
        assertEquals(listOf("Crime and Punishment"), repo.observe("dostoevsky").first().map { it.title })
        assertEquals(listOf("Introduction to Algorithms"), repo.observe("mit press").first().map { it.title })
        assertEquals(listOf("Introduction to Algorithms"), repo.observe("026203384").first().map { it.title })
        assertEquals(listOf("Ranch Handbook"), repo.observe(location = Location.RANCH).first().map { it.title })
        assertTrue(repo.observe("penguin", Location.HOME).first().isEmpty())
    }

    @Test
    fun duplicatesByIsbnOrUpc() = runTest {
        val book = addOk(algorithms)
        addOk(BookDraft(title = "Paperback", upc = "070999602004", location = Location.HOME))
        assertEquals(listOf(book.id), repo.findDuplicates("9780262033848", null).map { it.id })
        assertEquals(listOf("Paperback"), repo.findDuplicates(null, "070999602004").map { it.title })
        assertTrue(repo.findDuplicates(null, null).isEmpty())
        repo.delete(book.id)
        assertTrue(repo.findDuplicates("9780262033848", null).isEmpty())
    }
}
