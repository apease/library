package org.home.library.lookup

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/** A provider could not be reached or returned something unusable. */
class ProviderException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** Fetches a URL and parses the JSON body, throwing [ProviderException] on failure. */
fun interface JsonFetcher {
    suspend fun fetch(url: String): JsonElement
}

class OkHttpFetcher(
    private val client: OkHttpClient = OkHttpClient.Builder().callTimeout(10, TimeUnit.SECONDS).build(),
) : JsonFetcher {
    override suspend fun fetch(url: String): JsonElement = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(url).header("User-Agent", USER_AGENT).header("Accept", "application/json").build()
        try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw ProviderException("HTTP ${response.code} from ${request.url.host}")
                // kotlinx accepts bare words like `<html>` as primitives; every provider answers with an object.
                Json.parseToJsonElement(response.body?.string() ?: "") as? JsonObject
                    ?: throw ProviderException("unexpected response from ${request.url.host}")
            }
        } catch (e: IOException) {
            throw ProviderException(e.message ?: "network error", e)
        } catch (e: SerializationException) {
            throw ProviderException("invalid JSON from ${request.url.host}", e)
        }
    }

    companion object {
        const val USER_AGENT = "HomeLibrary/0.1 (personal book catalogue app)"
    }
}

/** Finds books with Open Library, and with Google Books when [googleBooksKey] is set (docs/lookup.md). */
class LookupService(private val fetcher: JsonFetcher, private val googleBooksKey: String? = null) {
    private val providerCount get() = if (googleBooksKey.isNullOrBlank()) 1 else 2

    /** Exact edition for an ISBN-13, merged across providers; null when not found. Throws only if every provider failed. */
    suspend fun byIsbn(isbn13: String): Candidate? {
        val errors = mutableListOf<ProviderException>()
        val primary = attempt(errors) { OpenLibrary.parseIsbn(fetcher.fetch(OpenLibrary.isbnUrl(isbn13)), isbn13) }
        if (primary != null && primary.isComplete) return primary
        val secondary = googleBooksKey?.takeIf { it.isNotBlank() }?.let { key ->
            attempt(errors) { GoogleBooks.parseVolumes(fetcher.fetch(GoogleBooks.isbnUrl(isbn13, key))) }
                ?.firstOrNull { it.isbn13 == isbn13 }
        }
        if (primary == null && secondary == null && errors.size == providerCount) throw errors.first()
        return merge(primary, secondary)
    }

    /** Ranked candidates for a cover query (docs/lookup.md 6.3). Throws only if every request failed. */
    suspend fun searchCover(query: CoverQuery): List<Candidate> {
        val errors = mutableListOf<ProviderException>()
        var attempts = 0
        val found = mutableListOf<Candidate>()
        val searches = query.searches
        for (search in searches) {
            attempts++
            attempt(errors) { OpenLibrary.parseSearch(fetcher.fetch(OpenLibrary.searchUrl(search))) }?.let(found::addAll)
        }
        val key = googleBooksKey?.takeIf { it.isNotBlank() }
        if (key != null && searches.isNotEmpty()) {
            attempts++
            attempt(errors) { GoogleBooks.parseVolumes(fetcher.fetch(GoogleBooks.searchUrl(searches.first(), key))) }
                ?.let(found::addAll)
        }
        if (attempts > 0 && errors.size == attempts) throw errors.first()
        return CoverSearch.rank(query, found)
    }

    /** Edition candidates for a work-level candidate; an edition is returned as-is. */
    suspend fun editions(work: Candidate): List<Candidate> {
        val key = work.workKey ?: return listOf(work)
        return OpenLibrary.parseEditions(fetcher.fetch(OpenLibrary.editionsUrl(key)), work.authors)
    }

    private suspend fun <T> attempt(errors: MutableList<ProviderException>, call: suspend () -> T): T? =
        try {
            call()
        } catch (e: ProviderException) {
            errors += e
            null
        }

    companion object {
        fun merge(primary: Candidate?, secondary: Candidate?): Candidate? = when {
            primary == null -> secondary
            secondary == null -> primary
            else -> primary.filledFrom(secondary)
        }
    }
}

internal fun formEncode(params: List<Pair<String, String>>): String =
    params.joinToString("&") { (k, v) -> URLEncoder.encode(k, "UTF-8") + "=" + URLEncoder.encode(v, "UTF-8") }
