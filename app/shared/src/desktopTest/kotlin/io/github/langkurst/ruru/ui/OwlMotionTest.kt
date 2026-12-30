package io.github.langkurst.ruru.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertTrue

/**
 * The owl as drawn: it moves between frames, it does not compose again for any frame, and reduced motion holds it still.
 * Also saves a contact sheet of every mood and reaction (build/owl-contact-sheet.png) to look at beside the design picture.
 * (Needs the native Skia library; without it these checks are skipped.)
 */
class OwlMotionTest {
    private fun composed() = RecomposeProbe.named["RuruOwl"] ?: 0

    @Test
    fun `a running owl composes nothing per frame, a mood change or a reaction composes it once`() {
        var mood by mutableStateOf(OwlMood.Quiet)
        var squint by mutableIntStateOf(0)
        val h = MotionHarness.open(120, 120) { RuruOwl(100.dp, mood = mood, squint = squint) } ?: return
        try {
            h.advance(100)
            RecomposeProbe.enabled = true
            RecomposeProbe.named.clear()
            h.advance(3_000) // 720 frames of breathing at 240 Hz
            assertTrue(composed() == 0, "the owl composed ${composed()} times in 3 seconds of breathing")
            mood = OwlMood.Aware
            h.advance(2_000)
            assertTrue(composed() <= 1, "a change of mood composed it ${composed()} times")
            RecomposeProbe.named.clear()
            squint++
            h.advance(1_000)
            assertTrue(composed() <= 1, "a reaction composed it ${composed()} times")
        } finally {
            RecomposeProbe.enabled = false
            h.close()
        }
    }

    @Test
    fun `the owl moves between frames and reduced motion holds it still`() {
        val moving = MotionHarness.open(120, 120) { RuruOwl(100.dp, mood = OwlMood.Aware) } ?: return
        val still = MotionHarness.open(120, 120, reduceMotion = true) { RuruOwl(100.dp, mood = OwlMood.Aware) } ?: return
        try {
            moving.advance(50); still.advance(50)
            val a = moving.pixels(moving.advance(1_000)) // looking at the middle
            val b = moving.pixels(moving.advance(1_000)) // and now to the left
            assertTrue(!a.contentEquals(b), "an aware owl that looks around draws the same at 1 s and 2 s")
            val s1 = still.pixels(still.advance(1_000))
            val s2 = still.pixels(still.advance(1_500))
            assertContentEquals(s1, s2, "with reduced motion the owl must not move")
        } finally {
            moving.close(); still.close()
        }
    }

    @Test
    fun `a hop changes the picture and the owl then settles back to what it was`() {
        var hop by mutableIntStateOf(0)
        val h = MotionHarness.open(120, 120) { RuruOwl(100.dp, mood = OwlMood.Awake, hop = hop) } ?: return
        try {
            h.advance(100)
            val before = h.pixels(h.advance(100))
            hop++
            h.advance(20)
            val rising = h.pixels(h.advance(40))
            assertTrue(!before.contentEquals(rising), "the owl did not hop")
            val after = h.pixels(h.advance(1_200))
            assertContentEquals(before, after, "the owl did not return to where it was after the hop")
        } finally {
            h.close()
        }
    }

    @Test
    fun `a hand asked blink ducks the head and a counter that starts high does nothing`() {
        var blink by mutableIntStateOf(5)
        val h = MotionHarness.open(120, 120) { RuruOwl(100.dp, mood = OwlMood.Awake, blink = blink) } ?: return
        try {
            h.advance(100)
            val open = h.pixels(h.advance(100))
            val same = h.pixels(h.advance(100))
            assertContentEquals(open, same, "a goose that starts with a high counter must stay still")
            blink++
            h.advance(20)
            val shut = h.pixels(h.advance(110))
            assertTrue(!open.contentEquals(shut), "the goose did not react")
        } finally {
            h.close()
        }
    }

    /** Every mood and reaction in the middle of its move, at 240 dp and at 36 dp: saved under build/ to look at. */
    @Test
    fun `contact sheet of every mood and reaction`() {
        data class Cell(val label: String, val pose: OwlPose)
        val blink0 = blinkStartMs(0)
        val cells = listOf(
            Cell("awake, blinking", owlPose(OwlMood.Awake, blink0 + 55)),
            Cell("quiet, breathing in", owlPose(OwlMood.Quiet, 3200)),
            Cell("aware, looking left", owlPose(OwlMood.Aware, 2000)),
            Cell("aware, looking right", owlPose(OwlMood.Aware, 5500)),
            Cell("immersion, bobbing", owlPose(OwlMood.Immersion, 150)),
            Cell("sleeping", owlPose(OwlMood.Sleeping, 1500)),
            Cell("searching", owlPose(OwlMood.Searching, 400)),
            Cell("asleep", owlPose(OwlMood.Asleep, 1500)),
            Cell("hop, rising", owlPose(OwlMood.Awake, 50, OwlReaction.Hop, 60)),
            Cell("hop, landing", owlPose(OwlMood.Awake, 50, OwlReaction.Hop, 150)),
            Cell("squint", owlPose(OwlMood.Awake, 50, OwlReaction.Squint, 300)),
            Cell("nod", owlPose(OwlMood.Awake, 50, OwlReaction.Nod, 130)),
        )
        val h = MotionHarness.open(cells.size * 252, 330) {
            androidx.compose.foundation.layout.Column {
                Row { cells.forEach { c -> Canvas(Modifier.padding(6.dp).size(240.dp)) { drawOwl(c.pose, small = false) } } }
                Row { cells.forEach { c -> Canvas(Modifier.padding(108.dp, 6.dp).size(36.dp)) { drawOwl(c.pose, small = true) } } }
            }
        } ?: return
        try {
            val image = h.advance(50)
            val bytes = image.encodeToData(EncodedImageFormat.PNG)?.bytes
            assertTrue(bytes != null && bytes.size > 20_000, "the contact sheet came out empty")
            val out = File(System.getProperty("user.dir"), "build/owl-contact-sheet.png")
            out.parentFile.mkdirs()
            out.writeBytes(bytes!!)
            println("OWL CONTACT SHEET: ${out.absolutePath}; order: " + cells.joinToString(" | ") { it.label })
        } finally {
            h.close()
        }
    }
}
