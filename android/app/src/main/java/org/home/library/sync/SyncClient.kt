package org.home.library.sync

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/** A reply from the computer: the JSON body with its HTTP status. */
data class SyncReply(val status: Int, val body: JsonObject) {
    val error: String? get() = (body["error"])?.jsonPrimitive?.content
}

data class Hello(val serverId: String, val serverName: String?, val serverTime: Long?)

/** HTTP calls to the desktop's sync endpoints (sync-protocol 4). Throws [IOException] when it can't be reached. */
class SyncClient(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .callTimeout(60, TimeUnit.SECONDS)
        .build(),
) {
    suspend fun hello(baseUrl: String): Hello {
        val reply = call(Request.Builder().url("$baseUrl/api/v1/hello").build())
        val id = reply.body["server_id"]?.jsonPrimitive?.content
        if (reply.status != 200 || id == null) throw IOException("That doesn't look like a Home Library computer")
        return Hello(id, reply.body["server_name"]?.jsonPrimitive?.content, reply.body["server_time"]?.jsonPrimitive?.longOrNull)
    }

    suspend fun sync(baseUrl: String, token: String, request: JsonObject): SyncReply = call(
        Request.Builder()
            .url("$baseUrl/api/v1/sync")
            .header("Authorization", "Bearer $token")
            .post(request.toString().toRequestBody(JSON))
            .build(),
    )

    private suspend fun call(request: Request): SyncReply = withContext(Dispatchers.IO) {
        client.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            val body = try {
                Json.parseToJsonElement(text) as? JsonObject
            } catch (e: SerializationException) {
                null
            } ?: throw IOException("Unexpected reply from the computer (HTTP ${response.code})")
            SyncReply(response.code, body)
        }
    }

    private companion object {
        val JSON = "application/json".toMediaType()
    }
}
