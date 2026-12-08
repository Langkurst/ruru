package io.github.langkurst.ruru.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Touches 6 and 7: the confirmed tick and hold to confirm, looked at in the middle with the test clock. Frames are saved to shots/motion-*.png. */
class MotionHoldTest {
    // ---- 6. the confirmed tick
    @Test
    fun `the tick belongs to the headphones answer, not to the press`() {
        val change = ModeChange()
        change.choose(2, 0)
        assertNull(change.tickFor(2, selected = false), "pressed and waiting: no tick yet")
        assertNull(change.tickFor(2, selected = true), "still no tick before the headphones say so")
        change.confirm("Aware")
        assertEquals(2, change.tickFor(2, selected = true)?.index, "the headphones answered: the tick is for that row")
        assertNull(change.tickFor(1, selected = true), "and for no other row")
        assertNull(change.tickFor(2, selected = false), "and not while the row is not the current mode")
    }

    private fun tickPixels(h: MotionHarness, image: org.jetbrains.skia.Image): Int {
        // The tick is the calm colour; count the pixels that are not the night background in the box.
        val p = h.pixels(image)
        val bg = p[0]
        var n = 0
        for (i in p.indices) if (p[i] != bg) n++
        return n
    }

    @Test
    fun `the tick draws itself in about a quarter of a second`() {
        val h = MotionHarness.open(40, 40) { Box(Modifier.padding(10.dp)) { DrawnTick(Ruru.colors.calm, size = 20.dp) } } ?: return
        try {
            val a = h.advance(8)
            val b = h.advance(30)
            val c = h.advance(400)
            h.capture("tick-1-start", a)
            h.capture("tick-2-drawing", b)
            h.capture("tick-3-done", c)
            val (na, nb, nc) = Triple(tickPixels(h, a), tickPixels(h, b), tickPixels(h, c))
            assertTrue(na < nb && nb < nc, "the stroke grows: $na < $nb < $nc")
            assertTrue(na < nc / 2, "it has not jumped to full in the first frames: $na of $nc")
            val later = h.advance(300)
            assertEquals(nc, tickPixels(h, later), "and it is still once it is drawn")
        } finally {
            h.close()
        }
    }

    @Test
    fun `with reduced motion the tick is simply there`() {
        val h = MotionHarness.open(40, 40, reduceMotion = true) { Box(Modifier.padding(10.dp)) { DrawnTick(Ruru.colors.calm, size = 20.dp) } } ?: return
        try {
            val first = h.advance(4)
            val done = h.advance(400)
            assertEquals(tickPixels(h, done), tickPixels(h, first), "no drawing in, it is whole from the first frame")
        } finally {
            h.close()
        }
    }

    // ---- 7. hold to confirm
    private class Counts { var clicks by mutableIntStateOf(0); var held by mutableIntStateOf(0) }

    private fun button(counts: Counts, holdOnly: Boolean = false, reduce: Boolean = false, body: (MotionHarness, Counts) -> Unit) {
        val h = MotionHarness.open(160, 60, reduceMotion = reduce) {
            Box(Modifier.padding(20.dp), contentAlignment = Alignment.Center) {
                QuietButton("Remove", { counts.clicks++ }, small = true, onHold = { counts.held++ }, holdOnly = holdOnly)
            }
        } ?: return
        try {
            h.advance(30)
            body(h, counts)
        } finally {
            h.close()
        }
    }

    /** The gesture and the ring on a plain box (no focus ring of its own), with the ring's progress readable. */
    private fun box(clicks: Counts, state: HoldState, reduce: Boolean = false, body: (MotionHarness) -> Unit) {
        val h = MotionHarness.open(160, 60, reduceMotion = reduce) {
            Box(Modifier.padding(20.dp)) {
                Box(
                    Modifier
                        .size(120.dp, 20.dp)
                        .holdGesture(state) { clicks.held++ }
                        .holdRing(state, Ruru.colors.ink, 6.dp)
                        .clickable { clicks.clicks++ },
                )
            }
        } ?: return
        try {
            h.advance(30)
            body(h)
        } finally {
            h.close()
        }
    }

    private fun bright(h: MotionHarness, image: org.jetbrains.skia.Image): Int {
        val p = h.pixels(image)
        var n = 0
        for (v in p) if (((v shr 16) and 0xFF) > 200) n++
        return n
    }

    @Test
    fun `holding fills a ring round the outline and then acts once, without also clicking`() {
        val c = Counts()
        val state = HoldState()
        box(c, state) { h ->
            val rest = bright(h, h.advance(10))
            h.press(60f, 30f)
            val early = h.advance(150)
            val mid = h.advance(150)
            h.capture("hold-1-early", early)
            h.capture("hold-2-half", mid)
            val (r1, r2) = bright(h, early) to bright(h, mid)
            assertEquals(0, rest, "nothing is drawn at rest")
            assertTrue(r1 > 20 && r2 > r1 + 20, "the ring grows round the outline while it is held: $rest, $r1, $r2")
            assertTrue(state.progress.value in 0.4f..0.6f, "about half way at 300 ms of 600: ${state.progress.value}")
            assertEquals(0, c.held, "not acted yet at 300 ms")
            h.advance(400)
            assertEquals(1, c.held, "acted once after the hold")
            h.release(60f, 30f)
            h.advance(50)
            assertEquals(0, c.clicks, "the held press does not click as well")
            assertEquals(1, c.held)
            assertEquals(0f, state.progress.value, "and the ring is cleared for the next time")
        }
    }

    @Test
    fun `letting go early drains the ring over a moment and the press is an ordinary click`() {
        val c = Counts()
        val state = HoldState()
        box(c, state) { h ->
            h.press(60f, 30f)
            h.advance(250)
            val before = state.progress.value
            h.release(60f, 30f)
            val soon = h.advance(60)
            h.capture("hold-3-draining", soon)
            val during = state.progress.value
            h.advance(400)
            assertTrue(before in 0.35f..0.5f, "held for 250 ms: $before")
            assertTrue(during in 0.01f..(before - 0.005f), "it drains rather than jumping to nothing: $before then $during")
            assertEquals(0f, state.progress.value, "and is empty after")
            assertEquals(0, c.held)
            assertEquals(1, c.clicks, "a short press is the ordinary click")
        }
    }

    @Test
    fun `with reduced motion an early let go clears the ring at once`() {
        val c = Counts()
        val state = HoldState()
        box(c, state, reduce = true) { h ->
            h.press(60f, 30f)
            h.advance(250)
            assertTrue(state.progress.value > 0.3f, "the ring is the progress itself, so it still shows")
            h.release(60f, 30f)
            h.advance(12)
            assertEquals(0f, state.progress.value)
        }
    }

    @Test
    fun `sliding off the button before the hold is up cancels it`() {
        val c = Counts()
        val state = HoldState()
        box(c, state) { h ->
            h.press(60f, 30f)
            h.advance(200)
            h.move(300f, 300f)
            h.advance(800)
            assertEquals(0, c.held, "a press that left the button does not act")
            h.release(300f, 300f)
        }
    }

    @Test
    fun `hold only buttons do nothing for a short press`() {
        val c = Counts()
        button(c, holdOnly = true) { h, counts ->
            h.press(50f, 30f)
            h.advance(200)
            h.release(50f, 30f)
            h.advance(300)
            assertEquals(0, counts.clicks, "a short press does not reset")
            assertEquals(0, counts.held)
            h.press(50f, 30f)
            h.advance(700)
            h.release(50f, 30f)
            h.advance(50)
            assertEquals(1, counts.held, "the hold does")
            assertEquals(0, counts.clicks)
        }
    }

    @Test
    fun `the keyboard and screen readers keep a direct route`() {
        val c = Counts()
        button(c, holdOnly = true) { h, counts ->
            assertTrue(h.activateFirstButton(), "the button has an accessibility click")
            assertEquals(1, counts.clicks, "a screen reader's activate runs the click action at once, with no hold")
            h.key(Key.Tab)
            h.advance(20)
            h.key(Key.Enter)
            h.advance(50)
            assertEquals(2, counts.clicks, "Enter on the focused button runs it at once, with no hold")
            assertEquals(0, counts.held)
        }
    }
}
