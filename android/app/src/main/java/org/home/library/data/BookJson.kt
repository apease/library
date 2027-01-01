package org.home.library.data

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/** Converts between [Book] and the wire format of sync-protocol section 5. */
object BookJson {
    fun toJson(book: Book, includeServerSeq: Boolean = false): JsonObject = buildJsonObject {
        put("id", book.id)
        put("title", book.title)
        put("subtitle", book.subtitle)
        put("authors", JsonArray(book.authors.map(::JsonPrimitive)))
        put("publisher", book.publisher)
        put("published_year", book.publishedYear)
        put("isbn13", book.isbn13)
        put("isbn10", book.isbn10)
        put("upc", book.upc)
        put("page_count", book.pageCount)
        put("cover_url", book.coverUrl)
        put("location", book.location.code)
        put("location_detail", book.locationDetail)
        put("sub_location", book.subLocation)
        put("notes", book.notes)
        put("source", book.source.code)
        put("created_at", book.createdAt)
        put("updated_at", book.updatedAt)
        put("updated_by", book.updatedBy)
        put("deleted", book.deleted)
        if (includeServerSeq) put("server_seq", book.serverSeq)
    }

    /**
     * Validates [json] and converts it to a [Book] with `dirty = false`.
     * Returns the rejection reason instead when [BookValidator] fails it.
     */
    fun fromJson(json: JsonObject): Either {
        BookValidator.validate(json)?.let { return Either.Invalid(it) }
        val book = Book(
            id = json.string("id")!!,
            title = json.string("title")!!,
            subtitle = json.string("subtitle"),
            authors = (json["authors"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull } ?: emptyList(),
            publisher = json.string("publisher") ?: "",
            publishedYear = json.primitive("published_year")?.intOrNull,
            isbn13 = json.string("isbn13"),
            isbn10 = json.string("isbn10"),
            upc = json.string("upc"),
            pageCount = json.primitive("page_count")?.intOrNull,
            coverUrl = json.string("cover_url"),
            location = Location.fromCode(json.string("location")!!)!!,
            locationDetail = json.string("location_detail"),
            subLocation = json.string("sub_location"),
            notes = json.string("notes"),
            source = json.string("source")?.let(BookSource::fromCode) ?: BookSource.MANUAL,
            createdAt = json.primitive("created_at")!!.longOrNull!!,
            updatedAt = json.primitive("updated_at")!!.longOrNull!!,
            updatedBy = json.string("updated_by") ?: "",
            deleted = json.primitive("deleted")?.booleanOrNull ?: false,
            serverSeq = json.primitive("server_seq")?.longOrNull ?: 0,
        )
        return Either.Valid(book)
    }

    sealed interface Either {
        data class Valid(val book: Book) : Either
        data class Invalid(val reason: RejectReason) : Either
    }
}

internal fun JsonObject.primitive(key: String): JsonPrimitive? = (get(key) as? JsonPrimitive)?.takeUnless { it is JsonNull }

internal fun JsonObject.string(key: String): String? = primitive(key)?.takeIf { it.isString }?.content
