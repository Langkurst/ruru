package io.github.langkurst.ruru.app.eq

import io.github.langkurst.ruru.app.settings.MemorySettingsStore
import io.github.langkurst.ruru.core.HeadphoneEq
import io.github.langkurst.ruru.dsp.EqProfile
import io.github.langkurst.ruru.dsp.EqProfileCurve
import io.github.langkurst.ruru.dsp.EqProfiles
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** Hearing a library profile on the headphones' own bass, mid and treble: whatever happens, the person's own values come back unless they keep the new ones. */
@OptIn(ExperimentalCoroutinesApi::class)
class LibraryHearingTest {
    private val mine = HeadphoneEq(2, 0, -1)
    private val first = HeadphoneEq(5, 0, 0)
    private val second = HeadphoneEq(-3, 1, 4)

    /** Headphones that hold the last values sent, and everything they were sent. */
    private class Headphones(var now: HeadphoneEq) {
        val sent = ArrayList<HeadphoneEq>()
        val send: (HeadphoneEq) -> Unit = { sent += it; now = it }
    }

    private fun TestScope.hearing(settings: MemorySettingsStore = MemorySettingsStore()) = LibraryHearing(settings, backgroundScope)

    @Test
    fun `it plays for 30 seconds, counts down, and then the old values are back`() = runTest {
        val settings = MemorySettingsStore()
        val h = Headphones(mine)
        val hearing = hearing(settings)
        hearing.start("a", "First", first, h.now, h.send)
        assertEquals(first, h.now)
        assertEquals(30, hearing.ui.value?.secondsLeft)
        advanceTimeBy(10_001)
        assertEquals(20, hearing.ui.value?.secondsLeft)
        advanceTimeBy(20_000)
        assertNull(hearing.ui.value)
        assertEquals(listOf(first, mine), h.sent)
        assertNull(settings.getString(LibraryHearing.KEY))
    }

    @Test
    fun `a second profile started part way still goes back to the values from before the first`() = runTest {
        val h = Headphones(mine)
        val hearing = hearing()
        hearing.start("a", "First", first, h.now, h.send)
        advanceTimeBy(5_001)
        hearing.start("b", "Second", second, h.now, h.send)
        assertEquals(30, hearing.ui.value?.secondsLeft, "the second gets its own 30 seconds")
        assertEquals(mine, hearing.ui.value?.before)
        hearing.putBack()
        assertEquals(listOf(first, second, mine), h.sent)
        advanceTimeBy(60_000)
        assertEquals(3, h.sent.size, "the timers are gone")
    }

    @Test
    fun `keeping it sends nothing more, and leaving the page afterwards changes nothing`() = runTest {
        val settings = MemorySettingsStore()
        val h = Headphones(mine)
        val hearing = hearing(settings)
        hearing.start("a", "First", first, h.now, h.send)
        assertEquals("a", hearing.keep()?.code)
        hearing.stop()
        advanceTimeBy(60_000)
        assertEquals(listOf(first), h.sent)
        assertNull(settings.getString(LibraryHearing.KEY))
        assertNull(hearing.keep(), "nothing is playing any more")
    }

    @Test
    fun `leaving the page puts the old values back`() = runTest {
        val h = Headphones(mine)
        val hearing = hearing()
        hearing.start("a", "First", first, h.now, h.send)
        hearing.stop()
        assertEquals(mine, h.now)
    }

    @Test
    fun `headphones that drop part way get their old values when they are back`() = runTest {
        val settings = MemorySettingsStore()
        val h = Headphones(mine)
        val hearing = hearing(settings)
        hearing.start("a", "First", first, h.now, h.send)
        hearing.lost()
        advanceTimeBy(60_000)
        assertEquals(listOf(first), h.sent, "nothing is sent to headphones that are gone")
        // The app may have been closed too: a new page reads what was remembered.
        hearing(settings).recover(h.now, h.send)
        assertEquals(mine, h.now)
        runCurrent()
        hearing(settings).recover(first, h.send)
        assertEquals(listOf(first, mine), h.sent, "it happens once")
    }

    @Test
    fun `values changed since are left alone`() = runTest {
        val settings = MemorySettingsStore()
        val h = Headphones(mine)
        val hearing = hearing(settings)
        hearing.start("a", "First", first, h.now, h.send)
        hearing.lost()
        hearing(settings).recover(second, h.send)
        assertEquals(listOf(first), h.sent)
        assertNull(settings.getString(LibraryHearing.KEY))
    }

    @Test
    fun `a remembered line that makes no sense sends nothing`() = runTest {
        for (bad in listOf("", "1,2,3", "1,2,3,4,5,99", "a,b,c,d,e,f")) {
            val settings = MemorySettingsStore().also { it.putString(LibraryHearing.KEY, bad) }
            val h = Headphones(mine)
            hearing(settings).recover(h.now, h.send)
            assertEquals(emptyList(), h.sent, bad)
        }
    }

    @Test
    fun `the closest match stays inside what the headphones allow`() {
        val code = EqProfile("Big", null, null, null, EqProfileCurve.Parametric(0.0, EqProfiles.deviceBands(9, 0, -9))).toCode()
        assertEquals(HeadphoneEq(9, 0, -9), LibraryHearing.closestOwn(code, -10..10))
        val narrow = assertNotNull(LibraryHearing.closestOwn(code, -6..6))
        assertEquals(6 to -6, narrow.bass to narrow.treble)
        assertNull(LibraryHearing.closestOwn("not a code", -10..10))
    }
}
