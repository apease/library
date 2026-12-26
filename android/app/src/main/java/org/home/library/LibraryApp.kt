package org.home.library

import android.app.Application
import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import okhttp3.OkHttpClient
import org.home.library.data.BookRepository
import org.home.library.data.LibraryDatabase
import org.home.library.data.PendingLookups
import org.home.library.data.SettingsRepository
import org.home.library.lookup.LookupService
import org.home.library.lookup.OkHttpFetcher
import org.home.library.sync.SyncClient
import org.home.library.sync.SyncEngine
import org.home.library.sync.SyncScheduler
import java.util.concurrent.TimeUnit

private val Context.settingsStore by preferencesDataStore(name = "settings")

/** Application object holding the process-wide database, repositories and HTTP client. */
class LibraryApp : Application() {
    val database: LibraryDatabase by lazy { LibraryDatabase.open(this) }
    val settings: SettingsRepository by lazy { SettingsRepository(settingsStore) }
    val books: BookRepository by lazy {
        BookRepository(database.bookDao(), settings::deviceId, onLocalChange = { SyncScheduler.requestSoon(this) })
    }
    val syncEngine: SyncEngine by lazy { SyncEngine(database, settings, SyncClient()) }
    val pendingLookups: PendingLookups by lazy { PendingLookups(settingsStore) }

    private val fetcher by lazy { OkHttpFetcher(OkHttpClient.Builder().callTimeout(10, TimeUnit.SECONDS).build()) }

    override fun onCreate() {
        super.onCreate()
        SyncScheduler.schedulePeriodic(this)
    }

    /** Reads a document the user picked (a content URI) as UTF-8 text. */
    suspend fun readText(uri: String): String = withContext(Dispatchers.IO) {
        contentResolver.openInputStream(Uri.parse(uri))?.use { it.readBytes().toString(Charsets.UTF_8) }
            ?: throw IOException("the file could not be opened")
    }

    /** Replaces a document the user picked (a content URI) with UTF-8 text. */
    suspend fun writeText(uri: String, text: String) = withContext(Dispatchers.IO) {
        contentResolver.openOutputStream(Uri.parse(uri), "wt")?.use { it.write(text.toByteArray(Charsets.UTF_8)) }
            ?: throw IOException("the file could not be created")
    }

    /** A lookup service using the Google Books key currently in settings. */
    suspend fun lookupService(): LookupService = LookupService(fetcher, settings.settings.first().googleBooksApiKey)
}
