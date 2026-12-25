package org.home.library.ui

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import org.home.library.data.BookRepository
import org.home.library.data.LibraryDatabase
import org.home.library.data.PendingLookups
import org.home.library.data.SettingsRepository
import org.home.library.data.SpecFiles
import org.home.library.lookup.JsonFetcher
import org.home.library.lookup.LookupService
import org.home.library.lookup.ProviderException
import java.io.File

/** Real repositories over an in-memory Room database and a temporary DataStore, plus a scripted network. */
/**
 * [directExecutors] runs Room on the calling thread, which keeps most tests deterministic. Tests where live
 * queries are collected while a sync transaction runs must use Room's real executors instead: with direct
 * executors those collectors resume inside the transaction, which Room forbids (and a device never does).
 */
class TestDeps(scope: TestScope, dir: File, directExecutors: Boolean = true) {
    val db: LibraryDatabase = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), LibraryDatabase::class.java)
        .allowMainThreadQueries()
        .apply { if (directExecutors) setQueryExecutor { it.run() }.setTransactionExecutor { it.run() } }
        .build()
    private val store = PreferenceDataStoreFactory.create(scope = scope.backgroundScope) { File(dir, "settings.preferences_pb") }
    val settings = SettingsRepository(store)
    val pending = PendingLookups(store)
    val books = BookRepository(db.bookDao(), { "phone-1" })
    val net = FakeNet()
    val lookup: suspend () -> LookupService = { LookupService(net, settings.settings.first().googleBooksApiKey) }

    /** Serves responses by URL prefix; a [ProviderException] value is thrown instead. */
    class FakeNet : JsonFetcher {
        val routes = linkedMapOf<String, Any>()
        val requests = mutableListOf<String>()

        override suspend fun fetch(url: String): JsonElement {
            requests += url
            val response = routes.entries.firstOrNull { url.startsWith(it.key) }?.value ?: throw ProviderException("no route for $url")
            if (response is ProviderException) throw response
            return response as JsonElement
        }
    }

    companion object {
        const val OL_ISBN = "https://openlibrary.org/api/books?bibkeys=ISBN:"
        const val OL_SEARCH = "https://openlibrary.org/search.json?"
        const val OL_EDITIONS = "https://openlibrary.org/works/"

        fun fixture(path: String): JsonElement = Json.parseToJsonElement(SpecFiles.text("fixtures/$path"))
    }
}
