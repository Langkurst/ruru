package io.github.langkurst.ruru.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The arithmetic of the noise dial: its angles, the gap at the bottom, and where the picture sits. */
class NightDialTest {
    @Test
    fun `the dial runs clockwise from the lower left to the lower right`() {
        assertEquals(0f, dialFraction(135f), 0.001f)
        assertEquals(0.5f, dialFraction(270f), 0.001f)
        assertEquals(0.5f, dialFraction(-90f), 0.001f)
        assertEquals(1f, dialFraction(45f), 0.001f)
    }

    @Test
    fun `the gap at the bottom counts as the nearer end`() {
        assertEquals(1f, dialFraction(60f))
        assertEquals(0f, dialFraction(120f))
    }

    @Test
    fun `a turn takes the short way round`() {
        assertEquals(20f, dialTurn(350f, 10f), 0.001f)
        assertEquals(-20f, dialTurn(-170f, 170f), 0.001f)
        assertEquals(5f, dialTurn(40f, 45f), 0.001f)
    }

    @Test
    fun `the whole ring and the knob are in view in any card`() {
        for (size in listOf(Size(470f, 570f), Size(480f, 360f), Size(900f, 360f), Size(330f, 560f))) {
            val room = DialRoom(size)
            assertTrue(room.centre.x - room.ring >= 0f && room.centre.x + room.ring <= size.width, "the ring's sides in $size")
            assertTrue(room.centre.y - room.ring >= 0f && room.top + room.height * 0.79f <= size.height, "the ring's top and the knob in $size")
        }
    }

    @Test
    fun `dragging the bead turns the dial, and it stays where it is let go`() {
        val sent = ArrayList<Int>()
        var level by mutableIntStateOf(1)
        val h = MotionHarness.open(width = 480, height = 560) {
            val drag = rememberLevelDrag(level, false, true, stepAt = { (it * 10).roundToInt() }, fractionOf = { it / 10f }, onCommit = { sent += it; level = it })
            Box(Modifier.fillMaxSize().dialInput(drag.scrub, rememberCoroutineScope(), true, "Noise cancelling"))
        } ?: return
        val room = DialRoom(Size(480f, 560f))
        fun at(f: Float) = room.at(f, room.ring)
        h.advance(20)
        h.press(at(0.1f).x, at(0.1f).y)
        for (i in 11..80) { val p = at(i / 100f); h.move(p.x, p.y); h.advance(5) }
        h.release(at(0.8f).x, at(0.8f).y)
        h.advance(300)
        h.close()
        assertEquals(8, level, "sent $sent")
        assertTrue(sent.containsAll(listOf(3, 5, 7)), "it follows the drag on the way: $sent")
    }
}
