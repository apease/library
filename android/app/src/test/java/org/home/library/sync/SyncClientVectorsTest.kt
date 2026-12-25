package org.home.library.sync

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.home.library.data.SpecFiles
import org.home.library.ui.MainDispatcherRule
import org.home.library.ui.TestDeps
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Runs spec/test-vectors/sync-client.json against the real engine and Room. */
@RunWith(RobolectricTestRunner::class)
class SyncClientVectorsTest {
    @get:Rule val main = MainDispatcherRule()

    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun clientVectors() {
        val vectors = SpecFiles.vectors("sync-client")
        val defaults = vectors["defaults"]!!.jsonObject
        for ((index, case) in SpecFiles.cases("sync-client").withIndex()) runTest(main.dispatcher) {
            val name = case["name"]!!.jsonPrimitive.content
            val d = TestDeps(this, tmp.newFolder("case$index"))
            val dao = d.db.bookDao()
            for (row in case["local"]!!.jsonArray) {
                dao.upsert(bookFrom(row.jsonObject, defaults, row.jsonObject["dirty"]!!.jsonPrimitive.long == 1L))
            }
            val engine = SyncEngine(d.db, d.settings, SyncClient())
            val prepared = engine.prepare(case["since_seq"]!!.jsonPrimitive.long, "server-A")
            for (row in case["edits_in_flight"]!!.jsonArray) dao.upsert(bookFrom(row.jsonObject, defaults, dirty = true))
            val response = case["response"]!!.jsonObject
            val withDefaults = JsonObject(response + ("changes" to JsonArray(response["changes"]!!.jsonArray.map { merged(it, defaults) })))
            val applied = engine.apply(prepared, withDefaults)

            val expected = case["expected"]!!.jsonObject
            fun key(id: String, at: Long, by: String, deleted: Boolean, dirty: Boolean, title: String) = listOf(id, at, by, deleted, dirty, title)
            val actual = dao.all().map { key(it.id, it.updatedAt, it.updatedBy, it.deleted, it.dirty, it.title) }.sortedBy { it[0] as String }
            val want = expected["rows_after"]!!.jsonArray.map {
                val r = merged(it, defaults)
                key(
                    r["id"]!!.jsonPrimitive.content, r["updated_at"]!!.jsonPrimitive.long, r["updated_by"]!!.jsonPrimitive.content,
                    r["deleted"]!!.jsonPrimitive.boolean, r["dirty"]!!.jsonPrimitive.long == 1L, r["title"]!!.jsonPrimitive.content,
                )
            }.sortedBy { it[0] as String }
            assertEquals(name, want, actual)
            assertEquals(name, expected["since_seq_after"]!!.jsonPrimitive.long, applied.nextSeq)
            assertEquals(name, expected["sync_again"]!!.jsonPrimitive.boolean, applied.more)
            assertEquals(name, expected["rejected_ids"]!!.jsonArray.map { it.jsonPrimitive.content }, applied.rejected)
            d.db.close()
        }
    }
}
