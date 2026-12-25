package org.home.library.data

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Test

/** Runs the platform-neutral cases in `spec/test-vectors/`. */
class SharedVectorsTest {
    @Test
    fun isbn() {
        for (c in SpecFiles.cases("isbn")) {
            val input = c.string("input")!!
            val expected = if (c["valid"]!!.jsonPrimitive.boolean) IsbnNumber(c.string("isbn13")!!, c.string("isbn10")) else null
            assertEquals("input '$input'", expected, Isbn.normalize(input))
        }
    }

    @Test
    fun merge() {
        for (c in SpecFiles.cases("merge")) {
            val a = c.obj("a")
            val b = c.obj("b")
            val cmp = compareVersions(
                a["updated_at"]!!.jsonPrimitive.long, a.string("updated_by")!!,
                b["updated_at"]!!.jsonPrimitive.long, b.string("updated_by")!!,
            )
            val winner = when {
                cmp > 0 -> "a"
                cmp < 0 -> "b"
                else -> "equal"
            }
            assertEquals(c.string("name"), c.string("winner"), winner)
        }
    }

    @Test
    fun validation() {
        val vectors = SpecFiles.vectors("validation")
        val base = vectors.obj("base")
        for (c in SpecFiles.cases("validation")) {
            val record = base.toMutableMap()
            for ((k, v) in c.obj("patch")) {
                if (v is JsonPrimitive && v.isString && v.content == "\$remove") record.remove(k) else record[k] = v
            }
            val expected = if (c["valid"]!!.jsonPrimitive.boolean) null else c.string("reason")
            val json = JsonObject(record)
            assertEquals(c.string("name"), expected, BookValidator.validate(json)?.code)
            val decoded = BookJson.fromJson(json)
            if (expected == null) {
                val book = (decoded as BookJson.Either.Valid).book
                assertEquals(c.string("name"), json.filterValues { it != JsonNull }, BookJson.toJson(book).filterValues { it != JsonNull })
            } else {
                assertEquals(c.string("name"), expected, (decoded as BookJson.Either.Invalid).reason.code)
            }
        }
    }
}
