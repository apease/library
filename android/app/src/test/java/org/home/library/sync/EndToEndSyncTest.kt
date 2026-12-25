package org.home.library.sync

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.home.library.data.Book
import org.home.library.data.BookDraft
import org.home.library.data.BookRepository
import org.home.library.data.LibraryDatabase
import org.home.library.data.Location
import org.home.library.data.SettingsRepository
import org.home.library.ui.MainDispatcherRule
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Two phones syncing through the real desktop sync server
 * (`python3 -m library_desktop.sync`), exercising the Kotlin client against
 * the Python server end to end.
 */
@RunWith(RobolectricTestRunner::class)
class EndToEndSyncTest {
    @get:Rule val main = MainDispatcherRule()

    @get:Rule val tmp = TemporaryFolder()

    private var server: Process? = null
    private val codes = mutableListOf<String>()

    @Before
    fun startDesktop() {
        val desktop = File(System.getProperty("library.desktop.dir") ?: "")
        val python = listOf("/usr/bin/python3", "python3").firstOrNull { p -> runCatching { ProcessBuilder(p, "--version").start().waitFor() == 0 }.getOrDefault(false) }
        assumeTrue("python3 and the desktop sources are needed", python != null && File(desktop, "library_desktop").isDirectory)
        val process = ProcessBuilder(
            python, "-m", "library_desktop.sync", "--db", File(tmp.root, "desktop.db").path, "--host", "127.0.0.1", "--port", "0",
            "--device-id", "desk", "--pair", "phone A", "--pair", "phone B",
        ).directory(desktop).redirectErrorStream(false).start()
        server = process
        val out = process.inputStream.bufferedReader()
        repeat(3) { out.readLine()?.let { line -> if (line.startsWith("pairing: ")) codes += line.removePrefix("pairing: ") } }
        assertEquals("server printed two pairing codes", 2, codes.size)
    }

    @After
    fun stopDesktop() {
        server?.destroy()
        server?.waitFor(5, TimeUnit.SECONDS)
    }

    private inner class Phone(scope: TestScope, name: String, code: String) {
        val db: LibraryDatabase = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), LibraryDatabase::class.java)
            .allowMainThreadQueries().setQueryExecutor { it.run() }.setTransactionExecutor { it.run() }.build()
        val settings = SettingsRepository(PreferenceDataStoreFactory.create(scope = scope.backgroundScope) { File(tmp.newFolder(name), "s.preferences_pb") })
        val books = BookRepository(db.bookDao(), { name })
        val engine = SyncEngine(db, settings, SyncClient())
        val info = PairingInfo.parse(code)!!

        suspend fun pair() = settings.pair(info.baseUrl, info.token, info.serverId, null)

        suspend fun sync(): SyncOutcome.Done = engine.sync().let { it as? SyncOutcome.Done ?: error("sync failed: $it") }

        suspend fun titles() = books.observe().first().map { "${it.title}@${it.location.code}${it.locationDetail?.let { d -> ":$d" } ?: ""}" }

        suspend fun find(title: String): Book = books.observe().first().single { it.title == title }
    }

    @Test
    fun twoPhonesConvergeThroughTheDesktop() = runTest(main.dispatcher) {
        val a = Phone(this, "phoneA", codes[0])
        val b = Phone(this, "phoneB", codes[1])
        a.pair()
        b.pair()

        a.books.add(BookDraft(title = "Dune", location = Location.HOME))
        a.books.add(BookDraft(title = "Emma", location = Location.HOME))
        assertEquals(2, a.sync().sent)
        assertEquals(2, b.sync().received)
        assertEquals(listOf("Dune@home", "Emma@home"), b.titles())

        b.books.update(b.find("Dune").copy(location = Location.LOANED, locationDetail = "Alice"))
        b.sync()
        a.sync()
        assertEquals(listOf("Dune@loaned:Alice", "Emma@home"), a.titles())

        // Both edit Emma offline; B's edit is later, so it wins everywhere.
        a.books.update(a.find("Emma").copy(location = Location.WORK))
        Thread.sleep(5)
        b.books.update(b.find("Emma").copy(location = Location.RANCH))
        a.sync()
        b.sync()
        a.sync()
        assertEquals(listOf("Dune@loaned:Alice", "Emma@ranch"), a.titles())
        assertEquals(listOf("Dune@loaned:Alice", "Emma@ranch"), b.titles())

        assertEquals(true, a.books.delete(a.find("Dune").id))
        a.sync()
        b.sync()
        assertEquals(listOf("Emma@ranch"), b.titles())
        assertEquals(0, a.books.dirty().size + b.books.dirty().size)

        a.db.close()
        b.db.close()
    }

    @Test
    fun revokedOrWrongCodesAreRefused() = runTest(main.dispatcher) {
        val a = Phone(this, "phoneA", codes[0])
        a.settings.pair(a.info.baseUrl, "not-the-token", a.info.serverId, null)
        assertEquals(SyncOutcome.Unauthorized, a.engine.sync())
        a.settings.pair(a.info.baseUrl, a.info.token, "another-library", null)
        assertEquals(SyncOutcome.ServerChanged(a.info.serverId), a.engine.sync())
        a.db.close()
    }

}
