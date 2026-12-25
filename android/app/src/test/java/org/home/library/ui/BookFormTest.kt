package org.home.library.ui

import org.home.library.data.Book
import org.home.library.data.Location
import org.home.library.ui.edit.BookForm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BookFormTest {
    private val valid = BookForm(title = "Emma", authors = " Jane Austen ;; Someone ", isbn = "0-14-044913-2", year = "1815", pages = "474")

    @Test
    fun validFormHasNoErrorsAndBuildsDraft() {
        assertTrue(valid.errors().isEmpty())
        val draft = valid.toDraft()
        assertEquals(listOf("Jane Austen", "Someone"), draft.authors)
        assertEquals("9780140449136", draft.isbn13)
        assertEquals("0140449132", draft.isbn10)
        assertEquals(1815, draft.publishedYear)
        assertEquals(474, draft.pageCount)
    }

    @Test
    fun errorsPerField() {
        val errors = BookForm(title = " ", year = "18x", pages = "0", isbn = "123", upc = "070999602005", location = Location.LOANED).errors()
        assertEquals(setOf("title", "year", "pages", "isbn", "upc", "location"), errors.keys)
        assertEquals("Who is it loaned to?", errors["location"])
    }

    @Test
    fun detailIsDroppedForLocationsThatDoNotNeedIt() {
        assertNull(valid.copy(location = Location.WORK, locationDetail = "stale").toDraft().locationDetail)
        assertEquals("Bob", valid.copy(location = Location.LOANED, locationDetail = " Bob ").toDraft().locationDetail)
    }

    @Test
    fun applyToKeepsIdentityAndRoundTrips() {
        val book = Book(id = "x", title = "Old", location = Location.HOME, createdAt = 1, updatedAt = 2, updatedBy = "d", serverSeq = 9)
        val edited = valid.copy(location = Location.OTHER, locationDetail = "Attic").applyTo(book)
        assertEquals("x", edited.id)
        assertEquals(9L, edited.serverSeq)
        assertEquals("Emma", edited.title)
        assertEquals(Location.OTHER, edited.location)
        assertEquals("Attic", BookForm.from(edited).locationDetail)
        assertEquals("Jane Austen; Someone", BookForm.from(edited).authors)
    }
}
