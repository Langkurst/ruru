package io.github.langkurst.ruru.ui

import androidx.compose.ui.geometry.Size
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The arithmetic of the noise dial: its angles, the gap at the bottom, where the picture sits, and Ruru's looks. */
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
    fun `Ruru is calm in a quiet mode or at the top of the dial, and looks round when aware`() {
        assertEquals("owl-calm", dialOwl(OwlMood.Quiet, 3))
        assertEquals("owl-calm", dialOwl(OwlMood.Awake, 9))
        assertEquals("owl-awake", dialOwl(OwlMood.Awake, 8))
        assertEquals("owl-awake", dialOwl(OwlMood.Awake, null))
        assertEquals("owl-aware", dialOwl(OwlMood.Aware, 10))
    }
}
