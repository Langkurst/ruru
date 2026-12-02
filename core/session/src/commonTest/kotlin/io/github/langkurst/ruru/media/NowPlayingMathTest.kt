package io.github.langkurst.ruru.media

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NowPlayingMathTest {
    private fun info(
        status: PlayStatus = PlayStatus.PLAYING,
        position: Long? = 10_000,
        duration: Long? = 200_000,
        rate: Float = 1f,
        stamped: Long = 1_000,
    ) = NowPlayingInfo("Song", "Artist", status = status, positionMs = position, durationMs = duration, rate = rate, stampedAtMs = stamped)

    @Test
    fun `times are written the way players write them`() {
        assertEquals("0:00", NowPlayingMath.format(0))
        assertEquals("0:09", NowPlayingMath.format(9_999))
        assertEquals("3:07", NowPlayingMath.format(187_400))
        assertEquals("59:59", NowPlayingMath.format(3_599_999))
        assertEquals("1:00:00", NowPlayingMath.format(3_600_000))
        assertEquals("1:02:03", NowPlayingMath.format(3_723_000))
        assertEquals("0:00", NowPlayingMath.format(-5_000))
        assertEquals("-3:07", NowPlayingMath.formatRemaining(187_400))
    }

    @Test
    fun `a playing song moves on from its last known position at its rate`() {
        assertEquals(10_000L, NowPlayingMath.positionAt(info(), 1_000))
        assertEquals(15_000L, NowPlayingMath.positionAt(info(), 6_000))
        assertEquals(20_000L, NowPlayingMath.positionAt(info(rate = 2f), 6_000))
        assertEquals(12_500L, NowPlayingMath.positionAt(info(rate = 0.5f), 6_000))
    }

    @Test
    fun `a paused or stopped song stays where it was`() {
        assertEquals(10_000L, NowPlayingMath.positionAt(info(PlayStatus.PAUSED), 99_000))
        assertEquals(10_000L, NowPlayingMath.positionAt(info(PlayStatus.STOPPED), 99_000))
    }

    @Test
    fun `the position stays inside the song and never runs backwards`() {
        assertEquals(200_000L, NowPlayingMath.positionAt(info(), 10_000_000))
        assertEquals(10_000L, NowPlayingMath.positionAt(info(), 0), "a clock reading from before the stamp changes nothing")
        assertEquals(0L, NowPlayingMath.positionAt(info(position = -50), 1_000))
        assertEquals(60_000L, NowPlayingMath.positionAt(info(duration = null), 51_000), "with no length there is no end to stop at")
    }

    @Test
    fun `no position means no progress and no time left`() {
        val none = info(position = null)
        assertNull(NowPlayingMath.positionAt(none, 5_000))
        assertNull(NowPlayingMath.progressAt(none, 5_000))
        assertNull(NowPlayingMath.remainingAt(none, 5_000))
        assertNull(NowPlayingMath.progressAt(info(duration = null), 5_000))
        assertNull(NowPlayingMath.progressAt(info(duration = 0), 5_000))
    }

    @Test
    fun `progress and time left follow the position`() {
        assertEquals(0.05f, NowPlayingMath.progressAt(info(), 1_000)!!, 0.0001f)
        assertEquals(0.5f, NowPlayingMath.progressAt(info(position = 100_000, stamped = 0), 0)!!, 0.0001f)
        assertEquals(1f, NowPlayingMath.progressAt(info(), 100_000_000)!!, 0f)
        assertEquals(190_000L, NowPlayingMath.remainingAt(info(), 1_000))
        assertEquals(0L, NowPlayingMath.remainingAt(info(), 100_000_000))
    }

    @Test
    fun `the same song is the same track whatever its position or state`() {
        val a = info()
        val b = info(PlayStatus.PAUSED, position = 150_000)
        assertEquals(a.trackKey, b.trackKey)
        assertTrue(a.sameCard(info(position = 99_000, stamped = 5)), "only the position moved")
        assertFalse(a.sameCard(b), "paused is a different card")
        assertFalse(a.sameCard(null))
        assertFalse(NowPlayingInfo("Other").trackKey == a.trackKey)
    }

    @Test
    fun `copy keeps the song and changes only what is asked`() {
        val moved = info().copy(positionMs = 42_000L, stampedAtMs = 7)
        assertEquals("Song", moved.title)
        assertEquals(42_000L, moved.positionMs)
        assertEquals(7L, moved.stampedAtMs)
        assertEquals(200_000L, moved.durationMs)
    }

    @Test
    fun `the clock only goes forward`() {
        val a = NowPlayingClock.nowMs()
        val b = NowPlayingClock.nowMs()
        assertTrue(b >= a && a >= 0)
    }

    @Test
    fun `the fake source records the buttons and refuses on request`() {
        val fake = FakeNowPlaying(info())
        assertTrue(fake.control(MediaAction.NEXT))
        fake.accepts = false
        assertFalse(fake.control(MediaAction.PAUSE))
        assertEquals(listOf(MediaAction.NEXT), fake.actions)
    }
}
