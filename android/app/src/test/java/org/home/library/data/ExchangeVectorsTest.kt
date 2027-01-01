package org.home.library.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Runs spec/test-vectors/exchange.json (docs/exchange.md). */
@RunWith(RobolectricTestRunner::class)
class ExchangeVectorsTest {
    private val v = SpecFiles.vectors("exchange")
    private val defaults = v.obj("defaults")
    private val now = v["now"]!!.jsonPrimitive.long
    private val deviceId = v.string("device_id")!!

    private suspend fun library(): Pair<LibraryDatabase, BookRepository> {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), LibraryDatabase::class.java)
            .allowMainThreadQueries().setQueryExecutor { it.run() }.setTransactionExecutor { it.run() }.build()
        for (record in v.arr("library")) {
            val book = (BookJson.fromJson(JsonObject(defaults + record.jsonObject)) as BookJson.Either.Valid).book
            db.bookDao().upsert(book)
        }
        return db to BookRepository(db.bookDao(), { deviceId }, { now })
    }

    private suspend fun checkAfter(repo: BookRepository, expected: List<JsonObject>, name: String) {
        val books = repo.observe().first()
        assertEquals(name, expected.map { it.string("title") }, books.map { it.title })
        for ((book, want) in books.zip(expected)) {
            val wire = BookJson.toJson(book)
            for ((key, value) in want) {
                assertEquals("$name: ${book.title}.$key", value, wire[key] ?: JsonNull)
            }
        }
    }

    private fun counts(r: ImportReport) = listOf(r.added, r.updated, r.unchanged)

    private fun expectedCounts(e: JsonObject) = listOf("added", "updated", "unchanged").map { e[it]!!.jsonPrimitive.intOrNull }

    @Test
    fun exportCsvIsByteExact() = runTest {
        val (db, repo) = library()
        assertEquals(v.obj("export").string("csv"), Exchange.exportCsv(repo.observe().first()))
        db.close()
    }

    @Test
    fun exportJson() = runTest {
        val (db, repo) = library()
        val data = Json.parseToJsonElement(Exchange.exportJson(repo.observe().first(), now)).jsonObject
        assertEquals("home-library", data.string("format"))
        assertEquals(now, data["exported_at"]!!.jsonPrimitive.long)
        val ids = data.arr("books").map { it.jsonObject.string("id") }
        assertEquals(v.obj("export").arr("json_books").map { it.jsonPrimitive.content }, ids)
        val byId = v.arr("library").associate { r -> r.jsonObject.string("id") to JsonObject(defaults + r.jsonObject) }
        data.arr("books").forEach { assertEquals(byId[it.jsonObject.string("id")], it) }
        db.close()
    }

    @Test
    fun importCsv() = runTest {
        for (case in v.arr("import_csv").map { it.jsonObject }) {
            val name = case.string("name")!!
            val (db, repo) = library()
            val location = Location.fromCode(case.string("default_location")!!)!!
            val detail = case.string("default_location_detail")
            val room = case.string("default_sub_location")
            val fileError = case.string("file_error")
            if (fileError != null) {
                try {
                    Exchange.importCsv(repo, case.string("text")!!, location, detail, room)
                    fail("$name: expected $fileError")
                } catch (e: ExchangeFileException) {
                    assertEquals(name, fileError, e.code)
                }
            } else {
                val report = Exchange.importCsv(repo, case.string("text")!!, location, detail, room)
                val exp = case.obj("expected")
                assertEquals(name, expectedCounts(exp), counts(report))
                assertEquals(
                    name,
                    exp.arr("errors").map { it.jsonObject["row"]!!.jsonPrimitive.intOrNull to it.jsonObject.string("reason") },
                    report.errors.map { it.row to it.reason },
                )
                checkAfter(repo, exp.arr("books_after").map { it.jsonObject }, name)
            }
            db.close()
        }
    }

    @Test
    fun importJson() = runTest {
        for (case in v.arr("import_json").map { it.jsonObject }) {
            val name = case.string("name")!!
            val (db, repo) = library()
            val fileError = case.string("file_error")
            if (fileError != null) {
                try {
                    Exchange.importJson(repo, case.string("text")!!)
                    fail("$name: expected $fileError")
                } catch (e: ExchangeFileException) {
                    assertEquals(name, fileError, e.code)
                }
            } else {
                val report = Exchange.importJson(repo, case.string("text")!!)
                val exp = case.obj("expected")
                assertEquals(name, expectedCounts(exp), counts(report))
                assertEquals(
                    name,
                    exp.arr("errors").map { it.jsonObject["index"]!!.jsonPrimitive.intOrNull to it.jsonObject.string("reason") },
                    report.errors.map { it.index to it.reason },
                )
                checkAfter(repo, exp.arr("books_after").map { it.jsonObject }, name)
                assertTrue("$name: imported versions are queued for sync", repo.dirty().map { it.title }.containsAll(listOf("Emma", "Restored Book")))
            }
            db.close()
        }
    }

    @Test
    fun csvRoundTripIntoEmptyLibrary() = runTest {
        val (db, repo) = library()
        val exported = Exchange.exportCsv(repo.observe().first())
        val fresh = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), LibraryDatabase::class.java)
            .allowMainThreadQueries().setQueryExecutor { it.run() }.setTransactionExecutor { it.run() }.build()
        val freshRepo = BookRepository(fresh.bookDao(), { "other" })
        val report = Exchange.importCsv(freshRepo, exported, Location.HOME, null)
        assertEquals(listOf(3, 0, 0), counts(report))
        assertEquals(exported, Exchange.exportCsv(freshRepo.observe().first()))
        db.close()
        fresh.close()
    }

    @Test
    fun parserHandlesQuotesAndLineEndings() {
        assertEquals(listOf(listOf("a", "b,c", "d\"e"), listOf("x", "line1\nline2", "")), Exchange.parseCsv("a,\"b,c\",\"d\"\"e\"\r\nx,\"line1\nline2\",\n"))
        assertEquals(listOf(listOf("only")), Exchange.parseCsv("\uFEFFonly"))
    }
}
