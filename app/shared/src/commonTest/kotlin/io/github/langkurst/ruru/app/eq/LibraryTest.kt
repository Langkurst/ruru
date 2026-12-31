package io.github.langkurst.ruru.app.eq

import io.github.langkurst.ruru.app.settings.MemorySettingsStore
import io.github.langkurst.ruru.dsp.EqProfile
import io.github.langkurst.ruru.dsp.EqProfileCurve
import io.github.langkurst.ruru.dsp.FilterType
import io.github.langkurst.ruru.dsp.ParametricBand
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Reading the library's answers, building what it is asked, and what the Browse sheet's model does and does not do. */
class LibraryTest {
    private lateinit var scope: CoroutineScope

    @BeforeTest
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }

    @AfterTest
    fun tearDown() = scope.cancel()

    private fun code(name: String) = EqProfile(name, "0.3.5", "Sony", "WH-1000XM5", EqProfileCurve.Parametric(-3.0, listOf(ParametricBand(100.0, 3.0, 0.7, FilterType.LOW_SHELF)))).toCode()

    private fun entry(id: String, title: String = "T$id", maker: String? = "Sony", model: String? = "WH-1000XM5", votes: Int = 1, source: String = "community", code: String = code(title)) =
        LibraryProfile(id, title, maker, model, null, null, votes, source, null, code, null)

    private fun until(what: String, check: () -> Boolean) = runBlocking {
        withTimeout(10_000) { while (!check()) delay(5) }
        assertTrue(check(), what)
    }

    // ---- reading

    private fun json(vararg profiles: String, next: String? = null) =
        """{"profiles":[${profiles.joinToString(",")}],"next":${if (next == null) "null" else "\"$next\""}}"""

    private fun item(id: String = "p1", title: String = "Warm", code: String = code("Warm"), extra: String = "") =
        """{"id":"$id","title":"$title","maker":"Sony","model":"WH-1000XM5","generation":"1","note":"n","votes":12,"source":"autoeq","credit":"oratory1990","code":"$code","createdAt":"2026-11-30"$extra}"""

    @Test
    fun `a library page is read into profiles and the next page`() {
        val page = LibraryClient.parsePage(json(item("a"), item("b", "Bright"), next = "cursor-2"))!!
        assertEquals(listOf("a", "b"), page.profiles.map { it.id })
        assertEquals("cursor-2", page.next)
        val a = page.profiles[0]
        assertEquals("Warm", a.title)
        assertEquals("Sony WH-1000XM5", a.headphones)
        assertEquals(12, a.votes)
        assertEquals("autoeq", a.source)
        assertEquals("oratory1990", a.credit)
        assertTrue(a.code.startsWith("RURU-EQ1:"))
        assertNull(LibraryClient.parsePage(json(next = null))!!.next)
    }

    @Test
    fun `a long credit loses its web addresses before it is cut, and says who measured`() {
        // The real library's credit for the Bose QuietComfort Ultra: cut at 80 characters first, it ended in half an address.
        val real = "AutoEq by Jaakko Pasanen (https://github.com/jaakkopasanen/AutoEq/tree/7ae0f56d53074872b028649617a22bbb4232feb7/results/Kuulokenurkka/over-ear/Bose%20QuietComfort%20Ultra%20(ANC%20on)), measurement by Kuulokenurkka (https://kuulokenurkka.squig.link/)"
        val p = LibraryClient.parsePage(json("""{"id":"p1","title":"Neutral","source":"autoeq","credit":"$real","code":"${code("Neutral")}"}"""))!!.profiles.single()
        assertEquals("AutoEq by Jaakko Pasanen, measurement by Kuulokenurkka", p.credit)
        assertEquals("Kuulokenurkka", measuredBy(p.credit!!))
        assertEquals("oratory1990", measuredBy("oratory1990"))
        assertNull(measuredBy("AutoEq by Jaakko Pasanen (https://github.com/jaakkopasanen/AutoEq)"))
    }

    @Test
    fun `entries that are not usable are skipped and the rest still show`() {
        val page = LibraryClient.parsePage(
            json(
                item("ok"),
                """{"id":"nocode","title":"x"}""",
                """{"title":"noid","code":"${code("n")}"}""",
                """{"id":"notitle","code":"${code("n")}"}""",
                """{"id":"wrongprefix","title":"x","code":"hello"}""",
                """{"id":"bad id with spaces","title":"x","code":"${code("n")}"}""",
                """{"id":"huge","title":"x","code":"RURU-EQ1:${"A".repeat(30_000)}"}""",
                """"just a string"""",
                "42",
                "null",
            ),
        )!!
        assertEquals(listOf("ok"), page.profiles.map { it.id })
    }

    @Test
    fun `hostile or odd values are cleaned, cut and given safe defaults`() {
        val long = "x".repeat(500)
        val page = LibraryClient.parsePage(
            json("""{"id":"p","title":"A‮B\u0007C ${long}","code":"${code("z")}","votes":"many","source":"evil","credit":"${long}","note":123,"maker":null}"""),
        )!!
        val p = page.profiles.single()
        assertTrue(p.title.length <= 80)
        assertTrue(p.title.none { it.isISOControl() || it == '‮' })
        assertEquals(0, p.votes, "a vote count that is text is not trusted")
        assertEquals("community", p.source)
        assertTrue(p.credit!!.length <= 80)
        assertNull(p.note)
        assertNull(p.maker)
    }

    @Test
    fun `answers that are not a library page give nothing`() {
        for (bad in listOf("", "not json", "[]", "{}", """{"profiles":"no"}""", """{"profiles":{}}""", "null", "<html>")) assertNull(LibraryClient.parsePage(bad), bad)
        assertEquals(41, LibraryClient.parseVotes("""{"votes":41}"""))
        assertNull(LibraryClient.parseVotes("""{"votes":"41"}"""))
        assertNull(LibraryClient.parseVotes("""{"votes":-1}"""))
        assertNull(LibraryClient.parseVotes("{}"))
        assertNull(LibraryClient.parseVotes("nope"))
    }

    @Test
    fun `at most a hundred profiles are taken from one page`() {
        val many = (1..300).map { item("id$it") }.toTypedArray()
        assertEquals(LibraryClient.MAX_PROFILES, LibraryClient.parsePage(json(*many))!!.profiles.size)
    }

    // ---- asking

    @Test
    fun `the request carries only what is set, percent-encoded`() {
        assertEquals("sort=top&limit=20", LibraryQuery().toQueryString())
        val q = LibraryQuery(maker = "Sony", model = "WH-1000XM5", text = "warm & bright é", cursor = "a/b=c")
        assertEquals("maker=Sony&model=WH-1000XM5&q=warm%20%26%20bright%20%C3%A9&sort=top&limit=20&cursor=a%2Fb%3Dc", q.toQueryString())
        assertEquals("https://ruru-app.pages.dev/api/library?sort=new&limit=50", LibraryClient.listUrl(LibraryQuery(sort = LibrarySort.NEW, limit = 999)))
        assertEquals("""{"id":"p1","install":"abc"}""", LibraryClient.voteBody("p1", "abc"))
        assertEquals("https://ruru-app.pages.dev/api/vote", LibraryClient.VOTE_URL)
    }

    @Test
    fun `the sheet starts on the connected headphones and All headphones lifts that`() {
        val narrow = BrowseFilter.query("Bose", "Bose QuietComfort Ultra Headphones", allHeadphones = false, text = "  warm ")
        assertEquals("Bose", narrow.maker)
        assertEquals("QuietComfort Ultra Headphones", narrow.model, "the maker's name is taken off the front of the model")
        assertEquals("warm", narrow.text)
        val all = BrowseFilter.query("Bose", "QuietComfort Ultra Headphones", allHeadphones = true, text = "")
        assertNull(all.maker)
        assertNull(all.model)
        assertNull(all.text)
        assertEquals("WH-1000XM5", BrowseFilter.modelFor("Sony", "Sony WH-1000XM5"))
        assertEquals("Sonyx-1", BrowseFilter.modelFor("Sony", "Sonyx-1"), "only a whole word of the maker is removed")
        assertEquals("Crusher Evo", BrowseFilter.modelFor(null, "Crusher Evo"))
        assertTrue(BrowseFilter.canNarrow("Sony", null))
        assertTrue(BrowseFilter.canNarrow(null, "Crusher Evo"))
        assertFalse(BrowseFilter.canNarrow(null, null))
        assertFalse(BrowseFilter.canNarrow(" ", ""))
    }

    @Test
    fun `matching and ordering follow the maker, the model and the votes`() {
        val a = entry("a", maker = "Sony", model = "WH-1000XM5", votes = 5)
        val b = entry("b", maker = "Sony", model = "WH-1000XM4", votes = 50)
        val c = entry("c", maker = "Bose", model = "QuietComfort Ultra Headphones", votes = 9)
        assertTrue(BrowseFilter.matches(a, "Sony", "Sony WH-1000XM5"))
        assertFalse(BrowseFilter.matches(b, "Sony", "Sony WH-1000XM5"))
        assertFalse(BrowseFilter.matches(c, "Sony", null))
        assertTrue(BrowseFilter.matches(c, "bose", "Bose QuietComfort Ultra Headphones"))
        assertTrue(BrowseFilter.matches(a, null, null), "no headphones means everything")
        assertEquals(listOf("b", "c", "a"), BrowseFilter.byVotes(listOf(a, b, c)).map { it.id })
    }

    // ---- the model

    private fun library(api: LibraryApi, store: MemorySettingsStore = MemorySettingsStore()) = LibraryModel(api, store, scope, searchPauseMs = 20)

    @Test
    fun `nothing is asked until the person opens the sheet`() {
        val api = FakeLibraryApi(listOf(entry("a")))
        val m = library(api)
        m.setHeadphones("Sony", "Sony WH-1000XM5")
        runBlocking { delay(150) }
        assertEquals(0, api.asked.size, "making the model, and telling it the headphones, asks nothing")
        assertFalse(m.ui.value.open)
        m.open()
        until("asked once for each group") { api.asked.size == 2 && m.ui.value.answered }
        assertEquals("Any" to "All headphones", api.asked[0].maker to api.asked[0].model, "the ones made for any headphones")
        assertEquals("Sony" to "WH-1000XM5", api.asked[1].maker to api.asked[1].model, "the ones made for these")
        assertEquals(listOf("a"), m.ui.value.profiles.map { it.id })
        assertEquals("Sony WH-1000XM5", m.ui.value.headphones)
    }

    @Test
    fun `profiles made for any headphones are a group of their own, searched and voted on like the rest`() {
        val api = FakeLibraryApi(
            listOf(entry("own", votes = 2), entry("any-lo", "Softer highs", "Any", "All headphones", votes = 1), entry("any-hi", "Gentle bass boost", "Any", "All headphones", votes = 5), entry("other", maker = "Bose", model = "QC")),
        )
        val m = library(api)
        m.setHeadphones("Sony", "Sony WH-1000XM5")
        m.open()
        until("both groups") { m.ui.value.answered && m.ui.value.general.size == 2 }
        assertEquals(listOf("own"), m.ui.value.profiles.map { it.id })
        assertEquals(listOf("any-hi", "any-lo"), m.ui.value.general.map { it.id })
        m.toggleVote("any-lo")
        until("the vote shows in its group") { m.ui.value.general.first { it.id == "any-lo" }.votes == 2 }
        m.hide("any-hi")
        until("hidden there too") { m.ui.value.general.map { it.id } == listOf("any-lo") && m.ui.value.hiddenCount == 1 }
        m.setSearch("softer")
        until("both asks carry the search") { m.ui.value.profiles.isEmpty() && !m.ui.value.loading && api.asked.takeLast(2).all { it.text == "softer" } }
        assertEquals(listOf("any-lo"), m.ui.value.general.map { it.id })
        // The whole library is one list and one ask: the general profiles are in it.
        m.setSearch("")
        m.setAllHeadphones(true)
        until("one list") { m.ui.value.profiles.size == 3 && !m.ui.value.loading }
        assertTrue(m.ui.value.general.isEmpty())
        assertNull(api.asked.last().maker)
    }

    @Test
    fun `the ask for general profiles goes only with a list narrowed to headphones`() {
        val q = assertNotNull(BrowseFilter.generalQuery("Sony", "WH-1000XM5", allHeadphones = false, text = " bass ", sort = LibrarySort.NEW, tag = "bass"))
        assertEquals("Any" to "All headphones", q.maker to q.model)
        assertEquals("bass", q.text)
        assertEquals(LibrarySort.NEW, q.sort)
        assertEquals("bass", q.tag)
        assertNull(BrowseFilter.generalQuery("Sony", "WH-1000XM5", allHeadphones = true, text = ""), "the whole library has them already")
        assertNull(BrowseFilter.generalQuery("Sony", "WH-1000XM5", allHeadphones = false, text = "", owner = "abc"), "one uploader's list is theirs alone")
        assertNull(BrowseFilter.generalQuery(null, null, allHeadphones = false, text = ""), "with no headphones the list is not narrowed")
    }

    @Test
    fun `most upvoted first, and All headphones shows the rest`() {
        val api = FakeLibraryApi(
            listOf(entry("lo", votes = 2), entry("hi", votes = 90), entry("other", maker = "Bose", model = "QC", votes = 500)),
        )
        val m = library(api)
        m.setHeadphones("Sony", "Sony WH-1000XM5")
        m.open()
        until("narrowed list") { m.ui.value.answered && !m.ui.value.loading }
        assertEquals(listOf("hi", "lo"), m.ui.value.profiles.map { it.id })
        m.setAllHeadphones(true)
        until("all list") { m.ui.value.profiles.size == 3 }
        assertEquals(listOf("other", "hi", "lo"), m.ui.value.profiles.map { it.id })
        assertNull(api.asked.last().maker)
    }

    @Test
    fun `with no headphones the sheet opens on all of them`() {
        val api = FakeLibraryApi(listOf(entry("a"), entry("b", maker = "Bose", model = "QC")))
        val m = library(api)
        m.open()
        until("list") { m.ui.value.profiles.size == 2 }
        assertTrue(m.ui.value.allHeadphones)
        assertNull(m.ui.value.headphones)
    }

    @Test
    fun `typing a search asks once after a short pause`() {
        val api = FakeLibraryApi(listOf(entry("a", title = "Warm bass"), entry("b", title = "Bright")))
        val m = library(api)
        m.open()
        until("first list") { m.ui.value.answered }
        val before = api.asked.size
        m.setSearch("w"); m.setSearch("wa"); m.setSearch("warm")
        until("search answered") { api.asked.size > before && m.ui.value.profiles.map { it.id } == listOf("a") }
        assertEquals(before + 1, api.asked.size, "three key presses made one ask")
        assertEquals("warm", api.asked.last().text)
    }

    @Test
    fun `offline gives one failure and Try again recovers`() {
        var failing = true
        val inner = FakeLibraryApi(listOf(entry("a")))
        val api = object : LibraryApi {
            override suspend fun list(query: LibraryQuery) = if (failing) throw LibraryException("offline") else inner.list(query)
            override suspend fun vote(id: String, install: String) = inner.vote(id, install)
        }
        val m = library(api)
        m.open()
        until("failed") { m.ui.value.failed && m.ui.value.answered }
        assertTrue(m.ui.value.profiles.isEmpty())
        failing = false
        m.retry()
        until("recovered") { !m.ui.value.failed && m.ui.value.profiles.size == 1 }
    }

    @Test
    fun `an upvote goes once per install, with an id that is made once and kept`() {
        val api = FakeLibraryApi(listOf(entry("a", votes = 4)))
        val store = MemorySettingsStore()
        val m = library(api, store)
        m.open()
        until("list") { m.ui.value.profiles.size == 1 }
        val install = m.install()
        assertEquals(LibraryModel.INSTALL_LENGTH, install.length)
        assertTrue(install.all { it in "0123456789abcdef" })
        assertEquals(install, m.install(), "the same id every time")
        assertEquals(install, library(api, store).install(), "kept across starts")
        m.vote("a")
        until("voted") { "a" in m.ui.value.confirmed } // voted also holds a vote still waiting for its answer
        assertEquals(5, m.ui.value.profiles.single().votes)
        m.vote("a")
        runBlocking { delay(100) }
        assertEquals(listOf("a" to install), api.votesSent, "a second tap sends nothing")
        assertTrue("a" in library(api, store).ui.value.voted, "remembered across starts")
    }

    @Test
    fun `an upvote that fails is flagged and can be tried again`() {
        var failing = true
        val inner = FakeLibraryApi(listOf(entry("a")))
        val api = object : LibraryApi {
            override suspend fun list(query: LibraryQuery) = inner.list(query)
            override suspend fun vote(id: String, install: String): Int = if (failing) throw LibraryException("no") else 9
        }
        val m = library(api)
        m.open()
        until("list") { m.ui.value.profiles.size == 1 }
        m.vote("a")
        until("flagged") { m.ui.value.voteFailed == "a" }
        assertTrue("a" !in m.ui.value.voted)
        failing = false
        m.vote("a")
        until("done") { "a" in m.ui.value.confirmed } // voted also holds a vote still waiting for its answer
        assertNull(m.ui.value.voteFailed)
        assertEquals(9, m.ui.value.profiles.single().votes)
    }

    @Test
    fun `an upvote shows at once and the library's own count replaces it when it answers`() {
        val gate = kotlinx.coroutines.CompletableDeferred<Int>()
        val inner = FakeLibraryApi(listOf(entry("a", votes = 4)))
        val api = object : LibraryApi {
            override suspend fun list(query: LibraryQuery) = inner.list(query)
            override suspend fun vote(id: String, install: String): Int = gate.await()
        }
        val store = MemorySettingsStore()
        val m = library(api, store)
        m.open()
        until("list") { m.ui.value.profiles.size == 1 }
        m.vote("a")
        // No waiting: the request has not been answered, yet the row already shows the upvote.
        assertTrue("a" in m.ui.value.voted, "voted straight away")
        assertEquals(5, m.ui.value.profiles.single().votes, "count one higher straight away")
        assertTrue("a" !in library(api, store).ui.value.voted, "nothing is remembered until the library has answered")
        gate.complete(7)
        until("answered") { m.ui.value.profiles.single().votes == 7 }
        assertTrue("a" in m.ui.value.voted)
        until("remembered") { "a" in library(api, store).ui.value.voted }
    }

    @Test
    fun `an upvote that does not go through is taken back and said so`() {
        val gate = kotlinx.coroutines.CompletableDeferred<Int>()
        val inner = FakeLibraryApi(listOf(entry("a", votes = 4)))
        val api = object : LibraryApi {
            override suspend fun list(query: LibraryQuery) = inner.list(query)
            override suspend fun vote(id: String, install: String): Int = gate.await()
        }
        val store = MemorySettingsStore()
        val m = library(api, store)
        m.open()
        until("list") { m.ui.value.profiles.size == 1 }
        m.vote("a")
        assertEquals(5, m.ui.value.profiles.single().votes)
        gate.completeExceptionally(LibraryException("no"))
        until("rolled back") { m.ui.value.voteFailed == "a" }
        assertEquals(4, m.ui.value.profiles.single().votes, "the count is back to what it was")
        assertTrue("a" !in m.ui.value.voted, "and the row can be upvoted again")
        assertTrue("a" !in library(api, store).ui.value.voted, "nothing was remembered")
    }

    @Test
    fun `a second press while the first upvote is on its way sends nothing more`() {
        val gate = kotlinx.coroutines.CompletableDeferred<Int>()
        val sent = ArrayList<String>()
        val inner = FakeLibraryApi(listOf(entry("a", votes = 4)))
        val api = object : LibraryApi {
            override suspend fun list(query: LibraryQuery) = inner.list(query)
            override suspend fun vote(id: String, install: String): Int { sent += id; return gate.await() }
        }
        val m = library(api)
        m.open()
        until("list") { m.ui.value.profiles.size == 1 }
        m.vote("a"); m.vote("a"); m.vote("a")
        gate.complete(5)
        // The count shows 5 at once (the press itself), so wait for the library's answer, not for the number.
        until("answered") { "a" in m.ui.value.confirmed }
        assertEquals(listOf("a"), sent)
    }

    @Test
    fun `show more adds the next page without repeating`() {
        val all = (1..45).map { entry("id$it", votes = 100 - it) }
        val api = FakeLibraryApi(all)
        val m = library(api)
        m.open()
        until("first page") { m.ui.value.profiles.size == LibraryClient.PAGE_SIZE }
        assertNotNull(m.ui.value.next)
        m.loadMore()
        until("second page") { m.ui.value.profiles.size == 40 }
        m.loadMore()
        until("last page") { m.ui.value.profiles.size == 45 }
        assertNull(m.ui.value.next)
        assertEquals(45, m.ui.value.profiles.map { it.id }.toSet().size)
    }

    @Test
    fun `closing stops the sheet and a late answer is not shown`() {
        val api = FakeLibraryApi(listOf(entry("a")), delayMs = 300)
        val m = library(api)
        m.open()
        m.close()
        runBlocking { delay(500) }
        assertFalse(m.ui.value.open)
        assertTrue(m.ui.value.profiles.isEmpty())
        assertNotEquals(true, m.ui.value.loading)
    }
}
