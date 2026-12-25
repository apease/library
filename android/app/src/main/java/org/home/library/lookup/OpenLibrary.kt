package org.home.library.lookup

import kotlinx.serialization.json.JsonElement
import org.home.library.data.BookSource
import org.home.library.data.Isbn

/** Open Library URLs and response parsing (docs/lookup.md section 4). */
object OpenLibrary {
    const val BASE = "https://openlibrary.org"
    private const val COVER = "https://covers.openlibrary.org/b/id/%d-M.jpg"

    fun isbnUrl(isbn13: String) = "$BASE/api/books?bibkeys=ISBN:$isbn13&format=json&jscmd=data"

    fun searchUrl(title: String, author: String?): String {
        val params = buildList {
            add("title" to title)
            if (!author.isNullOrBlank()) add("author" to author)
            add("limit" to "10")
            add("fields" to "key,title,subtitle,author_name,first_publish_year,cover_i")
        }
        return "$BASE/search.json?" + formEncode(params)
    }

    fun editionsUrl(workKey: String) = "$BASE/works/$workKey/editions.json?limit=50"

    fun parseIsbn(data: JsonElement, isbn13: String): Candidate? {
        val record = data.obj()?.get("ISBN:$isbn13").obj() ?: return null
        val title = record["title"].clean() ?: return null
        val number = Isbn.normalize(isbn13)
        return Candidate(
            title = title,
            subtitle = record["subtitle"].clean(),
            authors = record["authors"].list().mapNotNull { it.obj()?.get("name").clean() },
            publisher = record["publishers"].list().firstOrNull().obj()?.get("name").clean() ?: "",
            publishedYear = record["publish_date"].year(),
            isbn13 = number?.isbn13,
            isbn10 = number?.isbn10,
            pageCount = record["number_of_pages"].intOrNull(),
            coverUrl = record["cover"].obj()?.get("medium").clean()?.httpsUrl(),
            source = BookSource.OPEN_LIBRARY,
        )
    }

    fun parseSearch(data: JsonElement): List<Candidate> = data.obj()?.get("docs").list().mapNotNull { element ->
        val doc = element.obj() ?: return@mapNotNull null
        val title = doc["title"].clean() ?: return@mapNotNull null
        Candidate(
            title = title,
            subtitle = doc["subtitle"].clean(),
            authors = doc["author_name"].authors(),
            publishedYear = doc["first_publish_year"].intOrNull(),
            coverUrl = coverUrl(doc["cover_i"].intOrNull()),
            workKey = doc["key"].clean()?.removePrefix("/works/"),
            source = BookSource.OPEN_LIBRARY,
        )
    }

    fun parseEditions(data: JsonElement, workAuthors: List<String>): List<Candidate> {
        val seen = mutableSetOf<String>()
        return data.obj()?.get("entries").list().mapNotNull { element ->
            val entry = element.obj() ?: return@mapNotNull null
            val title = entry["title"].clean() ?: return@mapNotNull null
            val raw13 = entry["isbn_13"].list().mapNotNull { it.clean()?.uppercase() }.firstOrNull(Isbn::isValidIsbn13)
            val raw10 = entry["isbn_10"].list().mapNotNull { it.clean()?.uppercase() }.firstOrNull(Isbn::isValidIsbn10)
            val number = Isbn.normalize(raw13 ?: raw10 ?: "")
            if (number != null && !seen.add(number.isbn13)) return@mapNotNull null
            Candidate(
                title = title,
                subtitle = entry["subtitle"].clean(),
                authors = workAuthors,
                publisher = entry["publishers"].list().firstOrNull().clean() ?: "",
                publishedYear = entry["publish_date"].year(),
                isbn13 = number?.isbn13,
                isbn10 = raw10 ?: number?.isbn10,
                pageCount = entry["number_of_pages"].intOrNull(),
                coverUrl = coverUrl(entry["covers"].list().firstOrNull().intOrNull()),
                source = BookSource.OPEN_LIBRARY,
            )
        }
    }

    private fun coverUrl(id: Int?): String? = id?.takeIf { it > 0 }?.let { COVER.format(it) }
}
