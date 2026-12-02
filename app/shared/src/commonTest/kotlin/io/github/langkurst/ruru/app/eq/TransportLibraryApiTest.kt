package io.github.langkurst.ruru.app.eq

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** The library over a transport: the three requests it makes, with their caps, and how failures are reported. */
class TransportLibraryApiTest {
    private class Recording(val answer: (String) -> String = { "{}" }) : LibraryTransport {
        val gets = ArrayList<Pair<String, Int>>()
        val posts = ArrayList<Triple<String, String, Int>>()
        override fun get(url: String, maxBytes: Int): String { gets += url to maxBytes; return answer(url) }
        override fun post(url: String, json: String, maxBytes: Int): String { posts += Triple(url, json, maxBytes); return answer(url) }
    }

    private val page = """{"profiles":[],"next":null}"""

    @Test
    fun `a list is one GET of the library address with a size cap`() = runBlocking {
        val t = Recording { page }
        val result = TransportLibraryApi(t).list(LibraryQuery(maker = "Sony", model = "WH-1000XM5"))
        assertEquals(emptyList(), result.profiles)
        assertEquals(1, t.gets.size)
        assertEquals("https://ruru-app.pages.dev/api/library?maker=Sony&model=WH-1000XM5&sort=votes&limit=20", t.gets[0].first)
        assertEquals(TransportLibraryApi.LIST_MAX_BYTES, t.gets[0].second)
        assertEquals(0, t.posts.size)
    }

    @Test
    fun `the makers list is one GET of its own address`() = runBlocking {
        val t = Recording { """{"makers":[]}""" }
        assertEquals("""{"makers":[]}""", TransportLibraryApi(t).makers())
        assertEquals("https://ruru-app.pages.dev/api/library/makers", t.gets.single().first)
    }

    @Test
    fun `an upvote is one POST of the id and install to the vote address`() = runBlocking {
        val t = Recording { """{"votes":7}""" }
        assertEquals(7, TransportLibraryApi(t).vote("p1", "abc"))
        val (url, body, cap) = t.posts.single()
        assertEquals("https://ruru-app.pages.dev/api/vote", url)
        assertEquals("""{"id":"p1","install":"abc"}""", body)
        assertEquals(TransportLibraryApi.VOTE_MAX_BYTES, cap)
        assertEquals(0, t.gets.size)
    }

    @Test
    fun `every failure comes out as a library exception`() {
        val broken = object : LibraryTransport {
            override fun get(url: String, maxBytes: Int): String = throw IllegalStateException("socket")
            override fun post(url: String, json: String, maxBytes: Int): String = throw LibraryException("HTTP 500")
        }
        val api = TransportLibraryApi(broken)
        assertFailsWith<LibraryException> { runBlocking { api.list(LibraryQuery()) } }
        assertFailsWith<LibraryException> { runBlocking { api.vote("p1", "abc") } }
        // An answer that is not what was asked for is also one.
        assertFailsWith<LibraryException> { runBlocking { TransportLibraryApi(Recording { "<html>" }).list(LibraryQuery()) } }
        assertFailsWith<LibraryException> { runBlocking { TransportLibraryApi(Recording { """{"votes":"x"}""" }).vote("p1", "abc") } }
        assertTrue(LibraryClient.listUrl(LibraryQuery()).startsWith("https://"))
    }
}
