package org.home.library.sync

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.home.library.data.Book
import org.home.library.data.BookSource
import org.home.library.data.Location

/** Builds a Book from a vector record merged over [defaults], without validation (vectors include invalid rows). */
fun bookFrom(record: JsonObject, defaults: JsonObject, dirty: Boolean): Book {
    val r = JsonObject(defaults + record)
    fun str(k: String) = (r[k] as? JsonPrimitive)?.takeIf { it.isString }?.content
    return Book(
        id = str("id")!!,
        title = str("title")!!,
        authors = r["authors"]?.jsonArray?.map { it.jsonPrimitive.content } ?: emptyList(),
        publisher = str("publisher") ?: "",
        location = Location.fromCode(str("location")!!)!!,
        locationDetail = str("location_detail"),
        source = BookSource.fromCode(str("source") ?: "manual")!!,
        createdAt = r["created_at"]!!.jsonPrimitive.long,
        updatedAt = r["updated_at"]!!.jsonPrimitive.long,
        updatedBy = str("updated_by")!!,
        deleted = r["deleted"]?.jsonPrimitive?.boolean ?: false,
        dirty = dirty,
    )
}

fun merged(record: JsonElement, defaults: JsonObject) = JsonObject(defaults + (record as JsonObject))
