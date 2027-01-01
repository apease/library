package org.home.library.data

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.longOrNull

/** Rejection reasons from sync-protocol section 7, in the order they are checked. */
enum class RejectReason(val code: String) {
    INVALID_ID("invalid_id"),
    MISSING_TITLE("missing_title"),
    INVALID_LOCATION("invalid_location"),
    MISSING_LOCATION_DETAIL("missing_location_detail"),
    INVALID_SUB_LOCATION("invalid_sub_location"),
    INVALID_ISBN("invalid_isbn"),
    INVALID_UPC("invalid_upc"),
    INVALID_TIMESTAMP("invalid_timestamp"),
}

/** Record validation shared by local saves and incoming sync changes. */
object BookValidator {
    private val uuid = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")

    /** Returns the first failing reason for a wire-format record, or null when it is valid. */
    fun validate(json: JsonObject): RejectReason? {
        val id = json.string("id")
        if (id == null || !uuid.matches(id)) return RejectReason.INVALID_ID
        if (json.string("title").isNullOrBlank()) return RejectReason.MISSING_TITLE
        val location = json.string("location")?.let(Location::fromCode) ?: return RejectReason.INVALID_LOCATION
        if (!location.isValidDetail(json.string("location_detail"))) return RejectReason.MISSING_LOCATION_DETAIL
        val sub = json.primitive("sub_location")
        if (sub != null && !(sub.isString && location.isValidSubLocation(sub.content))) return RejectReason.INVALID_SUB_LOCATION
        val isbn13 = json.string("isbn13")
        val isbn10 = json.string("isbn10")
        if ((isbn13 != null && !Isbn.isValidIsbn13(isbn13)) || (isbn10 != null && !Isbn.isValidIsbn10(isbn10))) {
            return RejectReason.INVALID_ISBN
        }
        val upc = json.string("upc")
        if (upc != null && !Isbn.isValidUpcA(upc)) return RejectReason.INVALID_UPC
        for (key in listOf("created_at", "updated_at")) {
            val p = json.primitive(key)
            val value = if (p == null || p.isString) null else p.longOrNull
            if (value == null || value < 0) return RejectReason.INVALID_TIMESTAMP
        }
        return null
    }

    fun validate(book: Book): RejectReason? = validate(BookJson.toJson(book))
}
