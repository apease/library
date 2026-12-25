package org.home.library.data

/** Where a book's metadata came from. [code] is the stored and synced value. */
enum class BookSource(val code: String) {
    OPEN_LIBRARY("openlibrary"),
    GOOGLE_BOOKS("googlebooks"),
    MANUAL("manual");

    companion object {
        fun fromCode(code: String): BookSource? = entries.firstOrNull { it.code == code }
    }
}
