package org.home.library.ui.edit

import org.home.library.data.Book
import org.home.library.data.BookDraft
import org.home.library.data.BookSource
import org.home.library.data.Isbn
import org.home.library.data.Location
import org.home.library.data.RejectReason

/** Editable text state of a book. Authors are entered separated by semicolons. */
data class BookForm(
    val title: String = "",
    val subtitle: String = "",
    val authors: String = "",
    val publisher: String = "",
    val year: String = "",
    val isbn: String = "",
    val upc: String = "",
    val pages: String = "",
    val notes: String = "",
    val location: Location = Location.HOME,
    val locationDetail: String = "",
    val subLocation: String? = null,
    val coverUrl: String? = null,
    val source: BookSource = BookSource.MANUAL,
) {
    /** Field-level problems, keyed by field name; empty when the form can be saved. */
    fun errors(): Map<String, String> = buildMap {
        if (title.isBlank()) put("title", "A title is required")
        if (year.isNotBlank() && year.trim().toIntOrNull()?.takeIf { it in 1..2999 } == null) put("year", "Enter a year such as 1999")
        if (pages.isNotBlank() && pages.trim().toIntOrNull()?.takeIf { it > 0 } == null) put("pages", "Enter a whole number")
        if (isbn.isNotBlank() && Isbn.normalize(isbn) == null) put("isbn", "Not a valid ISBN-10 or ISBN-13")
        if (upc.isNotBlank() && !Isbn.isValidUpcA(upc.trim())) put("upc", "Not a valid 12-digit UPC")
        if (!location.isValidDetail(locationDetail)) put("location", detailPrompt(location))
    }

    fun toDraft(): BookDraft {
        val number = isbn.takeIf { it.isNotBlank() }?.let(Isbn::normalize)
        return BookDraft(
            title = title.trim(),
            subtitle = subtitle.trim().ifEmpty { null },
            authors = authors.split(';').map(String::trim).filter(String::isNotEmpty),
            publisher = publisher.trim(),
            publishedYear = year.trim().toIntOrNull(),
            isbn13 = number?.isbn13,
            isbn10 = number?.isbn10,
            upc = upc.trim().ifEmpty { null },
            pageCount = pages.trim().toIntOrNull(),
            coverUrl = coverUrl,
            location = location,
            locationDetail = locationDetail.trim().ifEmpty { null }.takeIf { location.requiresDetail },
            subLocation = subLocation?.takeIf { it in location.subLocations },
            notes = notes.trim().ifEmpty { null },
            source = source,
        )
    }

    /** [book] with this form's user-editable fields applied. */
    fun applyTo(book: Book): Book {
        val d = toDraft()
        return book.copy(
            title = d.title, subtitle = d.subtitle, authors = d.authors, publisher = d.publisher,
            publishedYear = d.publishedYear, isbn13 = d.isbn13, isbn10 = d.isbn10, upc = d.upc,
            pageCount = d.pageCount, location = d.location, locationDetail = d.locationDetail,
            subLocation = d.subLocation, notes = d.notes,
        )
    }

    companion object {
        fun from(draft: BookDraft) = BookForm(
            title = draft.title,
            subtitle = draft.subtitle.orEmpty(),
            authors = draft.authors.joinToString("; "),
            publisher = draft.publisher,
            year = draft.publishedYear?.toString().orEmpty(),
            isbn = draft.isbn13 ?: draft.isbn10.orEmpty(),
            upc = draft.upc.orEmpty(),
            pages = draft.pageCount?.toString().orEmpty(),
            notes = draft.notes.orEmpty(),
            location = draft.location,
            locationDetail = draft.locationDetail.orEmpty(),
            subLocation = draft.subLocation,
            coverUrl = draft.coverUrl,
            source = draft.source,
        )

        fun from(book: Book) = from(
            BookDraft(
                title = book.title, subtitle = book.subtitle, authors = book.authors, publisher = book.publisher,
                publishedYear = book.publishedYear, isbn13 = book.isbn13, isbn10 = book.isbn10, upc = book.upc,
                pageCount = book.pageCount, coverUrl = book.coverUrl, location = book.location,
                locationDetail = book.locationDetail, subLocation = book.subLocation, notes = book.notes, source = book.source,
            ),
        )
    }
}

/** The question asked when a location needs more information. */
fun detailPrompt(location: Location): String = when (location) {
    Location.LOANED -> "Who is it loaned to?"
    Location.OTHER -> "Where is it?"
    else -> ""
}

fun RejectReason.message(): String = when (this) {
    RejectReason.INVALID_ID -> "This book no longer exists"
    RejectReason.MISSING_TITLE -> "A title is required"
    RejectReason.INVALID_LOCATION -> "Choose a location"
    RejectReason.MISSING_LOCATION_DETAIL -> "Say who has it or where it is"
    RejectReason.INVALID_SUB_LOCATION -> "That room does not belong to this location"
    RejectReason.INVALID_ISBN -> "Not a valid ISBN"
    RejectReason.INVALID_UPC -> "Not a valid UPC"
    RejectReason.INVALID_TIMESTAMP -> "The device clock looks wrong"
}
