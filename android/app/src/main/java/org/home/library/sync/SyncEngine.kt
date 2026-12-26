package org.home.library.sync

import androidx.room.withTransaction
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import org.home.library.data.BookJson
import org.home.library.data.LibraryDatabase
import org.home.library.data.SettingsRepository
import org.home.library.data.compareVersions
import java.io.IOException
import kotlin.math.abs

/** What a sync attempt came to. */
sealed interface SyncOutcome {
    data object NotPaired : SyncOutcome

    /** [sent] local changes were accepted, [received] rows came from the computer, [rejected] stay dirty. */
    data class Done(val sent: Int, val received: Int, val rejected: List<String>, val clockWarning: Boolean) : SyncOutcome

    /** The computer no longer accepts this phone's pairing code. */
    data object Unauthorized : SyncOutcome

    /** The computer's library was replaced; [resetFor] after the user confirms. */
    data class ServerChanged(val newServerId: String?) : SyncOutcome
    data class Failed(val message: String) : SyncOutcome
}

/** A request ready to send, remembering the version of each row it carries. */
class PreparedSync(val request: JsonObject, val sent: Map<String, Pair<Long, String>>)

/** Results of applying one response. */
data class AppliedSync(val nextSeq: Long, val more: Boolean, val accepted: Int, val received: Int, val rejected: List<String>)

/** Client side of sync-protocol 6.3. */
class SyncEngine(
    private val db: LibraryDatabase,
    private val settings: SettingsRepository,
    private val client: SyncClient,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val dao = db.bookDao()

    suspend fun prepare(sinceSeq: Long, serverId: String): PreparedSync {
        val dirty = dao.dirty()
        val request = buildJsonObject {
            put("protocol", 1)
            put("device_id", settings.deviceId())
            put("server_id", serverId)
            put("since_seq", sinceSeq)
            put("changes", JsonArray(dirty.map { BookJson.toJson(it) }))
        }
        return PreparedSync(request, dirty.associate { it.id to (it.updatedAt to it.updatedBy) })
    }

    /** Applies a 200 response in one transaction. Rows edited since [prepared] was built stay dirty. */
    suspend fun apply(prepared: PreparedSync, response: JsonObject): AppliedSync = db.withTransaction {
        val accepted = response["accepted"].strings()
        val settled = accepted.filter { id ->
            val sent = prepared.sent[id] ?: return@filter false
            dao.markClean(id, sent.first, sent.second) > 0
        }.toSet()
        var received = 0
        for (element in response["changes"] as? JsonArray ?: JsonArray(emptyList())) {
            val record = (BookJson.fromJson(element.jsonObject) as? BookJson.Either.Valid)?.book ?: continue
            val local = dao.get(record.id)
            if (record.id in settled || local == null ||
                compareVersions(record.updatedAt, record.updatedBy, local.updatedAt, local.updatedBy) > 0
            ) {
                dao.upsert(record.copy(dirty = false))
                if (record.id !in settled) received++
            }
        }
        val rejected = (response["rejected"] as? JsonArray ?: JsonArray(emptyList())).mapNotNull {
            (it as? JsonObject)?.get("id")?.jsonPrimitive?.content
        }
        AppliedSync(
            nextSeq = response["next_seq"]?.jsonPrimitive?.long ?: 0,
            more = response["more"]?.jsonPrimitive?.boolean ?: false,
            accepted = settled.size,
            received = received,
            rejected = rejected,
        )
    }

    /** Syncs until the computer has nothing more, recording the result in settings. */
    suspend fun sync(): SyncOutcome {
        val outcome = runSync()
        when (outcome) {
            is SyncOutcome.Done -> settings.recordSync(
                if (outcome.clockWarning) "This phone's clock differs from the computer's by more than 5 minutes" else null,
                clock(),
                sent = outcome.sent,
                received = outcome.received,
            )
            SyncOutcome.NotPaired -> Unit
            SyncOutcome.Unauthorized -> settings.recordSync("The computer no longer recognises this phone. Pair it again.", null)
            is SyncOutcome.ServerChanged -> settings.recordSync("The library on the computer was replaced", null)
            is SyncOutcome.Failed -> settings.recordSync(outcome.message, null)
        }
        return outcome
    }

    /** After the user confirms: mark every local row for sending and start over against the new library. */
    suspend fun resetFor(newServerId: String) {
        dao.markAllDirty()
        settings.resetServer(newServerId)
    }

    private suspend fun runSync(): SyncOutcome {
        var state = settings.sync.first()
        if (!state.paired) return SyncOutcome.NotPaired
        var sent = 0
        var received = 0
        var rejected = emptyList<String>()
        var clockWarning = false
        for (round in 0 until MAX_ROUNDS) {
            val prepared = prepare(state.sinceSeq, state.serverId!!)
            val reply = try {
                client.sync(state.baseUrl!!, state.token!!, prepared.request)
            } catch (e: IOException) {
                return SyncOutcome.Failed("Couldn't reach the computer: ${e.message ?: "network error"}")
            }
            when {
                reply.status == 401 -> return SyncOutcome.Unauthorized
                reply.status == 409 -> return SyncOutcome.ServerChanged(fetchServerId(state.baseUrl!!))
                reply.status != 200 -> return SyncOutcome.Failed(reply.error ?: "The computer refused the sync (HTTP ${reply.status})")
            }
            val applied = apply(prepared, reply.body)
            settings.setSinceSeq(applied.nextSeq)
            sent += applied.accepted
            received += applied.received
            rejected = applied.rejected
            reply.body["server_time"]?.jsonPrimitive?.longOrNull?.let { clockWarning = abs(it - clock()) > CLOCK_SKEW_MS }
            if (!applied.more) break
            state = settings.sync.first()
        }
        return SyncOutcome.Done(sent, received, rejected, clockWarning)
    }

    private suspend fun fetchServerId(baseUrl: String): String? = try {
        client.hello(baseUrl).serverId
    } catch (e: IOException) {
        null
    }

    private fun kotlinx.serialization.json.JsonElement?.strings(): List<String> =
        (this as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content } ?: emptyList()

    private companion object {
        const val CLOCK_SKEW_MS = 5 * 60 * 1000L
        const val MAX_ROUNDS = 1000
    }
}
