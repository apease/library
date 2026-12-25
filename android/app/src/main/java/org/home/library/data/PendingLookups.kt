package org.home.library.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** ISBNs scanned while lookups were failing, kept until a retry resolves them. */
class PendingLookups(private val store: DataStore<Preferences>) {
    val isbns: Flow<Set<String>> = store.data.map { it[KEY] ?: emptySet() }

    suspend fun add(isbn13: String) {
        store.edit { it[KEY] = (it[KEY] ?: emptySet()) + isbn13 }
    }

    suspend fun remove(isbn13: String) {
        store.edit { it[KEY] = (it[KEY] ?: emptySet()) - isbn13 }
    }

    private companion object {
        val KEY = stringSetPreferencesKey("pending_isbns")
    }
}
