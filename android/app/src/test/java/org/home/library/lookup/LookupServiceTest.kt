package org.home.library.lookup

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.home.library.data.BookSource
import org.home.library.data.Location
import org.home.library.data.SpecFiles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class LookupServiceTest {
    private fun load(path: String): JsonElement = Json.parseToJsonElement(SpecFiles.text("fixtures/$path"))

    /** Serves responses by URL prefix and records requests. A [ProviderException] value is thrown. */
    private class FakeNet(private val routes: Map<String, Any>) : JsonFetcher {
        val requests = mutableListOf<String>()

        override suspend fun fetch(url: String): JsonElement {
            requests += url
            val response = routes.entries.firstOrNull { url.startsWith(it.key) }?.value ?: error("unexpected request $url")
            if (response is ProviderException) throw response
            return response as JsonElement
        }
    }

    private val olIsbn = "https://openlibrary.org/api/books?bibkeys=ISBN:"
    private val olSearch = "https://openlibrary.org/search.json?"
    private val gb = "https://www.googleapis.com/books/v1/volumes?"
    private val empty = JsonObject(emptyMap())

    @Test
    fun completeOpenLibraryHitSkipsGoogle() = runTest {
        val net = FakeNet(mapOf(olIsbn to load("openlibrary/books-9780262033848.json")))
        assertEquals("The MIT Press", LookupService(net, "k").byIsbn("9780262033848")!!.publisher)
        assertEquals(1, net.requests.size)
    }

    @Test
    fun notFoundWithoutKeyAsksOnlyOpenLibrary() = runTest {
        val net = FakeNet(mapOf(olIsbn to empty))
        assertNull(LookupService(net).byIsbn("9781937873998"))
        assertEquals(1, net.requests.size)
    }

    @Test
    fun googleFillsWhenOpenLibraryMisses() = runTest {
        val net = FakeNet(mapOf(olIsbn to empty, gb to load("googlebooks/isbn-9780262033848.json")))
        val found = LookupService(net, "secret").byIsbn("9780262033848")!!
        assertEquals(BookSource.GOOGLE_BOOKS, found.source)
        assertEquals(1313, found.pageCount)
        assertTrue(net.requests[1].contains("key=secret"))
    }

    @Test
    fun googleResultForAnotherIsbnIsIgnored() = runTest {
        val net = FakeNet(mapOf(olIsbn to empty, gb to load("googlebooks/isbn-9780262033848.json")))
        assertNull(LookupService(net, "k").byIsbn("9780140449136"))
    }

    @Test
    fun oneProviderFailingIsTolerated() = runTest {
        val net = FakeNet(mapOf(olIsbn to ProviderException("down"), gb to load("googlebooks/isbn-9780262033848.json")))
        assertEquals("Introduction to Algorithms", LookupService(net, "k").byIsbn("9780262033848")!!.title)
    }

    @Test(expected = ProviderException::class)
    fun allProvidersFailingThrows() = runTest {
        LookupService(FakeNet(mapOf(olIsbn to ProviderException("down")))).byIsbn("9780262033848")
    }

    @Test
    fun coverSearchSendsEachSearchAndRanks() = runTest {
        val net = FakeNet(mapOf(olSearch to load("openlibrary/search-introduction-to-algorithms-cormen.json")))
        val query = CoverSearch.buildQuery(listOf(OcrLine("THOMAS H. CORMEN", 95f), OcrLine("ALGORITHMS", 90f), OcrLine("INTRODUCTION TO", 40f)))!!
        val results = LookupService(net).searchCover(query)
        val sent = net.requests.map { it.substringAfter("q=").substringBefore("&") }
        assertEquals(listOf("thomas+cormen+algorithms", "thomas+cormen", "algorithms"), sent)
        assertEquals("OL4781294W", results.first().workKey)
        assertEquals(results.size, results.map { it.workKey }.toSet().size)
    }

    @Test
    fun coverSearchSurvivesSomeFailedRequests() = runTest {
        val good = load("openlibrary/search-introduction-to-algorithms-cormen.json")
        val flaky = JsonFetcher { url -> if ("q=thomas+cormen&" in url) throw ProviderException("timeout") else good }
        val query = CoverSearch.buildQuery(listOf(OcrLine("THOMAS H. CORMEN", 95f), OcrLine("ALGORITHMS", 90f)))!!
        assertTrue(LookupService(flaky).searchCover(query).isNotEmpty())
        val down = runCatching { LookupService(FakeNet(mapOf(olSearch to ProviderException("down")))).searchCover(query) }
        assertTrue(down.exceptionOrNull() is ProviderException)
    }

    @Test
    fun editionsOfWorkBecomeDrafts() = runTest {
        val search = FakeNet(mapOf(olSearch to load("openlibrary/search-introduction-to-algorithms-cormen.json")))
        val work = LookupService(search).searchCover(CoverQuery.typed("Introduction to Algorithms Cormen")).first()
        val net = FakeNet(mapOf("https://openlibrary.org/works/OL4781294W/editions.json" to load("openlibrary/editions-OL4781294W.json")))
        val editions = LookupService(net).editions(work)
        assertEquals(8, editions.size)
        assertEquals("9780262046305", editions[1].isbn13)
        val draft = editions[1].toDraft(Location.LOANED, "Bob")
        assertEquals(work.authors, draft.authors)
        assertEquals("Bob", draft.locationDetail)
        assertEquals(listOf(editions[0]), LookupService(net).editions(editions[0]))
    }

    @Test
    fun okHttpFetcherMapsHttpErrorsAndBadJson() = runTest {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"ok": 1}"""))
            server.enqueue(MockResponse().setResponseCode(429))
            server.enqueue(MockResponse().setBody("<html>"))
            val fetcher = OkHttpFetcher()
            val url = server.url("/x").toString()
            assertEquals(Json.parseToJsonElement("""{"ok": 1}"""), fetcher.fetch(url))
            assertTrue(server.takeRequest().getHeader("User-Agent")!!.startsWith("HomeLibrary/"))
            for (i in 0..1) {
                val result = runCatching { fetcher.fetch(url) }
                assertTrue("case $i: ${result.exceptionOrNull()}", result.exceptionOrNull() is ProviderException)
            }
        }
    }

    @Test
    fun liveOpenLibrary() = runTest {
        assumeTrue("set LIBRARY_LIVE_TESTS=1 to hit the real APIs", System.getenv("LIBRARY_LIVE_TESTS") == "1")
        val service = LookupService(OkHttpFetcher())
        assertTrue(service.byIsbn("9780262033848")!!.title.contains("Algorithms"))
        assertTrue(service.searchCover(CoverQuery.typed("Crime and Punishment Dostoevsky")).isNotEmpty())
    }
}
