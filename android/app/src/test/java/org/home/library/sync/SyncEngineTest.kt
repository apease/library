package org.home.library.sync

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.home.library.data.BookDraft
import org.home.library.data.Location
import org.home.library.ui.MainDispatcherRule
import org.home.library.ui.TestDeps
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SyncEngineTest {
    @get:Rule val main = MainDispatcherRule()

    @get:Rule val tmp = TemporaryFolder()

    private val server = MockWebServer()

    @Before
    fun start() = server.start()

    @After
    fun stop() = server.shutdown()

    private fun json(status: Int, body: String) = MockResponse().setResponseCode(status).setBody(body)

    private fun ok(nextSeq: Long, more: Boolean = false, serverTime: Long = System.currentTimeMillis(), accepted: String = "[]") =
        json(200, """{"server_id":"S","server_time":$serverTime,"accepted":$accepted,"rejected":[],"changes":[],"next_seq":$nextSeq,"more":$more}""")

    private suspend fun paired(d: TestDeps): SyncEngine {
        d.settings.pair(server.url("").toString().trimEnd('/'), "tok", "S", "desk")
        return SyncEngine(d.db, d.settings, SyncClient())
    }

    @Test
    fun notPairedDoesNothing() = runTest(main.dispatcher) {
        val d = TestDeps(this, tmp.root)
        assertEquals(SyncOutcome.NotPaired, SyncEngine(d.db, d.settings, SyncClient()).sync())
        assertEquals(0, server.requestCount)
    }

    @Test
    fun sendsDirtyRowsWithTokenAndFollowsPages() = runTest(main.dispatcher) {
        val d = TestDeps(this, tmp.root)
        val engine = paired(d)
        val book = (d.books.add(BookDraft(title = "Dune", location = Location.HOME)) as org.home.library.data.SaveResult.Saved).book
        server.enqueue(ok(2, more = true, accepted = "[\"${book.id}\"]"))
        server.enqueue(ok(3))
        val outcome = engine.sync() as SyncOutcome.Done
        assertEquals(1, outcome.sent)
        val first = server.takeRequest()
        assertEquals("Bearer tok", first.getHeader("Authorization"))
        val body = Json.parseToJsonElement(first.body.readUtf8()).jsonObject
        assertEquals("Dune", body["changes"]!!.jsonArray.single().jsonObject["title"]!!.jsonPrimitive.content)
        assertEquals("0", body["since_seq"]!!.jsonPrimitive.content)
        val second = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
        assertEquals("2", second["since_seq"]!!.jsonPrimitive.content)
        assertTrue(second["changes"]!!.jsonArray.isEmpty())
        assertEquals(3L, d.settings.sync.first().sinceSeq)
        assertTrue(d.books.dirty().isEmpty())
        assertTrue(d.settings.sync.first().lastSyncAt != null)
        assertEquals(1 to 0, d.settings.sync.first().let { it.lastSent to it.lastReceived })
    }

    @Test
    fun unauthorizedAndFailuresAreReported() = runTest(main.dispatcher) {
        val d = TestDeps(this, tmp.root)
        val engine = paired(d)
        server.enqueue(json(401, """{"error":"unauthorized","message":"x"}"""))
        assertEquals(SyncOutcome.Unauthorized, engine.sync())
        assertTrue(d.settings.sync.first().lastMessage!!.contains("Pair it again"))
        server.enqueue(json(426, """{"error":"protocol_unsupported","message":"x"}"""))
        assertEquals(SyncOutcome.Failed("protocol_unsupported"), engine.sync())
        server.enqueue(MockResponse().setBody("<html>"))
        assertTrue(engine.sync() is SyncOutcome.Failed)
        server.shutdown()
        assertTrue((engine.sync() as SyncOutcome.Failed).message.startsWith("Couldn't reach the computer"))
    }

    @Test
    fun replacedLibraryAsksThenResendsEverything() = runTest(main.dispatcher) {
        val d = TestDeps(this, tmp.root)
        val engine = paired(d)
        d.books.add(BookDraft(title = "Dune", location = Location.HOME))
        d.db.bookDao().all().forEach { d.db.bookDao().markClean(it.id, it.updatedAt, it.updatedBy) }
        d.settings.setSinceSeq(40)
        server.enqueue(json(409, """{"error":"server_changed","message":"x"}"""))
        server.enqueue(json(200, """{"app":"library-desktop","protocol":1,"server_id":"NEW","server_name":"desk","server_time":1}"""))
        assertEquals(SyncOutcome.ServerChanged("NEW"), engine.sync())
        engine.resetFor("NEW")
        val state = d.settings.sync.first()
        assertEquals("NEW" to 0L, state.serverId to state.sinceSeq)
        assertEquals(1, d.books.dirty().size)
    }

    @Test
    fun clockSkewIsFlagged() = runTest(main.dispatcher) {
        val d = TestDeps(this, tmp.root)
        val engine = paired(d)
        server.enqueue(ok(0, serverTime = System.currentTimeMillis() + 3_600_000))
        assertTrue((engine.sync() as SyncOutcome.Done).clockWarning)
        assertTrue(d.settings.sync.first().lastMessage!!.contains("clock"))
    }
}
