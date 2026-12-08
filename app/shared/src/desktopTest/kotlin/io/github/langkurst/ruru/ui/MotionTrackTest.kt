package io.github.langkurst.ruru.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.langkurst.ruru.media.FakeNowPlaying
import io.github.langkurst.ruru.media.NowPlayingInfo
import io.github.langkurst.ruru.media.PlayStatus
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Touch 11: the tick time track in Now playing. Frames are saved to shots/motion-*.png. */
class MotionTrackTest {
    private fun song(canSeek: Boolean = true) = NowPlayingInfo(
        title = "Test Song", artist = "Test Artist", status = PlayStatus.PAUSED, positionMs = 60_000, durationMs = 200_000, app = "test", canSeek = canSeek,
    )

    private fun withTrack(fake: FakeNowPlaying, width: Int = 360, desk: Boolean = true, body: (MotionHarness) -> Unit) {
        val h = MotionHarness.open(width, 200) {
            CompositionLocalProvider(LocalPanelStyle provides PanelStyle.Section, LocalDesk provides desk) {
                Box(Modifier.width(width.dp)) {
                    val info = fake.info.collectAsState().value ?: return@Box
                    NowPlayingCard(info, CardButtons(false, false, false), {}, onSeek = { ms -> fake.seek(ms) })
                }
            }
        } ?: return
        try {
            // The words come from the resource files on another thread.
            repeat(30) { h.advance(2); Thread.sleep(10) }
            body(h)
        } finally {
            h.close()
        }
    }

    /** The mean red channel (times 1000) over the row of ticks, a measure of how bright the ticks are. */
    private fun tickGlow(h: MotionHarness, image: org.jetbrains.skia.Image, from: Int, to: Int): Long {
        val b = assertNotNull(h.progressBounds())
        val p = h.pixels(image)
        var sum = 0L
        for (y in b.top.toInt() + 10 until b.bottom.toInt() - 4) for (x in from until to) sum += (p[y * h.width + x] shr 16) and 0xFF
        return sum * 1000 / ((to - from).toLong() * (b.bottom.toInt() - 4 - (b.top.toInt() + 10)))
    }

    @Test
    fun `played ticks are brighter than the ones to come, and a time tip follows the pointer`() {
        withTrack(FakeNowPlaying(song())) { h ->
            val rest = h.advance(30)
            h.capture("track-1-rest", rest)
            val b = assertNotNull(h.progressBounds())
            // 60 s of 200 s is played: the left 30 per cent of the track is lit (ink-2), the right 70 per cent is dim (ink-4).
            val w = (b.right - b.left).toInt()
            val playedGlow = tickGlow(h, rest, b.left.toInt() + 10, b.left.toInt() + w / 4)
            val restGlow = tickGlow(h, rest, b.left.toInt() + w / 2, b.right.toInt() - 10)
            assertTrue(playedGlow > restGlow + 8_000, "played ticks are brighter: $playedGlow vs $restGlow")
            val y = (b.top + b.bottom) / 2f
            h.move(b.left + w * 0.5f, y)
            val tip = h.advance(40)
            h.capture("track-2-tip", tip)
            val topBand = { img: org.jetbrains.skia.Image -> h.lighter(img, b.left.toInt(), b.top.toInt(), b.right.toInt(), b.top.toInt() + 12, 170) }
            assertTrue(topBand(tip) > topBand(rest) + 30, "an ink chip with the time is drawn above the ticks while hovering")
            h.move(5f, 195f)
            val gone = h.advance(40)
            assertEquals(topBand(rest), topBand(gone), "and goes when the pointer leaves")
        }
    }

    @Test
    fun `seeking still works on the tick track, by drag and by tap`() {
        val fake = FakeNowPlaying(song())
        withTrack(fake) { h ->
            val b = assertNotNull(h.progressBounds())
            val y = (b.top + b.bottom) / 2f
            h.press(b.left + (b.right - b.left) * 0.25f, y)
            h.advance(20)
            h.move(b.left + (b.right - b.left) * 0.75f, y)
            val dragged = h.advance(20)
            h.capture("track-3-dragging", dragged)
            assertTrue(fake.seeks.isEmpty(), "nothing is sent while the pointer is down")
            h.release(b.left + (b.right - b.left) * 0.75f, y)
            h.advance(30)
            assertEquals(1, fake.seeks.size, "one seek on release")
            assertTrue(abs(fake.seeks.single() - 150_000L) < 9_000, "to about three quarters of 200 s: ${fake.seeks}")
        }
    }

    @Test
    fun `the time left is written in words only where it fits`() {
        withTrack(FakeNowPlaying(song())) { h ->
            // 140 s left: "2 min left" (whole minutes, rounded down) if there is room, the "-2:20" otherwise.
            assertTrue(h.texts().any { it == "2 min left" }, "wide enough: ${h.texts()}")
        }
        withTrack(FakeNowPlaying(song()), width = 200) { h ->
            assertTrue(h.texts().any { it == "-2:20" }, "too narrow for the words: ${h.texts()}")
            assertTrue(h.texts().none { it.endsWith("min left") })
        }
    }

    @Test
    fun `under a minute and over an hour it keeps the clock form`() {
        val short = NowPlayingInfo(title = "A", artist = "B", status = PlayStatus.PAUSED, positionMs = 170_000, durationMs = 200_000, app = "t", canSeek = true)
        withTrack(FakeNowPlaying(short)) { h -> assertTrue(h.texts().any { it == "-0:30" }, "${h.texts()}") }
        val long = NowPlayingInfo(title = "A", artist = "B", status = PlayStatus.PAUSED, positionMs = 0, durationMs = 4_000_000, app = "t", canSeek = true)
        withTrack(FakeNowPlaying(long)) { h -> assertTrue(h.texts().any { it.startsWith("-1:") }, "${h.texts()}") }
    }
}
