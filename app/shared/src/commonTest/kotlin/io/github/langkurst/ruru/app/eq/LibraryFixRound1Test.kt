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
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The first review round of the library page, in the model: the Saved list in chunks of fifty (and dropping what the library no longer has),
 * the earlier versions surviving a reload, a vote's answer reaching the rows that were loaded after it was sent, a failed Load more that can be
 * retried, an upvote that cannot be taken back, and no report for an AutoEq row. Each has a test that fails without its code.
 */
class LibraryFixRound1Test {
    private lateinit var scope: CoroutineScope

    @BeforeTest
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }

    @AfterTest
    fun tearDown() = scope.cancel()

    private fun code(name: String) = EqProfile(name, "0.3.6", "Sony", "WH-1000XM5", EqProfileCurve.Parametric(-3.0, listOf(ParametricBand(100.0, 3.0, 0.7, FilterType.LOW_SHELF)))).toCode()

    private fun entry(id: String, votes: Int = 4, source: String = "community") =
        LibraryProfile(id, "T$id", "Sony", "WH-1000XM5", null, null, votes, source, null, code(id), "2026-11-01", null, emptyList(), 1, 1, "2026-11-01", null)

    private fun until(what: String, check: () -> Boolean) = runBlocking {
        withTimeout(10_000) { while (!check()) delay(5) }
        assertTrue(check(), what)
    }

    private fun model(api: LibraryApi, store: MemorySettingsStore = MemorySettingsStore()) = LibraryModel(api, store, scope, searchPauseMs = 20)

    private fun LibraryModel.opened(rows: Int): LibraryModel {
        open()
        until("opened") { ui.value.answered && !ui.value.loading && ui.value.profiles.size == rows }
        return this
    }

    /** An api that forwards to [inner] and lets a test hold one kind of answer back. */
    private open class Forwarding(val inner: FakeLibraryApi) : LibraryApi {
        override suspend fun list(query: LibraryQuery) = inner.list(query)
        override suspend fun vote(id: String, install: String) = inner.vote(id, install)
        override suspend fun unvote(id: String, install: String) = inner.unvote(id, install)
        override suspend fun report(id: String, install: String, reason: LibraryReason) = inner.report(id, install, reason)
        override suspend fun versions(id: String) = inner.versions(id)
    }

    // ---- 1. The Saved list goes past fifty ----

    @Test
    fun `the Saved list is asked for in chunks of fifty, Show more reaches the rest, and ids the library no longer has are dropped`() {
        val ids = (1..60).map { "s%02d".format(it) }
        val gone = setOf("s03", "s20", "s41", "s55", "s60")
        val api = FakeLibraryApi(ids.filter { it !in gone }.map { entry(it) })
        val store = MemorySettingsStore().also { it.putString(LibraryModel.SAVED_KEY, ids.joinToString(",")) }
        val m = model(api, store)
        m.open()
        until("library") { m.ui.value.answered && !m.ui.value.loading }
        m.setShowSaved(true)
        until("first chunk") { m.ui.value.showSaved && !m.ui.value.loading && m.ui.value.loaded.size == 47 }
        assertEquals(ids.take(50), api.asked.last().ids, "the first fifty are asked for")
        assertEquals(57, m.ui.value.saved.size, "the three that are gone from the first chunk stop taking a place")
        assertTrue(m.ui.value.next != null, "there is more to show")
        m.loadMore()
        until("second chunk") { m.ui.value.loaded.size == 55 && !m.ui.value.loadingMore }
        assertEquals(ids.drop(50), api.asked.last().ids, "the rest are asked for next, the pruned ones not skipped or repeated")
        assertEquals(ids.filter { it !in gone }, m.ui.value.saved)
        assertNull(m.ui.value.next, "nothing left: no Show more")
        assertEquals(ids.filter { it !in gone }, store.getString(LibraryModel.SAVED_KEY)!!.split(','), "and the pruned list is what is kept")
        assertEquals(55, m.ui.value.profiles.size)
    }

    @Test
    fun `nothing is dropped from the Saved list when the library could not be reached`() {
        val ids = (1..5).map { "s$it" }
        val store = MemorySettingsStore().also { it.putString(LibraryModel.SAVED_KEY, ids.joinToString(",")) }
        val m = model(FakeLibraryApi(emptyList(), failWith = LibraryException("offline")), store)
        m.setShowSaved(true)
        until("failed") { m.ui.value.failed }
        assertEquals(ids, m.ui.value.saved)
        assertEquals(ids.joinToString(","), store.getString(LibraryModel.SAVED_KEY))
    }

    // ---- 3. The earlier versions never stay on Loading ----

    @Test
    fun `earlier versions still arrive when the list is loaded again while they are being fetched`() {
        val inner = FakeLibraryApi(listOf(entry("a")), versionsOf = mapOf("a" to listOf(LibraryVersion(1, code("v1"), "2026-11-12T20:05:00Z"))))
        val gate = CompletableDeferred<Unit>()
        val api = object : Forwarding(inner) {
            override suspend fun versions(id: String): List<LibraryVersion> { gate.await(); return super.versions(id) }
        }
        val m = model(api).opened(1)
        m.toggleVersions("a")
        assertTrue(m.ui.value.versionLists["a"]!!.loading)
        m.setSort(LibrarySort.NEW)
        until("reloaded") { m.ui.value.answered && !m.ui.value.loading && inner.asked.last().sort == LibrarySort.NEW }
        gate.complete(Unit)
        until("versions shown") { m.ui.value.versionLists["a"]?.items?.size == 2 }
        val list = m.ui.value.versionLists["a"]!!
        assertFalse(list.loading)
        assertFalse(list.failed)
        assertTrue(list.open)
    }

    // ---- 4. A vote's answer reaches rows loaded after it was sent ----

    @Test
    fun `an upvote answered after the list was loaded again shows the library's count in the new rows`() {
        val inner = FakeLibraryApi(listOf(entry("a", votes = 4)))
        val gate = CompletableDeferred<Unit>()
        val api = object : Forwarding(inner) {
            override suspend fun vote(id: String, install: String): Int { gate.await(); return super.vote(id, install) }
        }
        val m = model(api).opened(1)
        m.vote("a")
        m.setSort(LibrarySort.NEW)
        until("reloaded") { m.ui.value.answered && !m.ui.value.loading && inner.asked.last().sort == LibrarySort.NEW && m.ui.value.loaded.size == 1 }
        gate.complete(Unit)
        until("count applied") { "a" in m.ui.value.confirmed && m.ui.value.loaded.single().votes == 5 }
        assertEquals(5, m.ui.value.profiles.single().votes)
    }

    @Test
    fun `an upvote taken back, answered after the list was loaded again, shows the library's count in the new rows`() {
        val install = "0".repeat(LibraryModel.INSTALL_LENGTH)
        val inner = FakeLibraryApi(listOf(entry("a", votes = 4)))
        runBlocking { inner.vote("a", install) }
        val gate = CompletableDeferred<Unit>()
        val api = object : Forwarding(inner) {
            override suspend fun unvote(id: String, install: String): Int { gate.await(); return super.unvote(id, install) }
        }
        val store = MemorySettingsStore().also {
            it.putString(LibraryModel.INSTALL_KEY, install)
            it.putString(LibraryModel.VOTED_KEY, "a")
        }
        val m = model(api, store).opened(1)
        assertEquals(5, m.ui.value.loaded.single().votes)
        m.unvote("a")
        m.setSort(LibrarySort.NEW)
        until("reloaded") { m.ui.value.answered && !m.ui.value.loading && inner.asked.last().sort == LibrarySort.NEW && m.ui.value.loaded.size == 1 }
        gate.complete(Unit)
        until("count applied") { "a" !in m.ui.value.confirmed && m.ui.value.loaded.single().votes == 4 }
        assertEquals(4, m.ui.value.profiles.single().votes)
    }

    // ---- Load more can be tried again ----

    @Test
    fun `a Load more that failed keeps the rows, says so on its own, and works when tried again`() {
        val inner = FakeLibraryApi((1..25).map { entry("r%02d".format(it), votes = 100 - it) })
        var fail = true
        val api = object : Forwarding(inner) {
            override suspend fun list(query: LibraryQuery): LibraryPage {
                if (query.cursor != null && fail) throw LibraryException("offline")
                return super.list(query)
            }
        }
        val m = model(api).opened(20)
        m.loadMore()
        until("failed") { m.ui.value.moreFailed }
        assertEquals(20, m.ui.value.profiles.size, "the rows already there stay")
        assertFalse(m.ui.value.failed, "the page itself did not fail")
        assertTrue(m.ui.value.next != null, "the same page can be asked for again")
        fail = false
        m.loadMore()
        until("rows") { m.ui.value.profiles.size == 25 }
        assertFalse(m.ui.value.moreFailed)
        assertNull(m.ui.value.next)
    }

    // ---- 6. An upvote that cannot be taken back (an old server answers 404) ----

    @Test
    fun `an upvote the server cannot take back says so once on its row, stays voted and remembered, and can be tried again`() {
        val inner = FakeLibraryApi(listOf(entry("a")))
        var tries = 0
        val api = object : Forwarding(inner) {
            override suspend fun unvote(id: String, install: String): Int { tries++; throw LibraryException("HTTP 404") }
        }
        val store = MemorySettingsStore()
        val m = model(api, store).opened(1)
        m.vote("a")
        until("voted") { "a" in m.ui.value.confirmed && m.ui.value.pending.isEmpty() }
        m.toggleVote("a")
        until("failed") { m.ui.value.unvoteFailed == "a" }
        assertEquals(1, tries)
        assertTrue("a" in m.ui.value.voted, "the row is back to voted")
        assertTrue(m.ui.value.removing.isEmpty())
        assertNull(m.ui.value.notice, "no second message anywhere else")
        assertEquals("a", store.getString(LibraryModel.VOTED_KEY), "what is remembered is untouched")
        assertEquals(5, m.ui.value.profiles.single().votes)
        m.toggleVote("a")
        until("asked again") { tries == 2 }
        until("failed again") { m.ui.value.unvoteFailed == "a" && m.ui.value.removing.isEmpty() }
        assertTrue("a" in m.ui.value.voted)
    }

    // ---- Nits ----

    @Test
    fun `an AutoEq row is never reported`() {
        val api = FakeLibraryApi(listOf(entry("a", source = "autoeq"), entry("b")))
        val m = model(api).opened(2)
        m.report("a", LibraryReason.SPAM)
        runBlocking { delay(150) }
        assertTrue(api.reportsSent.isEmpty(), "nothing is sent for an AutoEq row")
        assertTrue(m.ui.value.reporting.isEmpty() && m.ui.value.reported.isEmpty())
        assertNull(m.ui.value.notice)
        m.report("b", LibraryReason.SPAM)
        until("sent") { api.reportsSent.size == 1 }
    }
}
