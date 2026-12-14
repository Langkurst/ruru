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
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The second review round of the library page, in the model: a Saved list that changes while it is being shown (the cursor must not shift and
 * nothing that was never asked for may be dropped), an older list answer that must not put an old upvote count back, and a server that
 * repeats its cursor. Each has a test that fails without its code.
 */
class LibraryFixRound2Test {
    private lateinit var scope: CoroutineScope

    @BeforeTest
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }

    @AfterTest
    fun tearDown() = scope.cancel()

    private fun code(name: String) = EqProfile(name, "0.3.6", "Sony", "WH-1000XM5", EqProfileCurve.Parametric(-3.0, listOf(ParametricBand(100.0, 3.0, 0.7, FilterType.LOW_SHELF)))).toCode()

    private fun entry(id: String, votes: Int = 4) =
        LibraryProfile(id, "T$id", "Sony", "WH-1000XM5", null, null, votes, "community", null, code(id), "2026-11-01", null, emptyList(), 1, 1, "2026-11-01", null)

    private fun until(what: String, check: () -> Boolean) = runBlocking {
        withTimeout(10_000) { while (!check()) delay(5) }
        assertTrue(check(), what)
    }

    private fun model(api: LibraryApi, store: MemorySettingsStore = MemorySettingsStore()) = LibraryModel(api, store, scope, searchPauseMs = 20)

    private open class Forwarding(val inner: FakeLibraryApi) : LibraryApi {
        override suspend fun list(query: LibraryQuery) = inner.list(query)
        override suspend fun vote(id: String, install: String) = inner.vote(id, install)
        override suspend fun unvote(id: String, install: String) = inner.unvote(id, install)
        override suspend fun report(id: String, install: String, reason: LibraryReason) = inner.report(id, install, reason)
        override suspend fun versions(id: String) = inner.versions(id)
    }

    private fun ids51() = (1..51).map { "s%03d".format(it) }

    @Test
    fun `unsaving a profile in the first fifty does not hide the fifty-first when Show more is pressed`() {
        val ids = ids51()
        val api = FakeLibraryApi(ids.map { entry(it) })
        val store = MemorySettingsStore().also { it.putString(LibraryModel.SAVED_KEY, ids.joinToString(",")) }
        val m = model(api, store)
        m.open()
        until("library") { m.ui.value.answered && !m.ui.value.loading }
        m.setShowSaved(true)
        until("first chunk") { m.ui.value.showSaved && !m.ui.value.loading && m.ui.value.loaded.size == 50 }
        assertEquals("50", m.ui.value.next)
        m.toggleSaved("s003")
        m.loadMore()
        until("fifty-first shown") { m.ui.value.profiles.any { it.id == "s051" } }
        assertEquals(listOf("s051"), api.asked.last().ids, "only the one that was not asked for yet")
        assertNull(m.ui.value.next)
        assertEquals(50, m.ui.value.saved.size)
        assertEquals(ids.filter { it != "s003" }, store.getString(LibraryModel.SAVED_KEY)!!.split(','))
    }

    @Test
    fun `an empty ids ask is never sent, whatever is unsaved`() {
        val ids = ids51()
        val api = FakeLibraryApi(ids.map { entry(it) })
        val store = MemorySettingsStore().also { it.putString(LibraryModel.SAVED_KEY, ids.joinToString(",")) }
        val m = model(api, store)
        m.open()
        until("library") { m.ui.value.answered && !m.ui.value.loading }
        m.setShowSaved(true)
        until("first chunk") { m.ui.value.showSaved && !m.ui.value.loading && m.ui.value.loaded.size == 50 }
        m.toggleSaved("s051")
        m.loadMore()
        until("ended") { m.ui.value.next == null && !m.ui.value.loadingMore }
        // The one library ask from open() has no ids; every ask after Saved was switched on has some.
        assertTrue(api.asked.drop(1).all { it.ids.isNotEmpty() }, "no ask for nothing: ${api.asked.drop(1).map { it.ids.size }}")
        assertEquals(2, api.asked.size, "and nothing was asked for the last chunk, because nothing in it is saved any more")
    }

    @Test
    fun `unsaving while the Saved list is loading never drops the one that was not asked for`() {
        val ids = ids51()
        val inner = FakeLibraryApi(ids.map { entry(it) })
        val gate = CompletableDeferred<Unit>()
        var hold = false
        val api = object : Forwarding(inner) {
            override suspend fun list(query: LibraryQuery): LibraryPage {
                val page = super.list(query)
                if (hold && query.ids.isNotEmpty()) gate.await()
                return page
            }
        }
        val store = MemorySettingsStore().also { it.putString(LibraryModel.SAVED_KEY, ids.joinToString(",")) }
        val m = model(api, store)
        m.open()
        until("library") { m.ui.value.answered && !m.ui.value.loading }
        hold = true
        m.setShowSaved(true)
        until("asked") { inner.asked.size == 2 }
        m.toggleSaved("s003")
        gate.complete(Unit)
        until("answered") { m.ui.value.showSaved && !m.ui.value.loading && m.ui.value.loaded.isNotEmpty() }
        assertTrue("s051" in m.ui.value.saved, "s051 was never asked for, so it stays")
        assertEquals(50, m.ui.value.saved.size)
        assertEquals(50, store.getString(LibraryModel.SAVED_KEY)!!.split(',').size, "and fifty are kept")
        assertEquals("50", m.ui.value.next)
    }

    @Test
    fun `an older list answer landing after a vote answer keeps the vote's count`() {
        val inner = FakeLibraryApi(listOf(entry("a", votes = 4)))
        val gate = CompletableDeferred<Unit>()
        var hold = false
        val api = object : Forwarding(inner) {
            override suspend fun list(query: LibraryQuery): LibraryPage {
                val page = super.list(query)   // the figures are worked out here, before the vote
                if (hold) gate.await()
                return page
            }
        }
        val m = model(api)
        m.open()
        until("opened") { m.ui.value.answered && !m.ui.value.loading && m.ui.value.profiles.size == 1 }
        hold = true
        m.setSort(LibrarySort.NEW)
        until("list asked") { inner.asked.size == 2 }
        m.vote("a")
        until("vote answered") { "a" in m.ui.value.confirmed }
        assertEquals(5, m.ui.value.profiles.single().votes)
        gate.complete(Unit)
        until("old answer landed") { !m.ui.value.loading && m.ui.value.sort == LibrarySort.NEW && m.ui.value.loadCount >= 2 }
        assertEquals(5, m.ui.value.profiles.single().votes, "the library said five; the older list said four")
        assertTrue("a" in m.ui.value.voted)
    }

    @Test
    fun `a newer list answer after a vote answer still wins`() {
        val inner = FakeLibraryApi(listOf(entry("a", votes = 4)))
        val m = model(inner)
        m.open()
        until("opened") { m.ui.value.answered && !m.ui.value.loading && m.ui.value.profiles.size == 1 }
        m.vote("a")
        until("vote answered") { "a" in m.ui.value.confirmed }
        m.setSort(LibrarySort.NEW)
        until("reloaded") { !m.ui.value.loading && inner.asked.size == 2 && m.ui.value.sort == LibrarySort.NEW }
        assertEquals(5, m.ui.value.profiles.single().votes)
    }

    @Test
    fun `a server that sends the same cursor again ends the list instead of being asked for ever`() {
        val inner = FakeLibraryApi((1..3).map { entry("p$it") })
        val api = object : Forwarding(inner) {
            override suspend fun list(query: LibraryQuery): LibraryPage {
                val page = super.list(query)
                return LibraryPage(page.profiles, "7")
            }
        }
        val m = model(api)
        m.open()
        until("opened") { m.ui.value.answered && !m.ui.value.loading }
        assertEquals("7", m.ui.value.next)
        m.loadMore()
        until("answered") { m.ui.value.loadCount >= 2 && !m.ui.value.loadingMore }
        assertNull(m.ui.value.next, "the same cursor as the one asked with is the end")
    }

    @Test
    fun `Saved chunks that are all gone are skipped one after another until the rest is found`() {
        val ids = (1..120).map { "s%03d".format(it) }
        val api = FakeLibraryApi(ids.drop(100).map { entry(it) })
        val store = MemorySettingsStore().also { it.putString(LibraryModel.SAVED_KEY, ids.joinToString(",")) }
        val m = model(api, store)
        m.open()
        until("library") { m.ui.value.answered && !m.ui.value.loading }
        m.setShowSaved(true)
        var rounds = 0
        until("all twenty reached") {
            val u = m.ui.value
            if (u.showSaved && u.answered && !u.loading && !u.loadingMore && u.next != null && rounds < 10) { rounds++; m.loadMore() }
            u.profiles.size == 20 && u.next == null && u.saved == ids.drop(100) // the drop lands a moment after the last page on a busy runner
        }
        assertEquals(ids.drop(100), m.ui.value.saved, "the hundred the library no longer has are dropped")
        assertTrue(rounds <= 3, "no more asks than there are chunks: $rounds")
    }
}
