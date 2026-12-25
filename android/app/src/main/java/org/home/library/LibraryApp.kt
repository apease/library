package org.home.library

import android.app.Application
import android.content.Context
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import okhttp3.OkHttpClient
import org.home.library.data.BookRepository
import org.home.library.data.LibraryDatabase
import org.home.library.data.PendingLookups
import org.home.library.data.SettingsRepository
import org.home.library.lookup.LookupService
import org.home.library.lookup.OkHttpFetcher
import java.util.concurrent.TimeUnit

private val Context.settingsStore by preferencesDataStore(name = "settings")

/** Application object holding the process-wide database, repositories and HTTP client. */
class LibraryApp : Application() {
    val database: LibraryDatabase by lazy { LibraryDatabase.open(this) }
    val settings: SettingsRepository by lazy { SettingsRepository(settingsStore) }
    val books: BookRepository by lazy { BookRepository(database.bookDao(), settings::deviceId) }
    val pendingLookups: PendingLookups by lazy { PendingLookups(settingsStore) }

    private val fetcher by lazy { OkHttpFetcher(OkHttpClient.Builder().callTimeout(10, TimeUnit.SECONDS).build()) }

    /** A lookup service using the Google Books key currently in settings. */
    suspend fun lookupService(): LookupService = LookupService(fetcher, settings.settings.first().googleBooksApiKey)
}
