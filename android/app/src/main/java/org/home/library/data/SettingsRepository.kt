package org.home.library.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.UUID

/** User settings. [defaultLocationDetail] is non-blank whenever [defaultLocation] requires detail. */
data class LibrarySettings(
    val defaultLocation: Location = Location.HOME,
    val defaultLocationDetail: String? = null,
    val googleBooksApiKey: String? = null,
)

/** Persistent settings backed by a Preferences [DataStore]. */
class SettingsRepository(private val store: DataStore<Preferences>) {
    val settings: Flow<LibrarySettings> = store.data.map { prefs ->
        val location = prefs[DEFAULT_LOCATION]?.let(Location::fromCode) ?: Location.HOME
        val detail = prefs[DEFAULT_LOCATION_DETAIL]
        LibrarySettings(
            defaultLocation = if (location.isValidDetail(detail)) location else Location.HOME,
            defaultLocationDetail = detail.takeIf { location.isValidDetail(it) },
            googleBooksApiKey = prefs[GOOGLE_BOOKS_API_KEY],
        )
    }

    /** Sets the location given to new books. Returns false, changing nothing, if [detail] is required but blank. */
    suspend fun setDefaultLocation(location: Location, detail: String?): Boolean {
        val trimmed = detail?.trim()?.ifEmpty { null }
        if (!location.isValidDetail(trimmed)) return false
        store.edit { prefs ->
            prefs[DEFAULT_LOCATION] = location.code
            if (trimmed == null) prefs.remove(DEFAULT_LOCATION_DETAIL) else prefs[DEFAULT_LOCATION_DETAIL] = trimmed
        }
        return true
    }

    suspend fun setGoogleBooksApiKey(key: String?) {
        store.edit { prefs ->
            val k = key?.trim()?.ifEmpty { null }
            if (k == null) prefs.remove(GOOGLE_BOOKS_API_KEY) else prefs[GOOGLE_BOOKS_API_KEY] = k
        }
    }

    /** This installation's sync identity, created on first use and then fixed. */
    suspend fun deviceId(): String {
        store.data.first()[DEVICE_ID]?.let { return it }
        var id = ""
        store.edit { prefs -> id = prefs[DEVICE_ID] ?: UUID.randomUUID().toString().also { prefs[DEVICE_ID] = it } }
        return id
    }

    private companion object {
        val DEFAULT_LOCATION = stringPreferencesKey("default_location")
        val DEFAULT_LOCATION_DETAIL = stringPreferencesKey("default_location_detail")
        val GOOGLE_BOOKS_API_KEY = stringPreferencesKey("google_books_api_key")
        val DEVICE_ID = stringPreferencesKey("device_id")
    }
}
