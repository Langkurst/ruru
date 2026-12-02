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
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LibraryVoteRegressionTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private fun code(n: String) = EqProfile(n, "0.3.5", "Sony", "WH-1000XM5", EqProfileCurve.Parametric(-3.0, listOf(ParametricBand(100.0, 3.0, 0.7, FilterType.LOW_SHELF)))).toCode()
    private fun entry(id: String, votes: Int = 1) = LibraryProfile(id, "T$id", "Sony", "WH-1000XM5", null, null, votes, "community", null, code(id), null)
    private fun until(what: String, check: () -> Boolean) = runBlocking { withTimeout(10_000) { while (!check()) delay(5) }; assertTrue(check(), what) }

    private fun gated(inner: FakeLibraryApi, gate: CompletableDeferred<Int>) = object : LibraryApi {
        override suspend fun list(query: LibraryQuery) = inner.list(query)
        override suspend fun vote(id: String, install: String): Int = gate.await()
    }

    /** Two upvotes in flight; the first is answered, the second fails. Is the failed one remembered on disk? */
    @Test fun p1_failedVoteIsNotPersistedByAnotherVotesSuccess() {
        val gateA = CompletableDeferred<Int>(); val gateB = CompletableDeferred<Int>()
        val inner = FakeLibraryApi(listOf(entry("a", 4), entry("b", 9)))
        val api = object : LibraryApi {
            override suspend fun list(query: LibraryQuery) = inner.list(query)
            override suspend fun vote(id: String, install: String) = if (id == "a") gateA.await() else gateB.await()
        }
        val store = MemorySettingsStore()
        val m = LibraryModel(api, store, scope, searchPauseMs = 20)
        m.open(); until("list") { m.ui.value.profiles.size == 2 }
        m.vote("a"); m.vote("b")
        gateA.complete(5)
        until("a answered") { m.ui.value.profiles.first { it.id == "a" }.votes == 5 }
        val storedWhileBInFlight = LibraryModel(api, store, scope).ui.value.voted
        println("PROBE p1 stored while b in flight = $storedWhileBInFlight")
        gateB.completeExceptionally(LibraryException("no"))
        until("b rolled back") { m.ui.value.voteFailed == "b" }
        val storedAfter = LibraryModel(api, store, scope).ui.value.voted
        println("PROBE p1 stored after b failed = $storedAfter ; in memory = ${m.ui.value.voted}")
        assertTrue("b" !in storedAfter, "a vote the library refused must not be remembered (stored=$storedAfter)")
    }

    /** A vote in flight, then the list is reloaded (filter switch); the vote then fails. Count must equal the library's figure. */
    @Test fun p2_reloadMidVoteThenFailure() {
        val gate = CompletableDeferred<Int>()
        val m = LibraryModel(gated(FakeLibraryApi(listOf(entry("a", 4))), gate), MemorySettingsStore(), scope, searchPauseMs = 20)
        m.open(); until("list") { m.ui.value.profiles.size == 1 }
        m.vote("a")
        m.setAllHeadphones(true); until("reloaded") { m.ui.value.answered && !m.ui.value.loading }
        println("PROBE p2 after reload: votes=${m.ui.value.profiles.single().votes} voted=${m.ui.value.voted}")
        gate.completeExceptionally(LibraryException("no"))
        until("failed") { m.ui.value.voteFailed == "a" }
        println("PROBE p2 after failure: votes=${m.ui.value.profiles.single().votes} (library says 4)")
        assertEquals(4, m.ui.value.profiles.single().votes)
    }

    /** After reload mid-vote the row says Upvoted; does it show the raised count? */
    @Test fun p3_reloadMidVoteShowsVotedWithRaisedCount() {
        val gate = CompletableDeferred<Int>()
        val m = LibraryModel(gated(FakeLibraryApi(listOf(entry("a", 4))), gate), MemorySettingsStore(), scope, searchPauseMs = 20)
        m.open(); until("list") { m.ui.value.profiles.size == 1 }
        m.vote("a")
        m.setAllHeadphones(true); until("reloaded") { m.ui.value.answered && !m.ui.value.loading }
        println("PROBE p3 voted=${"a" in m.ui.value.voted} votes=${m.ui.value.profiles.single().votes}")
        assertEquals(5, m.ui.value.profiles.single().votes, "voted row should show the raised count")
    }

    /** Fail, leave, come back: does the old failure message come back? */
    @Test fun p4_staleVoteFailedMessageSurvivesReopen() {
        val inner = FakeLibraryApi(listOf(entry("a", 4)))
        val api = object : LibraryApi {
            override suspend fun list(query: LibraryQuery) = inner.list(query)
            override suspend fun vote(id: String, install: String): Int = throw LibraryException("no")
        }
        val m = LibraryModel(api, MemorySettingsStore(), scope, searchPauseMs = 20)
        m.open(); until("list") { m.ui.value.profiles.size == 1 }
        m.vote("a"); until("failed") { m.ui.value.voteFailed == "a" }
        m.close(); m.open(); until("list2") { m.ui.value.answered && m.ui.value.profiles.size == 1 }
        println("PROBE p4 voteFailed after reopen = ${m.ui.value.voteFailed}")
        assertEquals(null, m.ui.value.voteFailed)
    }

    /** Leave the page mid-vote: close() then the answer arrives. */
    @Test fun p5_leaveMidVoteThenSuccess() {
        val gate = CompletableDeferred<Int>()
        val api = gated(FakeLibraryApi(listOf(entry("a", 4))), gate)
        val store = MemorySettingsStore()
        val m = LibraryModel(api, store, scope, searchPauseMs = 20)
        m.open(); until("list") { m.ui.value.profiles.size == 1 }
        m.vote("a"); m.close()
        gate.complete(5)
        until("remembered") { "a" in LibraryModel(api, store, scope).ui.value.voted }
        println("PROBE p5 remembered after leaving mid-vote: ok")
    }

    /** Leave mid-vote, come back (fresh list), and the vote FAILS: is the row consistent with the library? */
    @Test fun p6_leaveMidVoteReopenThenFail() {
        val gate = CompletableDeferred<Int>()
        val m = LibraryModel(gated(FakeLibraryApi(listOf(entry("a", 4))), gate), MemorySettingsStore(), scope, searchPauseMs = 20)
        m.open(); until("list") { m.ui.value.profiles.size == 1 }
        m.vote("a"); m.close(); m.open(); until("list2") { m.ui.value.answered && m.ui.value.profiles.size == 1 }
        println("PROBE p6 reopened mid-vote: voted=${m.ui.value.voted} votes=${m.ui.value.profiles.single().votes}")
        gate.completeExceptionally(LibraryException("no"))
        until("failed") { m.ui.value.voteFailed == "a" }
        println("PROBE p6 after failure: voted=${m.ui.value.voted} votes=${m.ui.value.profiles.single().votes} (library 4)")
        assertEquals(4, m.ui.value.profiles.single().votes)
    }

    /** A failure that is not a LibraryException (offline stacks) also rolls back. */
    @Test fun p7_nonLibraryExceptionRollsBack() {
        val inner = FakeLibraryApi(listOf(entry("a", 4)))
        val api = object : LibraryApi {
            override suspend fun list(query: LibraryQuery) = inner.list(query)
            override suspend fun vote(id: String, install: String): Int = throw IllegalStateException("boom")
        }
        val m = LibraryModel(api, MemorySettingsStore(), scope, searchPauseMs = 20)
        m.open(); until("list") { m.ui.value.profiles.size == 1 }
        m.vote("a"); until("failed") { m.ui.value.voteFailed == "a" }
        assertEquals(4, m.ui.value.profiles.single().votes)
        assertTrue("a" !in m.ui.value.voted)
    }
}
