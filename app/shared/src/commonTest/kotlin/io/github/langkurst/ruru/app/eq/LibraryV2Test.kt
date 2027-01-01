package io.github.langkurst.ruru.app.eq

import io.github.langkurst.ruru.app.settings.MemorySettingsStore
import io.github.langkurst.ruru.dsp.EqProfile
import io.github.langkurst.ruru.dsp.EqProfileCurve
import io.github.langkurst.ruru.dsp.FilterType
import io.github.langkurst.ruru.dsp.ParametricBand
import kotlinx.coroutines.CompletableDeferred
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
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The second version of the library in the app: the new list fields, the sort tabs, tags and uploaders in the request, taking an upvote back,
 * reports, the Saved list, hiding a row, and the earlier versions. Every behaviour has a test that fails without it.
 */
class LibraryV2Test {
    private lateinit var scope: CoroutineScope

    @BeforeTest
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }

    @AfterTest
    fun tearDown() = scope.cancel()

    private val markA = "3f9a1c0d7b2e4a65c8d1e0f3a4b5c6d7"
    private val markB = "9c4e2b7a1d5f08364ae9c1b2d3e4f5a6"

    private fun code(name: String) = EqProfile(name, "0.3.5", "Sony", "WH-1000XM5", EqProfileCurve.Parametric(-3.0, listOf(ParametricBand(100.0, 3.0, 0.7, FilterType.LOW_SHELF)))).toCode()

    private fun entry(id: String, votes: Int = 4, mark: String? = null, tags: List<String> = emptyList(), created: String = "2026-11-01", name: String? = null) =
        LibraryProfile(id, "T$id", "Sony", "WH-1000XM5", null, null, votes, "community", null, code(id), created, name, tags, 1, 1, created, mark)

    private fun until(what: String, check: () -> Boolean) = runBlocking {
        withTimeout(10_000) { while (!check()) delay(5) }
        assertTrue(check(), what)
    }

    private fun model(api: LibraryApi, store: MemorySettingsStore = MemorySettingsStore()) = LibraryModel(api, store, scope, searchPauseMs = 20)

    /** The rows are loaded and the model is idle. */
    private fun LibraryModel.opened(rows: Int): LibraryModel {
        open()
        until("opened") { ui.value.answered && !ui.value.loading && ui.value.profiles.size == rows }
        return this
    }

    // ---- reading the new fields

    private fun json(item: String) = """{"profiles":[$item],"next":null}"""

    private fun item(extra: String, id: String = "p1") =
        """{"id":"$id","title":"Warm","code":"${code("Warm")}","votes":12,"source":"community"${extra.replace('\'', '"')}}"""

    @Test
    fun `the new list fields are read`() {
        val p = LibraryClient.parsePage(json(item(",'name':'Aroha','tags':['warm','vocals'],'version':3,'versions':3,'updatedAt':'2026-12-01T10:00:00Z','mark':'$markA'")))!!.profiles.single()
        assertEquals("Aroha", p.name)
        assertEquals(listOf("warm", "vocals"), p.tags)
        assertEquals(3, p.version)
        assertEquals(3, p.versions)
        assertEquals("2026-12-01T10:00:00Z", p.updatedAt)
        assertEquals(markA, p.mark)
        assertEquals("Aroha", p.sharedBy)
    }

    @Test
    fun `a library page from an older server still reads, with plain defaults`() {
        val p = LibraryClient.parsePage(json(item("")))!!.profiles.single()
        assertNull(p.name)
        assertEquals(emptyList(), p.tags)
        assertEquals(1, p.version)
        assertEquals(1, p.versions)
        assertNull(p.mark)
        assertNull(p.updatedAt)
    }

    @Test
    fun `hostile new fields are cleaned and never break the row`() {
        val long = "N".repeat(200)
        val p = LibraryClient.parsePage(
            json(item(",'name':'$long','tags':['warm','WARM','rude word','bass','vocals','gaming','films'],'version':'x','versions':-5,'mark':'not-a-mark','updatedAt':5")),
        )!!.profiles.single()
        assertEquals(32, p.name!!.length)
        // Only tags the app knows, each once, at most three: a free-text tag would have no translation.
        assertEquals(listOf("warm", "bass", "vocals"), p.tags)
        assertEquals(1, p.version)
        assertEquals(1, p.versions)
        assertNull(p.mark)
        assertNull(p.updatedAt)
        // Tags that are not a list at all, and a mark of the wrong length, are just left out.
        val q = LibraryClient.parsePage(json(item(",'tags':'bass','mark':'3f9a','version':50000")))!!.profiles.single()
        assertEquals(emptyList(), q.tags)
        assertNull(q.mark)
        assertEquals(9999, q.version)
        // An AutoEq row has an empty mark.
        assertNull(LibraryClient.parsePage(json(item(",'mark':''")))!!.profiles.single().mark)
    }

    @Test
    fun `the earlier versions are read, bad ones skipped`() {
        val c = code("v")
        val text = """{"versions":[{"version":3,"code":"$c","createdAt":"2026-12-01T10:00:00Z"},{"version":"2","code":"$c"},{"version":2,"code":"nope"},{"version":1,"code":"$c"},5]}"""
        val list = LibraryClient.parseVersions(text)!!
        assertEquals(listOf(3, 1), list.map { it.version })
        assertEquals("2026-12-01", LibraryClient.dateOf(list[0].createdAt))
        assertNull(list[1].createdAt)
        assertNull(LibraryClient.parseVersions("<html>"))
        assertNull(LibraryClient.parseVersions("""{"profiles":[]}"""))
    }

    // ---- asking

    @Test
    fun `each sort tab is sent as its own word, and top is the default`() {
        assertEquals(listOf("top", "trending", "new", "week"), LibrarySort.entries.map { it.wire })
        assertEquals("sort=trending&limit=20", LibraryQuery(sort = LibrarySort.TRENDING).toQueryString())
        assertEquals("sort=week&limit=20", LibraryQuery(sort = LibrarySort.WEEK).toQueryString())
        assertEquals("sort=top&limit=20", LibraryQuery().toQueryString())
        assertEquals(listOf(LibrarySort.TOP, LibrarySort.NEW), LibrarySort.SHOWN, "the page shows the two a small library can fill")
    }

    @Test
    fun `a tag and an uploader are sent, and only a valid one`() {
        assertEquals("tag=bass&from=p1&sort=top&limit=20", LibraryQuery(tag = "bass", from = "p1").toQueryString())
        assertEquals("sort=top&limit=20", LibraryQuery(tag = "free text", from = "no id").toQueryString())
    }

    @Test
    fun `the Saved list asks for its ids and nothing else, at most fifty`() {
        assertEquals("ids=a%2Cb%2Cc&limit=3", LibraryQuery(ids = listOf("a", "b", "c"), maker = "Sony", tag = "bass", sort = LibrarySort.NEW).toQueryString())
        val many = (1..80).map { "id$it" }
        val q = LibraryQuery(ids = many).toQueryString()
        assertTrue(q.endsWith("&limit=50"), q)
        assertEquals(50, q.substringAfter("ids=").substringBefore("&").split("%2C").size)
        assertEquals("https://ruru-app.pages.dev/api/versions?id=p1", LibraryClient.versionsUrl("p1"))
        assertEquals("https://ruru-app.pages.dev/eq/#p=p1", LibraryClient.profileLink("p1"))
    }

    @Test
    fun `More from an uploader lifts the headphone narrowing, a tag and a sort ride along`() {
        val q = BrowseFilter.query("Bose", "QuietComfort", allHeadphones = false, text = "", sort = LibrarySort.NEW, tag = "warm", from = "p1")
        assertNull(q.maker)
        assertNull(q.model)
        assertEquals("p1", q.from)
        assertEquals("warm", q.tag)
        assertEquals(LibrarySort.NEW, q.sort)
        assertEquals("Bose", BrowseFilter.query("Bose", "QuietComfort", false, "").maker)
    }

    @Test
    fun `unvote, report and versions are one request each, to their own addresses`() = runBlocking {
        class Rec : LibraryTransport {
            val gets = ArrayList<String>()
            val posts = ArrayList<Pair<String, String>>()
            var answer = """{"votes":3,"removed":true}"""
            override fun get(url: String, maxBytes: Int): String { gets += url; return """{"versions":[{"version":1,"code":"${code("a")}"}]}""" }
            override fun post(url: String, json: String, maxBytes: Int): String { posts += url to json; return answer }
        }
        val t = Rec()
        val api = TransportLibraryApi(t)
        assertEquals(3, api.unvote("p1", "abc"))
        assertEquals("https://ruru-app.pages.dev/api/unvote" to """{"id":"p1","install":"abc"}""", t.posts.last())
        t.answer = """{"ok":true}"""
        api.report("p1", "abc", LibraryReason.SPAM)
        assertEquals("https://ruru-app.pages.dev/api/report" to """{"id":"p1","install":"abc","reason":"spam"}""", t.posts.last())
        assertEquals(1, api.versions("p1").size)
        assertEquals("https://ruru-app.pages.dev/api/versions?id=p1", t.gets.single())
        // Answers that are not what was asked for are failures, not silent successes.
        t.answer = """{"ok":false}"""
        assertFailsWith<LibraryException> { api.report("p1", "abc", LibraryReason.NAME) }
        t.answer = """{"votes":"x"}"""
        assertFailsWith<LibraryException> { api.unvote("p1", "abc") }
        assertEquals(listOf("name", "sound", "spam"), LibraryReason.entries.map { it.wire })
    }

    // ---- taking an upvote back

    @Test
    fun `an upvote can be taken back, shows at once, and the library's count replaces the guess`() {
        val inner = FakeLibraryApi(listOf(entry("a", 4)))
        val gate = CompletableDeferred<Int>()
        val api = object : LibraryApi {
            override suspend fun list(query: LibraryQuery) = inner.list(query)
            override suspend fun vote(id: String, install: String) = inner.vote(id, install)
            override suspend fun unvote(id: String, install: String): Int { inner.unvote(id, install); return gate.await() }
        }
        val store = MemorySettingsStore()
        val m = model(api, store).opened(1)
        m.toggleVote("a")
        until("voted") { "a" in m.ui.value.confirmed }
        assertEquals(5, m.ui.value.profiles.single().votes)
        m.toggleVote("a")
        // Before the library has answered: shown as taken back, one lower, not yet forgotten on disk.
        until("removing") { "a" in m.ui.value.removing }
        assertFalse("a" in m.ui.value.voted)
        assertEquals(4, m.ui.value.profiles.single().votes)
        assertTrue("a" in LibraryModel(api, store, scope).ui.value.voted, "still remembered until the library says so")
        gate.complete(4)
        until("forgotten") { "a" !in m.ui.value.confirmed && m.ui.value.removing.isEmpty() }
        assertEquals(4, m.ui.value.profiles.single().votes)
        assertFalse("a" in LibraryModel(api, store, scope).ui.value.voted, "forgotten on disk once the library took it back")
    }

    @Test
    fun `an upvote that cannot be taken back goes back to voted, says so, and stays remembered`() {
        val inner = FakeLibraryApi(listOf(entry("a", 4)))
        val api = object : LibraryApi {
            override suspend fun list(query: LibraryQuery) = inner.list(query)
            override suspend fun vote(id: String, install: String) = inner.vote(id, install)
            override suspend fun unvote(id: String, install: String): Int = throw LibraryException("no")
        }
        val store = MemorySettingsStore()
        val m = model(api, store).opened(1)
        m.vote("a")
        until("voted") { "a" in m.ui.value.confirmed }
        m.unvote("a")
        until("failed") { m.ui.value.unvoteFailed == "a" }
        assertTrue("a" in m.ui.value.voted)
        assertEquals(5, m.ui.value.profiles.single().votes, "back to the library's figure with the vote in")
        assertTrue("a" in LibraryModel(api, store, scope).ui.value.voted)
        // Any other failure (not a LibraryException) rolls back the same way.
        val boom = object : LibraryApi {
            override suspend fun list(query: LibraryQuery) = inner.list(query)
            override suspend fun vote(id: String, install: String) = inner.vote(id, install)
            override suspend fun unvote(id: String, install: String): Int = throw IllegalStateException("boom")
        }
        val m2 = model(boom, MemorySettingsStore()).opened(1)
        m2.vote("a"); until("voted2") { "a" in m2.ui.value.confirmed }
        m2.unvote("a"); until("failed2") { m2.ui.value.unvoteFailed == "a" }
        assertTrue("a" in m2.ui.value.voted)
    }

    @Test
    fun `reloading the list while a vote is being taken back, then failing, leaves the library's figure`() {
        val inner = FakeLibraryApi(listOf(entry("a", 4)))
        val gate = CompletableDeferred<Int>()
        val api = object : LibraryApi {
            override suspend fun list(query: LibraryQuery) = inner.list(query)
            override suspend fun vote(id: String, install: String) = inner.vote(id, install)
            override suspend fun unvote(id: String, install: String): Int = gate.await()
        }
        val m = model(api).opened(1)
        m.vote("a"); until("voted") { "a" in m.ui.value.confirmed }
        m.unvote("a"); until("removing") { "a" in m.ui.value.removing }
        m.setAllHeadphones(true); until("reloaded") { m.ui.value.answered && !m.ui.value.loading }
        gate.completeExceptionally(LibraryException("no"))
        until("failed") { m.ui.value.unvoteFailed == "a" }
        assertEquals(5, m.ui.value.profiles.single().votes)
        assertTrue("a" in m.ui.value.voted)
    }

    @Test
    fun `a second tap while the first is still on its way sends nothing, and an unvote of an unvoted row sends nothing`() {
        val inner = FakeLibraryApi(listOf(entry("a", 4)))
        val gate = CompletableDeferred<Int>()
        val api = object : LibraryApi {
            override suspend fun list(query: LibraryQuery) = inner.list(query)
            override suspend fun vote(id: String, install: String): Int { inner.vote(id, install); return gate.await() }
            override suspend fun unvote(id: String, install: String): Int = inner.unvote(id, install)
        }
        val m = model(api).opened(1)
        m.unvote("a")
        runBlocking { delay(80) }
        assertEquals(0, inner.unvotesSent.size, "nothing to take back")
        m.toggleVote("a")
        until("pending") { "a" in m.ui.value.pending }
        m.toggleVote("a"); m.toggleVote("a")
        runBlocking { delay(80) }
        assertEquals(1, inner.votesSent.size)
        assertEquals(0, inner.unvotesSent.size, "a tap during the vote is not an unvote")
        gate.complete(5)
        until("confirmed") { "a" in m.ui.value.confirmed }
        m.toggleVote("a")
        // The row shows "not voted" before the library has answered, and a tap is ignored until it has: wait for the answer.
        until("unvoted") { "a" !in m.ui.value.voted && "a" !in m.ui.value.removing && inner.unvotesSent.size == 1 }
        m.toggleVote("a")
        until("voted again") { "a" in m.ui.value.confirmed }
        assertEquals(2, inner.votesSent.size, "voting again after taking it back works")
    }

    // ---- reports

    @Test
    fun `a profile is reported once, and not again from this install even after a restart`() {
        val inner = FakeLibraryApi(listOf(entry("a")))
        val store = MemorySettingsStore()
        val m = model(inner, store).opened(1)
        m.report("a", LibraryReason.SOUND)
        until("reported") { "a" in m.ui.value.reported && m.ui.value.notice == LibraryNotice.REPORTED }
        m.report("a", LibraryReason.SPAM)
        runBlocking { delay(80) }
        assertEquals(1, inner.reportsSent.size)
        assertEquals(LibraryReason.SOUND, inner.reportsSent.single().third)
        val again = model(inner, store).opened(1)
        again.report("a", LibraryReason.NAME)
        runBlocking { delay(80) }
        assertEquals(1, inner.reportsSent.size, "remembered across a restart")
    }

    @Test
    fun `a report that did not go through is said so and can be sent again`() {
        var failing = true
        val inner = FakeLibraryApi(listOf(entry("a")))
        val api = object : LibraryApi {
            override suspend fun list(query: LibraryQuery) = inner.list(query)
            override suspend fun vote(id: String, install: String) = inner.vote(id, install)
            override suspend fun report(id: String, install: String, reason: LibraryReason) { if (failing) throw LibraryException("no") else inner.report(id, install, reason) }
        }
        val m = model(api).opened(1)
        m.report("a", LibraryReason.NAME)
        until("failed") { m.ui.value.notice == LibraryNotice.REPORT_FAILED }
        assertFalse("a" in m.ui.value.reported)
        failing = false
        m.report("a", LibraryReason.NAME)
        until("sent") { "a" in m.ui.value.reported && inner.reportsSent.size == 1 }
    }

    // ---- saved and hidden

    @Test
    fun `saved profiles are kept newest first, across a restart, and the Saved list asks for exactly them`() {
        val inner = FakeLibraryApi(listOf(entry("a"), entry("b"), entry("c")))
        val store = MemorySettingsStore()
        val m = model(inner, store).opened(3)
        m.toggleSaved("a"); m.toggleSaved("c")
        assertEquals(listOf("c", "a"), m.ui.value.saved)
        assertEquals(listOf("c", "a"), model(inner, store).ui.value.saved, "kept in the settings")
        m.setShowSaved(true)
        // on a busy runner an older, unfiltered ask can still be in flight, so wait for the one that names the saved ids
        until("saved list") { m.ui.value.showSaved && m.ui.value.profiles.size == 2 && inner.asked.lastOrNull()?.ids == listOf("c", "a") }
        assertEquals(listOf("c", "a"), inner.asked.last().ids)
        assertEquals(listOf("c", "a"), m.ui.value.profiles.map { it.id }, "in the order they were saved")
        m.toggleSaved("c")
        assertEquals(listOf("a"), m.ui.value.profiles.map { it.id }, "removing from Saved takes the row out at once")
        assertEquals(listOf("a"), model(inner, store).ui.value.saved)
    }

    @Test
    fun `an empty Saved list asks the library nothing`() {
        val inner = FakeLibraryApi(listOf(entry("a")))
        val m = model(inner).opened(1)
        val before = inner.asked.size
        m.setShowSaved(true)
        until("answered") { m.ui.value.showSaved && m.ui.value.answered && !m.ui.value.loading }
        assertEquals(before, inner.asked.size)
        assertEquals(emptyList(), m.ui.value.profiles)
    }

    @Test
    fun `a hidden row is left out, hidden stays after a restart, Undo brings it back and Show hidden shows it`() {
        val inner = FakeLibraryApi(listOf(entry("a"), entry("b")))
        val store = MemorySettingsStore()
        val m = model(inner, store).opened(2)
        m.hide("a")
        assertEquals(listOf("b"), m.ui.value.profiles.map { it.id })
        assertEquals(1, m.ui.value.hiddenCount)
        assertEquals(LibraryNotice.HIDDEN, m.ui.value.notice)
        val restarted = model(inner, store).opened(1)
        assertEquals(listOf("b"), restarted.ui.value.profiles.map { it.id }, "hidden rows stay hidden")
        m.setShowHidden(true)
        assertEquals(listOf("a", "b"), m.ui.value.profiles.map { it.id })
        m.setShowHidden(false)
        m.undoHide()
        assertEquals(listOf("a", "b"), m.ui.value.profiles.map { it.id })
        assertNull(m.ui.value.notice)
        assertEquals(0, model(inner, store).opened(2).ui.value.hiddenCount, "Undo is remembered too")
    }

    // ---- what is asked

    @Test
    fun `a sort tab, a tag and More from an uploader each ask the library, and opening starts clean`() {
        val inner = FakeLibraryApi(listOf(entry("a", mark = markA, tags = listOf("bass"), name = "Aroha"), entry("b", mark = markB, tags = listOf("warm"), name = "Sam")))
        val m = model(inner).opened(2)
        m.setSort(LibrarySort.NEW)
        until("sorted") { inner.asked.last().sort == LibrarySort.NEW && !m.ui.value.loading }
        m.setSort(LibrarySort.NEW)
        val n = inner.asked.size
        runBlocking { delay(60) }
        assertEquals(n, inner.asked.size, "choosing the same tab again asks nothing")
        m.setTag("bass")
        until("tagged") { inner.asked.last().tag == "bass" && !m.ui.value.loading }
        assertEquals(listOf("a"), m.ui.value.profiles.map { it.id })
        assertEquals(LibrarySort.NEW, inner.asked.last().sort, "the tab is kept")
        m.setTag("free text")
        until("untagged") { inner.asked.last().tag == null && !m.ui.value.loading }
        m.setFrom("b", "Sam")
        until("owner") { inner.asked.last().from == "b" && !m.ui.value.loading }
        assertEquals(listOf("b"), m.ui.value.profiles.map { it.id })
        assertEquals("Sam", m.ui.value.fromName)
        m.clearFilters()
        until("cleared") { inner.asked.last().from == null && m.ui.value.from == null && !m.ui.value.loading }
        m.setTag("warm"); until("t2") { m.ui.value.tag == "warm" && !m.ui.value.loading }
        m.close(); m.open()
        until("fresh") { m.ui.value.answered && m.ui.value.tag == null && m.ui.value.sort == LibrarySort.TOP && m.ui.value.from == null }
        assertEquals("top", inner.asked.last().sort.wire)
    }

    @Test
    fun `only the tags in the list are offered, and every tag while some of it is not loaded`() {
        val sony = listOf(entry("a", tags = listOf("bass")), entry("b", tags = listOf("warm", "metal")))
        val other = entry("c", tags = listOf("gaming")).copy(maker = "Bose", model = "QuietComfort 45")
        val general = entry("g", tags = listOf("vocals")).copy(maker = "Any", model = "All headphones")
        val m = model(FakeLibraryApi(sony + other + general)).also { it.setHeadphones("Sony", "WH-1000XM5") }.opened(2)
        assertEquals(setOf("bass", "warm", "metal", "vocals"), m.ui.value.tagsHere, "both groups of the narrowed list count, and no other headphones")
        // A tag or search words leave the offer as it was: the other tags are still one press away.
        m.setTag("bass")
        until("tagged") { m.ui.value.profiles.size == 1 && !m.ui.value.loading }
        assertEquals(setOf("bass", "warm", "metal", "vocals"), m.ui.value.tagsHere)
        // Another list first seen through a tag may hold any of them.
        m.setAllHeadphones(true)
        until("all, tagged") { m.ui.value.allHeadphones && !m.ui.value.loading }
        assertEquals(LibraryTags.ALL.toSet(), m.ui.value.tagsHere)
        m.setTag(null)
        until("all") { m.ui.value.profiles.size == 4 && !m.ui.value.loading }
        assertEquals(setOf("bass", "warm", "metal", "vocals", "gaming"), m.ui.value.tagsHere)
        // More to load: every tag, until the last page is in.
        val long = model(FakeLibraryApi((1..25).map { entry("r%02d".format(it), votes = 100 - it, tags = if (it == 25) listOf("disco") else emptyList()) })).opened(20)
        assertEquals(LibraryTags.ALL.toSet(), long.ui.value.tagsHere)
        long.loadMore()
        until("the rest") { long.ui.value.profiles.size == 25 }
        assertEquals(setOf("disco"), long.ui.value.tagsHere)
    }

    @Test
    fun `the earlier versions are fetched once when opened, kept when closed, and a failure can be retried`() {
        val v = listOf(LibraryVersion(2, code("v2"), "2026-11-21T09:30:00Z"), LibraryVersion(1, code("v1"), "2026-11-12T20:05:00Z"))
        val p = entry("a").copy(version = 3, versions = 3)
        var failing = true
        val inner = FakeLibraryApi(listOf(p), versionsOf = mapOf("a" to v))
        val api = object : LibraryApi {
            override suspend fun list(query: LibraryQuery) = inner.list(query)
            override suspend fun vote(id: String, install: String) = inner.vote(id, install)
            override suspend fun versions(id: String): List<LibraryVersion> = if (failing) throw LibraryException("no") else inner.versions(id)
        }
        val m = model(api).opened(1)
        m.toggleVersions("a")
        until("failed") { m.ui.value.versionLists["a"]?.failed == true }
        failing = false
        m.retryVersions("a")
        until("loaded") { m.ui.value.versionLists["a"]?.items?.isNotEmpty() == true }
        assertEquals(listOf(3, 2, 1), m.ui.value.versionLists.getValue("a").items.map { it.version }, "the latest comes first, then the earlier ones")
        m.toggleVersions("a")
        assertFalse(m.ui.value.versionLists.getValue("a").open)
        m.toggleVersions("a")
        assertTrue(m.ui.value.versionLists.getValue("a").open)
        runBlocking { delay(100) }
        assertEquals(1, inner.versionsAsked.size, "kept after the first answer")
    }

    // ---- the stand-in library

    @Test
    fun `the stand-in library answers the way the real one does for week, trending, tags, one person and ids`() = runBlocking {
        val api = FakeLibraryApi(
            listOf(entry("old", 50, created = "2026-10-01"), entry("fresh", 5, created = "2026-12-01", tags = listOf("bass")), entry("fresher", 9, created = "2026-12-02", mark = markA, name = "Aroha")),
            weekFrom = "2026-11-26",
        )
        assertEquals(listOf("fresher", "fresh"), api.list(LibraryQuery(sort = LibrarySort.WEEK)).profiles.map { it.id })
        assertEquals(listOf("old", "fresher", "fresh"), api.list(LibraryQuery(sort = LibrarySort.TRENDING)).profiles.map { it.id })
        assertEquals(listOf("fresher", "fresh", "old"), api.list(LibraryQuery(sort = LibrarySort.NEW)).profiles.map { it.id })
        assertEquals(listOf("fresh"), api.list(LibraryQuery(tag = "bass")).profiles.map { it.id })
        assertEquals(listOf("fresher"), api.list(LibraryQuery(from = "fresher")).profiles.map { it.id })
        assertEquals(setOf("old", "fresh"), api.list(LibraryQuery(ids = listOf("old", "fresh", "nope"))).profiles.map { it.id }.toSet())
        // Votes are kept per install, so a vote and taking it back give the figures the real library would.
        assertEquals(10, api.vote("fresher", "i1"))
        assertEquals(10, api.vote("fresher", "i1"))
        assertEquals(9, api.unvote("fresher", "i1"))
    }
}
