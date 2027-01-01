package org.home.library.lookup

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import org.home.library.data.BookDraft
import org.home.library.data.BookSource
import org.home.library.data.Location

/** A possible match from a provider (docs/lookup.md section 1). A non-null [workKey] means "every edition of this work". */
data class Candidate(
    val title: String,
    val authors: List<String>,
    val source: BookSource,
    val subtitle: String? = null,
    val publisher: String = "",
    val publishedYear: Int? = null,
    val isbn13: String? = null,
    val isbn10: String? = null,
    val pageCount: Int? = null,
    val coverUrl: String? = null,
    val workKey: String? = null,
) {
    val isComplete: Boolean get() = title.isNotBlank() && authors.isNotEmpty() && publisher.isNotBlank()

    /** Fills this candidate's blank fields from [other]; [source] is kept. */
    fun filledFrom(other: Candidate) = copy(
        title = title.ifBlank { other.title },
        authors = authors.ifEmpty { other.authors },
        subtitle = subtitle ?: other.subtitle,
        publisher = publisher.ifBlank { other.publisher },
        publishedYear = publishedYear ?: other.publishedYear,
        isbn13 = isbn13 ?: other.isbn13,
        isbn10 = isbn10 ?: other.isbn10,
        pageCount = pageCount ?: other.pageCount,
        coverUrl = coverUrl ?: other.coverUrl,
        workKey = workKey ?: other.workKey,
    )

    fun toDraft(location: Location, locationDetail: String?, upc: String? = null, subLocation: String? = null) = BookDraft(
        title = title,
        subtitle = subtitle,
        authors = authors,
        publisher = publisher,
        publishedYear = publishedYear,
        isbn13 = isbn13,
        isbn10 = isbn10,
        upc = upc,
        pageCount = pageCount,
        coverUrl = coverUrl,
        location = location,
        locationDetail = locationDetail,
        subLocation = subLocation,
        source = source,
    )
}

private val yearPattern = Regex("(1[5-9]|20)\\d\\d")

internal fun JsonElement?.obj(): JsonObject? = this as? JsonObject

internal fun JsonElement?.list(): List<JsonElement> = (this as? JsonArray) ?: emptyList()

/** Trimmed string content, or null for non-strings and blanks. */
internal fun JsonElement?.clean(): String? =
    (this as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()?.ifEmpty { null }

internal fun JsonElement?.intOrNull(): Int? = (this as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull

internal fun JsonElement?.year(): Int? = clean()?.let { yearPattern.find(it)?.value?.toInt() }

internal fun JsonElement?.authors(): List<String> = list().mapNotNull { it.clean() }

internal fun String.httpsUrl(): String = if (startsWith("http://")) "https://" + removePrefix("http://") else this
