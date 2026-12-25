package org.home.library

import android.app.Application
import android.content.Context
import androidx.datastore.preferences.preferencesDataStore
import org.home.library.data.BookRepository
import org.home.library.data.LibraryDatabase
import org.home.library.data.SettingsRepository

private val Context.settingsStore by preferencesDataStore(name = "settings")

/** Application object holding the process-wide database and repositories. */
class LibraryApp : Application() {
    val database: LibraryDatabase by lazy { LibraryDatabase.open(this) }
    val settings: SettingsRepository by lazy { SettingsRepository(settingsStore) }
    val books: BookRepository by lazy { BookRepository(database.bookDao(), settings::deviceId) }
}
