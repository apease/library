package org.home.library.ui

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.home.library.data.BookDraft
import org.home.library.data.Location
import org.home.library.sync.SyncClient
import org.home.library.sync.SyncEngine
import org.home.library.ui.sync.SyncViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SyncViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun pairingFinishesTheFirstSyncBeforeReportingPaired() = runTest(main.dispatcher) {
        MockWebServer().use { server ->
            val d = TestDeps(this, tmp.root, directExecutors = false)
            val book = (d.books.add(BookDraft(title = "Dune", location = Location.HOME)) as org.home.library.data.SaveResult.Saved).book
            server.enqueue(MockResponse().setBody("""{"app":"library-desktop","protocol":1,"server_id":"S","server_name":"desk","server_time":1}"""))
            server.enqueue(
                MockResponse().setBody(
                    """{"server_id":"S","server_time":${System.currentTimeMillis()},"accepted":["${book.id}"],"rejected":[],"changes":[],"next_seq":1,"more":false}""",
                ),
            )
            val vm = SyncViewModel(d.settings, SyncEngine(d.db, d.settings, SyncClient()), SyncClient(), d.db.bookDao().observeDirtyCount())
            val host = server.hostName
            vm.completePairing("libsync://$host:${server.port}/?token=t&server=S")
            assertEquals(null, vm.ui.first { it.paired }.pairError)
            assertTrue(d.books.dirty().isEmpty())
            assertEquals(1L, d.settings.sync.first().sinceSeq)
            assertTrue(d.settings.sync.first().lastSyncAt != null)
            // The first sync's result is saved, so Settings shows it after the pairing screen closes.
            assertEquals(1, d.settings.sync.first().lastSent)
        }
    }

    @Test
    fun badCodesAndWrongLibrariesAreExplained() = runTest(main.dispatcher) {
        MockWebServer().use { server ->
            val d = TestDeps(this, tmp.root, directExecutors = false)
            val vm = SyncViewModel(d.settings, SyncEngine(d.db, d.settings, SyncClient()), SyncClient(), d.db.bookDao().observeDirtyCount())
            vm.completePairing("hello")
            vm.ui.first { it.pairError?.contains("isn't a Home Library pairing code") == true }
            server.enqueue(MockResponse().setBody("""{"app":"library-desktop","protocol":1,"server_id":"OTHER","server_time":1}"""))
            vm.completePairing("libsync://${server.hostName}:${server.port}/?token=t&server=S")
            vm.ui.first { it.pairError?.contains("different library") == true }
            assertTrue(!d.settings.sync.first().paired)
        }
    }
}
