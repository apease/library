package org.home.library.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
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
    /** A room of [defaultLocation], or null. */
    val defaultSubLocation: String? = null,
)

/** Where and how this phone syncs (docs/sync-protocol.md). Null fields mean "not paired". */
data class SyncState(
    val baseUrl: String? = null,
    val token: String? = null,
    val serverId: String? = null,
    val serverName: String? = null,
    val sinceSeq: Long = 0,
    val lastSyncAt: Long? = null,
    val lastMessage: String? = null,
    /** Changes sent and received by the last successful sync (null before the first one). */
    val lastSent: Int? = null,
    val lastReceived: Int? = null,
) {
    val paired: Boolean get() = baseUrl != null && token != null && serverId != null
}

/** Persistent settings backed by a Preferences [DataStore]. */
class SettingsRepository(private val store: DataStore<Preferences>) {
    val settings: Flow<LibrarySettings> = store.data.map { prefs ->
        val location = prefs[DEFAULT_LOCATION]?.let(Location::fromCode) ?: Location.HOME
        val detail = prefs[DEFAULT_LOCATION_DETAIL]
        LibrarySettings(
            defaultLocation = if (location.isValidDetail(detail)) location else Location.HOME,
            defaultLocationDetail = detail.takeIf { location.isValidDetail(it) },
            googleBooksApiKey = prefs[GOOGLE_BOOKS_API_KEY],
            defaultSubLocation = prefs[DEFAULT_SUB_LOCATION]
                ?.takeIf { location.isValidDetail(detail) && location.isValidSubLocation(it) },
        )
    }

    /**
     * Sets the location (with its detail and room) given to new books. Returns false, changing nothing,
     * if [detail] is required but blank or [subLocation] is not a room of [location].
     */
    suspend fun setDefaultLocation(location: Location, detail: String?, subLocation: String? = null): Boolean {
        val trimmed = detail?.trim()?.ifEmpty { null }?.takeIf { location.requiresDetail }
        if (!location.isValidDetail(trimmed) || !location.isValidSubLocation(subLocation)) return false
        store.edit { prefs ->
            prefs[DEFAULT_LOCATION] = location.code
            if (trimmed == null) prefs.remove(DEFAULT_LOCATION_DETAIL) else prefs[DEFAULT_LOCATION_DETAIL] = trimmed
            if (subLocation == null) prefs.remove(DEFAULT_SUB_LOCATION) else prefs[DEFAULT_SUB_LOCATION] = subLocation
        }
        return true
    }

    suspend fun setGoogleBooksApiKey(key: String?) {
        store.edit { prefs ->
            val k = key?.trim()?.ifEmpty { null }
            if (k == null) prefs.remove(GOOGLE_BOOKS_API_KEY) else prefs[GOOGLE_BOOKS_API_KEY] = k
        }
    }

    val sync: Flow<SyncState> = store.data.map { p ->
        SyncState(
            p[SYNC_URL], p[SYNC_TOKEN], p[SYNC_SERVER_ID], p[SYNC_SERVER_NAME], p[SYNC_SINCE] ?: 0, p[SYNC_LAST_AT], p[SYNC_MESSAGE],
            p[SYNC_LAST_SENT], p[SYNC_LAST_RECEIVED],
        )
    }

    suspend fun pair(baseUrl: String, token: String, serverId: String, serverName: String?) {
        store.edit { p ->
            p[SYNC_URL] = baseUrl
            p[SYNC_TOKEN] = token
            p[SYNC_SERVER_ID] = serverId
            if (serverName == null) p.remove(SYNC_SERVER_NAME) else p[SYNC_SERVER_NAME] = serverName
            p[SYNC_SINCE] = 0
            p.remove(SYNC_LAST_AT)
            p.remove(SYNC_MESSAGE)
        }
    }

    suspend fun unpair() {
        store.edit { p ->
            listOf(SYNC_URL, SYNC_TOKEN, SYNC_SERVER_ID, SYNC_SERVER_NAME, SYNC_MESSAGE).forEach { p.remove(it) }
            p.remove(SYNC_LAST_SENT)
            p.remove(SYNC_LAST_RECEIVED)
            p.remove(SYNC_LAST_AT)
            p.remove(SYNC_SINCE)
        }
    }

    suspend fun setSinceSeq(seq: Long) {
        store.edit { it[SYNC_SINCE] = seq }
    }

    /**
     * Records the outcome of a sync attempt. [at], [sent] and [received] are given only for successful
     * syncs, so the last success stays visible after a failed attempt.
     */
    suspend fun recordSync(message: String?, at: Long?, sent: Int? = null, received: Int? = null) {
        store.edit { p ->
            if (message == null) p.remove(SYNC_MESSAGE) else p[SYNC_MESSAGE] = message
            if (at != null) p[SYNC_LAST_AT] = at
            if (sent != null) p[SYNC_LAST_SENT] = sent
            if (received != null) p[SYNC_LAST_RECEIVED] = received
        }
    }

    /** After the computer's library was replaced: start over against [serverId]. */
    suspend fun resetServer(serverId: String) {
        store.edit { p ->
            p[SYNC_SERVER_ID] = serverId
            p[SYNC_SINCE] = 0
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
        val DEFAULT_SUB_LOCATION = stringPreferencesKey("default_sub_location")
        val GOOGLE_BOOKS_API_KEY = stringPreferencesKey("google_books_api_key")
        val DEVICE_ID = stringPreferencesKey("device_id")
        val SYNC_URL = stringPreferencesKey("sync_url")
        val SYNC_TOKEN = stringPreferencesKey("sync_token")
        val SYNC_SERVER_ID = stringPreferencesKey("sync_server_id")
        val SYNC_SERVER_NAME = stringPreferencesKey("sync_server_name")
        val SYNC_SINCE = longPreferencesKey("sync_since_seq")
        val SYNC_LAST_AT = longPreferencesKey("sync_last_at")
        val SYNC_MESSAGE = stringPreferencesKey("sync_message")
        val SYNC_LAST_SENT = intPreferencesKey("sync_last_sent")
        val SYNC_LAST_RECEIVED = intPreferencesKey("sync_last_received")
    }
}
