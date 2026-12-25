package org.home.library.lookup

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.float
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.home.library.data.BookSource
import org.home.library.data.SpecFiles
import org.junit.Assert.assertEquals
import org.junit.Test

/** Runs the lookup vectors in `spec/test-vectors/`. */
class LookupVectorsTest {
    private fun fixture(path: String): JsonElement = Json.parseToJsonElement(SpecFiles.text("fixtures/$path"))

    private fun JsonObject.str(key: String) = get(key).clean()

    private fun candidate(e: JsonElement?): Candidate? {
        val o = e as? JsonObject ?: return null
        return Candidate(
            title = o.str("title")!!,
            subtitle = o.str("subtitle"),
            authors = o["authors"]!!.jsonArray.map { it.jsonPrimitive.content },
            publisher = o["publisher"]!!.jsonPrimitive.content,
            publishedYear = o["published_year"].intOrNull(),
            isbn13 = o.str("isbn13"),
            isbn10 = o.str("isbn10"),
            pageCount = o["page_count"].intOrNull(),
            coverUrl = o.str("cover_url"),
            source = BookSource.fromCode(o.str("source")!!)!!,
            workKey = o.str("work_key"),
        )
    }

    private fun candidates(e: JsonElement?) = e!!.jsonArray.map { candidate(it)!! }

    @Test
    fun barcode() {
        for (c in SpecFiles.cases("barcode")) {
            val symbology = when (c.str("format")) {
                "EAN_13" -> Symbology.EAN_13
                "UPC_A" -> Symbology.UPC_A
                else -> Symbology.OTHER
            }
            val expected = when (c.str("kind")) {
                "isbn" -> BarcodeResult.IsbnCode(c.str("isbn13")!!)
                "upc" -> BarcodeResult.UpcCode(c.str("upc")!!)
                "invalid" -> BarcodeResult.Invalid
                else -> BarcodeResult.NotABook
            }
            assertEquals(c.toString(), expected, Barcode.classify(symbology, c.str("raw")!!))
        }
    }

    @Test
    fun openLibrary() {
        for (c in SpecFiles.cases("lookup-openlibrary")) {
            val data = fixture(c.str("fixture")!!)
            val name = c.str("name")
            when (c.str("kind")) {
                "isbn" -> assertEquals(name, candidate(c["expected"]), OpenLibrary.parseIsbn(data, c.str("isbn13")!!))
                "search" -> assertEquals(name, candidates(c["expected"]), OpenLibrary.parseSearch(data))
                else -> {
                    val authors = c["work_authors"]!!.jsonArray.map { it.jsonPrimitive.content }
                    assertEquals(name, candidates(c["expected"]), OpenLibrary.parseEditions(data, authors))
                }
            }
        }
    }

    @Test
    fun googleBooks() {
        for (c in SpecFiles.cases("lookup-googlebooks")) {
            assertEquals(c.str("name"), candidates(c["expected"]), GoogleBooks.parseVolumes(fixture(c.str("fixture")!!)))
        }
    }

    @Test
    fun merge() {
        for (c in SpecFiles.cases("lookup-merge")) {
            assertEquals(c.str("name"), candidate(c["expected"]), LookupService.merge(candidate(c["primary"]), candidate(c["secondary"])))
        }
    }

    @Test
    fun coverQuery() {
        for (c in SpecFiles.cases("cover-query")) {
            val lines = c["lines"]!!.jsonArray.map {
                val o = it.jsonObject
                OcrLine(o["text"]!!.jsonPrimitive.content, o["height"]!!.jsonPrimitive.float, o["confidence"]?.jsonPrimitive?.floatOrNull)
            }
            var query = CoverSearch.buildQuery(lines)
            c.str("edited")?.let { edited -> query = query?.edited(edited) }
            val expected = c["expected"] as? JsonObject
            if (expected == null) {
                assertEquals(c.str("name"), null, query)
            } else {
                fun list(key: String) = expected[key]!!.jsonArray.map { it.jsonPrimitive.content }
                val q = query!!
                assertEquals(c.str("name"), listOf(expected.str("text"), list("parts"), list("evidence"), list("searches")), listOf(q.text, q.parts, q.evidence, q.searches))
            }
        }
    }

    @Test
    fun ranking() {
        for (c in SpecFiles.cases("ranking")) {
            val ids = c["candidates"]!!.jsonArray.map { it.jsonObject.str("id")!! }
            val list = c["candidates"]!!.jsonArray.map { candidate(it)!! }
            val evidence = c["evidence"]!!.jsonArray.map { it.jsonPrimitive.content }
            val ranked = CoverSearch.rank(CoverQuery("", emptyList(), evidence), list)
            val expected = c["expected"]!!.jsonArray.map { it.jsonPrimitive.content }
            assertEquals(c.str("name"), expected, ranked.map { r -> ids[list.indexOfFirst { it === r }] })
        }
    }
}
