package org.home.library.lookup

import kotlinx.serialization.json.JsonElement
import org.home.library.data.BookSource
import org.home.library.data.Isbn

/** Google Books URLs and response parsing (docs/lookup.md section 5). Used only with an API key. */
object GoogleBooks {
    private const val VOLUMES = "https://www.googleapis.com/books/v1/volumes"

    fun isbnUrl(isbn13: String, key: String) = "$VOLUMES?" + formEncode(listOf("q" to "isbn:$isbn13", "key" to key))

    fun searchUrl(title: String, author: String?, key: String): String {
        val q = "intitle:$title" + if (author.isNullOrBlank()) "" else " inauthor:$author"
        return "$VOLUMES?" + formEncode(listOf("q" to q, "maxResults" to "10", "key" to key))
    }

    fun parseVolumes(data: JsonElement): List<Candidate> = data.obj()?.get("items").list().mapNotNull { item ->
        val info = item.obj()?.get("volumeInfo").obj() ?: return@mapNotNull null
        val title = info["title"].clean() ?: return@mapNotNull null
        var raw13: String? = null
        var raw10: String? = null
        for (ident in info["industryIdentifiers"].list()) {
            val o = ident.obj() ?: continue
            val value = o["identifier"].clean()?.uppercase() ?: continue
            when (o["type"].clean()) {
                "ISBN_13" -> if (raw13 == null && Isbn.isValidIsbn13(value)) raw13 = value
                "ISBN_10" -> if (raw10 == null && Isbn.isValidIsbn10(value)) raw10 = value
            }
        }
        val number = Isbn.normalize(raw13 ?: raw10 ?: "")
        Candidate(
            title = title,
            subtitle = info["subtitle"].clean(),
            authors = info["authors"].authors(),
            publisher = info["publisher"].clean() ?: "",
            publishedYear = info["publishedDate"].year(),
            isbn13 = number?.isbn13,
            isbn10 = raw10 ?: number?.isbn10,
            pageCount = info["pageCount"].intOrNull(),
            coverUrl = info["imageLinks"].obj()?.get("thumbnail").clean()?.httpsUrl(),
            source = BookSource.GOOGLE_BOOKS,
        )
    }
}
