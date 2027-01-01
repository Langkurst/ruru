package io.github.langkurst.ruru.app.eq

import io.github.langkurst.ruru.app.settings.MemorySettingsStore
import io.github.langkurst.ruru.core.HeadphoneEq
import io.github.langkurst.ruru.dsp.EqProfile
import io.github.langkurst.ruru.dsp.EqProfileCurve
import io.github.langkurst.ruru.dsp.EqProfileCodec
import io.github.langkurst.ruru.dsp.EqProfileParse
import io.github.langkurst.ruru.dsp.EqProfiles
import io.github.langkurst.ruru.dsp.EqSafety
import io.github.langkurst.ruru.ui.pages.ProfileIdentity
import io.github.langkurst.ruru.ui.pages.codeToShare
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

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
    fun `a setting started before the headphones have answered still goes back to the person's own values`() = runTest {
        val sent = ArrayList<HeadphoneEq>()
        val hearing = hearing()
        hearing.start("a", "First", first, mine) { sent += it }
        hearing.putBack()
        // The headphones were told to go back, but still report the first setting.
        assertEquals(mine, LibraryHearing.own(first, hearing.ui.value, hearing.returning.value))
        hearing.start("b", "Second", second, first) { sent += it }
        assertEquals(mine, hearing.ui.value?.before)
        hearing.putBack()
        assertEquals(listOf(first, mine, second, mine), sent)
    }

    @Test
    fun `once the headphones answer, or never do, what they report is the person's own sound`() = runTest {
        val hearing = hearing()
        hearing.start("a", "First", first, mine) { }
        hearing.putBack()
        assertEquals(second, LibraryHearing.own(second, hearing.ui.value, hearing.returning.value), "a change made since")
        advanceTimeBy(LibraryHearing.ANSWER_MS + 1)
        assertEquals(first, LibraryHearing.own(first, hearing.ui.value, hearing.returning.value), "the headphones refused to go back")
    }

    @Test
    fun `back after a drop, a setting started before the headphones have answered keeps the person's own values`() = runTest {
        val settings = MemorySettingsStore().also { it.putString(LibraryHearing.KEY, LibraryHearing.encode(mine, first)) }
        val hearing = hearing(settings)
        hearing.recover(first) { }
        hearing.start("b", "Second", second, first) { }
        assertEquals(mine, hearing.ui.value?.before)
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

    private val bose = ProfileIdentity("Bose", "QuietComfort Ultra Headphones")
    private fun read(code: String?): EqProfile = (EqProfileCodec.parse(assertNotNull(code)) as EqProfileParse.Ok).profile

    @Test
    fun `sharing sends the sound the person hears`() {
        val bass = HeadphoneEq(8, 0, 0)
        assertEquals("full", codeToShare("full", fullOn = true, own = bass, identity = bose), "the full equaliser is on")
        assertEquals("full", codeToShare("full", fullOn = false, own = HeadphoneEq(0, 0, 0), identity = bose), "nothing set on the headphones")
        assertEquals("full", codeToShare("full", fullOn = false, own = null, identity = null), "no headphones of that kind")
        assertNull(codeToShare(null, fullOn = false, own = null, identity = null))
        // With the full equaliser off, or none at all (a Mac), it is the headphones' own three.
        for (full in listOf("full", null)) assertEquals(Triple(8, 0, 0), read(codeToShare(full, fullOn = false, own = bass, identity = bose)).deviceValues())
    }

    @Test
    fun `bass, mid and treble go out as bands the library takes, and come back the same`() {
        for (own in listOf(HeadphoneEq(8, 0, 0), HeadphoneEq(10, 10, 10), HeadphoneEq(-4, 2, 5), HeadphoneEq(0, -10, 0))) {
            val code = codeToShare(null, fullOn = false, own = own, identity = bose)
            val shared = read(code)
            assertTrue(shared.curve is EqProfileCurve.Parametric, "the library keeps only bands")
            assertEquals("Bose", shared.maker)
            val safe = EqSafety.check(shared)
            assertTrue(!safe.preampLowered && !safe.gainsLimited, "already inside the library's volume check: $own")
            assertEquals(own, LibraryHearing.closestOwn(code!!, -10..10))
        }
        assertTrue(read(codeToShare(null, fullOn = false, own = HeadphoneEq(0, 0, 0), identity = bose)).curve is EqProfileCurve.Device, "three zeros are nothing to share")
    }
}
