@file:OptIn(androidx.compose.ui.InternalComposeUiApi::class)

package io.github.langkurst.ruru.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * How the sliders feel, measured on the pixels the app really draws (a 240 Hz frame clock, drawn off screen): the thumb is under
 * the pointer on the press, follows it to the pixel rather than hopping between steps, is not composed again on every move,
 * settles on its step without passing it, and glides (never jumps) to a figure the headphones report. (The drawing needs the
 * native Skia library; without it these checks are skipped.)
 */
class SliderFluidityTest {
    private val frameNs = 4_166_667L // 240 Hz
    private var clock = 1_000_000_000L

    private class Harness(val scene: ImageComposeScene, private val clockOf: () -> Long, private val advance: (Long) -> Unit) {
        val width = 300
        val rowY = 14 // the middle of a 28 dp slider at the top

        /** Draws one frame 1/240 s after the last and returns the x of the thumb's centre, from the pixels. */
        fun frame(): Double {
            advance(4_166_667L)
            val image = scene.render(clockOf())
            val bitmap = image.toComposeImageBitmap()
            val row = IntArray(width)
            bitmap.readPixels(row, startX = 0, startY = rowY, width = width, height = 1)
            // The thumb is the last bright (ink) pixel on the row: the bar's fill ends at the thumb's centre, the thumb is 7 px either side.
            val last = row.indexOfLast { p -> (p ushr 24) > 200 && ((p shr 16) and 0xFF) > 200 }
            return if (last < 0) -1.0 else last - 5.5
        }

        fun frames(n: Int): List<Double> = List(n) { frame() }
        fun press(x: Float, type: PointerType = PointerType.Mouse) = scene.sendPointerEvent(PointerEventType.Press, Offset(x, rowY.toFloat()), type = type)
        fun move(x: Float, y: Float = rowY.toFloat(), type: PointerType = PointerType.Mouse) = scene.sendPointerEvent(PointerEventType.Move, Offset(x, y), type = type)
        fun release(x: Float, type: PointerType = PointerType.Mouse) = scene.sendPointerEvent(PointerEventType.Release, Offset(x, rowY.toFloat()), type = type)
    }

    /** Runs [block] with [content] drawn 300 dp wide at density 1; skipped (null) where Skia's native library is missing. */
    private fun <T> withScene(content: @androidx.compose.runtime.Composable () -> Unit, block: Harness.() -> T): T? {
        val scene = try {
            ImageComposeScene(width = 300, height = 60, density = Density(1f), coroutineContext = Dispatchers.Unconfined) {
                RuruTheme(dark = true) { Box(Modifier.size(300.dp, 60.dp)) { content() } }
            }
        } catch (e: UnsatisfiedLinkError) {
            println("skipped: no native Skia here (${e.message})")
            return null
        }
        RecomposeProbe.enabled = true
        RecomposeProbe.count = 0
        try {
            val h = Harness(scene, { clock }, { clock += it })
            h.frames(3)
            RecomposeProbe.count = 0
            return h.block()
        } finally {
            RecomposeProbe.enabled = false
            scene.close()
        }
    }

    /** x of the thumb for [step] of 0..30 on this 300 dp slider: 7 px in at each end. */
    private fun xOf(step: Int) = 7.0 + 286.0 * step / 30

    @Test
    fun `the thumb is under the pointer on the press and follows it to the pixel, not step by step`() {
        val sent = ArrayList<Int>()
        var shown by mutableIntStateOf(10)
        withScene({
            LevelSlider(value = shown, range = 0..30, onCommit = { sent += it; shown = it }, label = "Volume", live = true)
        }) {
            assertEquals(xOf(10), frames(2).last(), 1.0, "starts on its value")
            press(40f)
            val first = frame()
            assertEquals(40.0, first, 1.5, "a press puts the thumb under the pointer in the very next frame, no slop to wait out")
            val positions = ArrayList<Double>()
            var x = 40f
            val before = RecomposeProbe.count
            while (x < 200f) {
                x += 1f
                move(x)
                val at = frame()
                positions += at
                assertEquals(x.toDouble(), at, 1.5, "the thumb follows the pointer within a pixel at x=$x")
            }
            val composed = RecomposeProbe.count - before
            assertTrue(positions.toSet().size >= 120, "the thumb hopped between steps: only ${positions.toSet().size} distinct places in 160 moves")
            val stepsCrossed = ((200 - 40) / (286.0 / 30)).toInt() + 2
            assertTrue(composed <= stepsCrossed + 2, "composed again $composed times in 160 moves; a step change may, a move may not (steps crossed: $stepsCrossed)")
            // What was sent: whole steps, once each, in order, the last the one under the pointer.
            assertTrue(sent.zipWithNext().all { (a, b) -> abs(b - a) == 1 }, "sent $sent")
            assertEquals(((200 - 7) / 286.0 * 30).roundToInt(), sent.last())
            release(200f)
        }
    }

    @Test
    fun `on release the thumb settles on its step without passing it`() {
        var shown by mutableIntStateOf(10)
        withScene({
            LevelSlider(value = shown, range = 0..30, onCommit = { shown = it }, label = "Volume", live = true)
        }) {
            press(100f)
            frame()
            move(130f)
            frame()
            release(130f)
            val step = ((130 - 7) / 286.0 * 30).roundToInt()
            val target = xOf(step)
            val after = frames(60)
            assertEquals(target, after.last(), 1.0, "it ends on the step")
            // Whichever side of the step it let go on, it only ever moves toward it.
            val towards = if (130.0 < target) 1 else -1
            assertTrue(after.zipWithNext().all { (a, b) -> (b - a) * towards >= -0.5 }, "it overshot or turned back: $after")
            assertTrue(after.none { (it - target) * towards > 1.0 }, "it went past its step: $after")
            assertTrue(after.indexOfFirst { abs(it - target) < 1.0 } <= 60, "settled inside 250 ms at 240 Hz")
        }
    }

    @Test
    fun `a figure from the headphones glides the thumb there, never jumps`() {
        var shown by mutableIntStateOf(5)
        withScene({
            LevelSlider(value = shown, range = 0..30, onCommit = { }, label = "Volume")
        }) {
            assertEquals(xOf(5), frames(2).last(), 1.0)
            shown = 25
            val path = frames(120)
            assertEquals(xOf(25), path.last(), 1.0, "it gets there")
            assertTrue(path.first() < xOf(25) - 60, "the first frame is not already there: ${path.first()}")
            val gaps = path.zipWithNext { a, b -> b - a }
            assertTrue(gaps.all { it >= -0.5 }, "it moves one way")
            assertTrue(gaps.max() < 40, "no single frame jumps: ${gaps.max()}")
            assertTrue(path.toSet().size >= 12, "a glide has places in between: ${path.toSet().size}")
        }
    }

    @Test
    fun `a tap sets the value where it lands, and a touch that starts a scroll puts it back`() {
        val sent = ArrayList<Int>()
        var shown by mutableIntStateOf(10)
        withScene({
            LevelSlider(value = shown, range = 0..30, onCommit = { sent += it; shown = it }, label = "Volume", live = true)
        }) {
            press(150f)
            release(150f)
            val step = ((150 - 7) / 286.0 * 30).roundToInt()
            assertEquals(step, sent.last(), "a tap is a press and a release")
            frames(60)
            sent.clear()

            // A finger goes down, and the first real movement is mostly up and down: the page scrolls, the slider lets go.
            val start = shown
            press(250f, PointerType.Touch)
            frame()
            move(251f, 14f + 14f, PointerType.Touch)
            move(252f, 14f + 30f, PointerType.Touch)
            frames(2)
            release(252f, PointerType.Touch)
            frames(90)
            assertEquals(start, sent.last(), "back to the value it had: $sent")
            assertEquals(xOf(start), frame(), 1.0, "and the thumb is back there")
        }
    }

    @Test
    fun `reduced motion settles at once`() {
        var shown by mutableIntStateOf(5)
        val sent = ArrayList<Int>()
        val scene = try {
            ImageComposeScene(width = 300, height = 60, density = Density(1f), coroutineContext = Dispatchers.Unconfined) {
                RuruTheme(dark = true, reduceMotion = true) {
                    LevelSlider(value = shown, range = 0..30, onCommit = { sent += it; shown = it }, label = "Volume", live = true)
                }
            }
        } catch (e: UnsatisfiedLinkError) {
            return
        }
        try {
            val h = Harness(scene, { clock }, { clock += it })
            h.frames(3)
            shown = 25
            h.frames(2)
            assertEquals(xOf(25), h.frame(), 1.0, "no glide with reduced motion")
        } finally {
            scene.close()
        }
    }

    @Test
    fun `a vertical scrub gives the fraction under the pointer, the top being 1`() {
        val grabbed = ArrayList<Float>()
        val moved = ArrayList<Float>()
        val released = ArrayList<Float>()
        val scene = try {
            ImageComposeScene(width = 100, height = 200, density = Density(1f), coroutineContext = Dispatchers.Unconfined) {
                val scrub = remember { Scrub(0.5f) }
                scrub.onGrab = { grabbed += it }
                scrub.onMove = { moved += it }
                scrub.onRelease = { released += it }
                Box(Modifier.size(100.dp, 200.dp).scrubInput(scrub, CoroutineScope(Dispatchers.Unconfined), enabled = true, vertical = true, inset = 10f, label = "t"))
            }
        } catch (e: UnsatisfiedLinkError) {
            return
        }
        try {
            scene.render(clock).close()
            scene.sendPointerEvent(PointerEventType.Press, Offset(50f, 10f))
            scene.sendPointerEvent(PointerEventType.Move, Offset(50f, 100f))
            scene.sendPointerEvent(PointerEventType.Move, Offset(50f, 400f))
            scene.sendPointerEvent(PointerEventType.Release, Offset(50f, 400f))
            assertEquals(1f, grabbed.single(), 0.001f, "the top edge, past the inset, is 1")
            assertEquals(0.5f, moved.first(), 0.01f, "the middle")
            assertEquals(0f, moved.last(), 0.001f, "dragged below the track it stays at 0, not beyond")
            assertEquals(0f, released.single(), 0.001f)
        } finally {
            scene.close()
        }
    }

    @Test
    fun `frame statistics, and a long frame counts as the frames it covered`() {
        assertEquals(null, FrameStats.of(emptyList()))
        val ms = 1_000_000L
        val steady = FrameStats.of(List(200) { 4 * ms })!!
        assertEquals(200, steady.frames)
        assertEquals(4.0, steady.medianMs, 0.001)
        assertEquals(4.0, steady.p95Ms, 0.001)
        assertEquals(0, steady.dropped)
        // 198 frames of 4 ms and two of 16 ms (each three frames' time, two of them missed) and one of 7 ms (under 1.5 periods).
        val rough = FrameStats.of(List(198) { 4 * ms } + listOf(16 * ms, 16 * ms, 7 * ms))!!
        assertEquals(4.0, rough.medianMs, 0.001)
        assertEquals(16.0, rough.maxMs, 0.001)
        assertEquals(6, rough.dropped, "16/4 - 1 = 3 each for two long frames; the 7 ms one is within 1.5 periods")
        assertTrue(rough.line("volume").contains("dropped 6") && rough.line("volume").contains("250 Hz"), rough.line("volume"))
    }

    @Test
    fun `the frame log is off unless asked for and writes one line per drag when on`() {
        assertEquals(false, FrameLog.enabled)
        val lines = ArrayList<String>()
        val before = FrameLog.echo
        FrameLog.enabled = true
        FrameLog.echo = { lines += it }
        try {
            val sent = ArrayList<Int>()
            var shown by mutableIntStateOf(10)
            withScene({ LevelSlider(value = shown, range = 0..30, onCommit = { sent += it; shown = it }, label = "Volume", live = true) }) {
                press(60f)
                for (i in 1..40) {
                    move(60f + i)
                    frame()
                }
                release(100f)
                frames(2)
            } ?: return
            val line = assertNotNull(lines.singleOrNull(), "one line for one drag: $lines")
            assertTrue(line.startsWith("drag Volume:") && "median" in line && "p95" in line && "dropped" in line, line)
        } finally {
            FrameLog.enabled = false
            FrameLog.echo = before
        }
    }
}
