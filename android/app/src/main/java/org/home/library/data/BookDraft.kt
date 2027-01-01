package org.home.library.data

/** The user- or lookup-supplied fields of a book, before it gets an id and timestamps. */
data class BookDraft(
    val title: String,
    val subtitle: String? = null,
    val authors: List<String> = emptyList(),
    val publisher: String = "",
    val publishedYear: Int? = null,
    val isbn13: String? = null,
    val isbn10: String? = null,
    val upc: String? = null,
    val pageCount: Int? = null,
    val coverUrl: String? = null,
    val location: Location,
    val locationDetail: String? = null,
    val subLocation: String? = null,
    val notes: String? = null,
    val source: BookSource = BookSource.MANUAL,
)
