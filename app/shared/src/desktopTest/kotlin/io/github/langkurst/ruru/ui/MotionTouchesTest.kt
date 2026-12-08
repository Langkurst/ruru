package io.github.langkurst.ruru.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** The group 1 motion touches, looked at in the middle of the animation with the test clock. Frames are saved to shots/motion-*.png. */
class MotionTouchesTest {
    // ---- 1. the number chip
    @Test
    fun `the number chip fades in over the thumb while it is pressed and out after`() {
        var shown by mutableIntStateOf(10)
        val h = MotionHarness.open(300, 90) {
            Box(Modifier.padding(top = 50.dp)) { LevelSlider(value = shown, range = 0..30, onCommit = { shown = it }, label = "Volume", live = true, chip = true) }
        } ?: return
        try {
            // The chip sits above the slider (y 0..60); nothing there at rest.
            val rest = h.advance(50)
            val before = h.lighter(rest, 0, 28, 300, 52, 60)
            h.capture("chip-1-rest", rest)
            h.press(100f, 64f)
            fun glow(img: org.jetbrains.skia.Image): Long {
                val p = h.pixels(img)
                var sum = 0L
                for (y in 28 until 52) for (x in 0 until 300) sum += (p[y * 300 + x] shr 16) and 0xFF
                return sum
            }
            val ramp = (1..16).map { glow(h.advance(4)) }
            val full = h.advance(200)
            h.capture("chip-2-pressed", full)
            assertTrue(h.lighter(full, 0, 28, 300, 52, 60) > before + 40, "a chip is drawn above the thumb while it is held")
            assertTrue(ramp.zipWithNext().all { (x, y) -> y >= x } && ramp.last() > ramp.first() + 80_000 && ramp.toSet().size >= 5, "it fades in rather than jumping: $ramp")
            h.release(100f, 64f)
            val fading = h.advance(12)
            h.capture("chip-3-fading", fading)
            val gone = h.advance(300)
            assertEquals(before, h.lighter(gone, 0, 28, 300, 52, 60), "and gone again after the fade out")
            assertTrue(h.lighter(fading, 0, 28, 300, 52, 60) > before, "still partly there 12 ms after the let go")
        } finally {
            h.close()
        }
    }

    /** How many rows of the chip's band have chip ink in column [x]. A chip with round corners that sits whole inside the track has only part of its height there; a chip pushed past the edge and cut has all 20 rows. */
    private fun edgeRows(h: MotionHarness, frame: org.jetbrains.skia.Image, x: Int): Int {
        val p = h.pixels(frame)
        return (28 until 52).count { y -> ((p[y * 300 + x] shr 16) and 0xFF) > 60 }
    }

    @Test
    fun `the chip keeps inside the track at the left end`() {
        val h = MotionHarness.open(300, 90) {
            Box(Modifier.padding(top = 50.dp)) { LevelSlider(value = 0, range = 0..30, onCommit = { }, label = "Volume", live = true, chip = true) }
        } ?: return
        try {
            h.press(7f, 64f)
            val frame = h.advance(250)
            assertTrue(h.lighter(frame, 0, 28, 40, 52, 60) > 40, "the chip is there at the left end")
            h.capture("chip-4-left-end", frame)
            val edge = edgeRows(h, frame, 0)
            assertTrue(edge in 1..17, "the chip's rounded corner touches the left edge and is not cut by it ($edge rows of ink in the first column)")
        } finally {
            h.close()
        }
    }

    @Test
    fun `the chip keeps inside the track at the right end`() {
        val h = MotionHarness.open(300, 90) {
            Box(Modifier.padding(top = 50.dp)) { LevelSlider(value = 30, range = 0..30, onCommit = { }, label = "Volume", live = true, chip = true) }
        } ?: return
        try {
            h.press(293f, 64f)
            val frame = h.advance(250)
            assertTrue(h.lighter(frame, 260, 28, 300, 52, 60) > 40, "the chip is there at the right end")
            h.capture("chip-5-right-end", frame)
            val edge = edgeRows(h, frame, 299)
            assertTrue(edge in 1..17, "the chip's rounded corner touches the right edge and is not cut by it ($edge rows of ink in the last column)")
        } finally {
            h.close()
        }
    }

    // ---- a selected row
    @Test
    fun `a selected row has the same room above and below its words`() {
        val h = MotionHarness.open(300, 100) {
            // The phone's row: a 48dp star at the end makes the row taller than its two lines.
            ListRow(
                title = "Quiet", subtitle = "Built in", glyph = Glyph.Active, selected = true, role = androidx.compose.ui.semantics.Role.RadioButton,
                onClick = { }, flat = true, end = { Box(Modifier.size(48.dp)) },
            )
        } ?: return
        try {
            repeat(30) { h.advance(1); Thread.sleep(15) }
            val frame = h.advance(300)
            h.capture("row-selected-centred", frame)
            val p = h.pixels(frame)
            fun red(x: Int, y: Int) = (p[y * 300 + x] shr 16) and 0xFF
            val fill = (0 until 100).filter { y -> red(280, y) in 30..45 }
            val words = (0 until 100).filter { y -> (40 until 150).any { x -> red(x, y) > 110 } }
            assertTrue(fill.isNotEmpty() && words.isNotEmpty(), "the highlight and the words are drawn")
            val above = words.min() - fill.min()
            val below = fill.max() - words.max()
            assertTrue(abs(above - below) <= 4, "the words sit in the middle of the highlight: $above above, $below below")
        } finally {
            h.close()
        }
    }

    // ---- 2. rolling digits
    @Test
    fun `a figure the person changed rolls its digit, one the headphones pushed changes at once`() {
        UserInput.reset()
        var text by mutableStateOf("22 of 31")
        val h = MotionHarness.open(160, 40) { Box(Modifier.padding(8.dp)) { ControlFigure(text) } } ?: return
        try {
            h.advance(50)
            // Pushed: no press, no roll: the first frame already is the end frame.
            text = "23 of 31"
            val pushedFirst = h.advance(8)
            val pushedLast = h.advance(300)
            assertEquals(h.pixels(pushedLast).toList(), h.pixels(pushedFirst).toList(), "a pushed figure changes at once")
            // Pressed: the digit rolls.
            UserInput.pressed()
            text = "24 of 31"
            val a = h.advance(8)
            val b = h.advance(80)
            val c = h.advance(300)
            h.capture("roll-1-start", a)
            h.capture("roll-2-middle", b)
            h.capture("roll-3-end", c)
            assertNotEquals(h.pixels(a).toList(), h.pixels(b).toList(), "the middle frame differs from the start")
            assertNotEquals(h.pixels(b).toList(), h.pixels(c).toList(), "and from the end")
            // The end frame is exactly the figure drawn without any roll.
            text = "24 of 31"
            UserInput.reset()
            val fresh = MotionHarness.open(160, 40) { Box(Modifier.padding(8.dp)) { ControlFigure("24 of 31") } } ?: return
            try {
                assertEquals(h.pixels(c).toList(), fresh.pixels(fresh.advance(50)).toList(), "it ends on the new figure, exactly")
            } finally {
                fresh.close()
            }
        } finally {
            h.close()
            UserInput.reset()
        }
    }

    @Test
    fun `while dragging a figure follows at once even right after a press`() {
        UserInput.reset()
        var text by mutableStateOf("5")
        val h = MotionHarness.open(80, 40) { Box(Modifier.padding(8.dp)) { ControlFigure(text) } } ?: return
        try {
            h.advance(50)
            UserInput.pressed()
            UserInput.dragging = true
            text = "6"
            val first = h.advance(8)
            val last = h.advance(300)
            assertEquals(h.pixels(last).toList(), h.pixels(first).toList())
        } finally {
            h.close()
            UserInput.reset()
        }
    }

    // ---- 3. the gliding pill
    @Test
    fun `the segmented block glides to the new choice and the labels cross-fade`() {
        var selected by mutableIntStateOf(0)
        val h = MotionHarness.open(300, 50) {
            Box(Modifier.padding(8.dp)) { Segmented(listOf(0 to "Off", 1 to "Still", 2 to "Motion"), selected, { selected = it }, "Immersive Audio") }
        } ?: return
        try {
            val start = h.advance(60)
            selected = 2
            val early = h.advance(12)
            val mid = h.advance(24)
            val late = h.advance(60)
            val end = h.advance(300)
            h.capture("pill-1-start", start)
            h.capture("pill-2-gliding", mid)
            h.capture("pill-3-end", end)
            fun blockX(img: org.jetbrains.skia.Image): Int {
                val p = h.pixels(img)
                // The block is the bark colour (lighter than night); its left edge along a row through the middle of the control.
                val y = 14 // above the labels, inside the block
                fun isBlock(x: Int) = ((p[y * 300 + x] shr 16) and 0xFF) in 33..42
                return (10 until 280).firstOrNull { x -> (0 until 8).all { isBlock(x + it) } } ?: -1
            }
            val xs = listOf(start, early, mid, late, end).map { blockX(it) }
            assertTrue(xs.zipWithNext().all { (a, b) -> b >= a }, "the block only moves one way: $xs")
            assertTrue(xs[1] > xs[0] && xs[2] > xs[1], "it moves through places in between: $xs")
            assertTrue(xs.last() - xs.first() > 100, "and ends two segments on: $xs")
            // The ease-out is front loaded, so it is well on its way after 36 ms but not there; by 400 ms it is.
            assertTrue(xs[2] < xs[4] - 10, "still on its way after 36 ms: $xs")
            assertEquals(xs[4], blockX(h.advance(100)), "and at rest at the end")
        } finally {
            h.close()
        }
    }

    // ---- 4. the star pop and the switch press
    @Test
    fun `saving pops the star once and un-saving only fades it`() {
        var fav by mutableStateOf(false)
        val h = MotionHarness.open(64, 64) { Box(Modifier.padding(8.dp)) { FavouriteStar("Quiet", fav) { fav = it } } } ?: return
        try {
            val rest = h.advance(60)
            fav = true
            val a = h.advance(8)
            val b = h.advance(70)
            val c = h.advance(300)
            h.capture("star-1-start", a)
            h.capture("star-2-popping", b)
            h.capture("star-3-saved", c)
            val ra = h.lighter(a, 0, 0, 64, 64, 200)
            val rb = h.lighter(b, 0, 0, 64, 64, 200)
            val rc = h.lighter(c, 0, 0, 64, 64, 200)
            assertTrue(ra < rc, "the star is smaller on the first frame of the pop than at rest: $ra < $rc")
            assertTrue(rb > ra, "and has grown by 70 ms: $ra $rb $rc")
            fav = false
            val d = h.advance(60)
            val e = h.advance(400)
            val rd = h.lighter(d, 0, 0, 64, 64, 200)
            val re = h.lighter(e, 0, 0, 64, 64, 200)
            assertTrue(rd <= rc + 5, "un-saving does not pop: $rd against $rc")
            assertTrue(re < rc / 2, "it ends on the outline, far less bright than the saved star: $rc then $re")
            assertTrue(h.lighter(rest, 0, 0, 64, 64, 200) <= re + 2, "the same as before it was saved")
        } finally {
            h.close()
        }
    }

    @Test
    fun `the switch thumb widens while pressed and settles without passing full size`() {
        var on by mutableStateOf(false)
        val h = MotionHarness.open(80, 60) { androidx.compose.runtime.CompositionLocalProvider(LocalDesk provides true) { Box(Modifier.padding(16.dp)) { Toggle(on, { on = it }, "Wind Block") } } } ?: return
        try {
            fun thumbWidth(img: org.jetbrains.skia.Image): Int {
                val p = h.pixels(img)
                val y = 16 + 8
                // The thumb is lighter than the track (ink-3 on bark when off); the focus ring sits outside the 28dp track, so it is left out.
                return (18 until 42).count { x -> ((p[y * 80 + x] shr 16) and 0xFF) > 90 }
            }
            val rest = thumbWidth(h.advance(60))
            h.press(16f + 6f, 16f + 8f)
            val pressed = h.advance(120)
            h.capture("switch-1-pressed", pressed)
            val widths = thumbWidth(pressed)
            assertTrue(widths > rest, "the thumb is wider while pressed: $rest then $widths")
            assertTrue(widths <= (rest * 1.3).toInt() + 1, "by about a fifth, not more: $rest then $widths")
            h.release(16f + 6f, 16f + 8f)
            val travelling = h.advance(60)
            h.capture("switch-2-travelling", travelling)
            val end = h.advance(400)
            h.capture("switch-3-settled", end)
            assertEquals(rest, thumbWidth(end), "back to its size once settled")
            val samples = (0 until 40).map { thumbWidth(h.advance(10)) }
            assertTrue(samples.all { it <= widths + 1 }, "never wider than while pressed: $samples")
        } finally {
            h.close()
        }
    }

    // ---- 5. press feedback
    @Test
    fun `a pressed button dips to 0 96 in the fast duration and comes back without passing full size`() {
        val interaction = androidx.compose.foundation.interaction.MutableInteractionSource()
        val h = MotionHarness.open(120, 80) {
            Box(Modifier.padding(20.dp)) {
                Box(Modifier.pressSpring(interaction).size(80.dp, 40.dp).androidxBackground(), content = {})
            }
        } ?: return
        try {
            fun width(img: org.jetbrains.skia.Image): Int {
                val p = h.pixels(img)
                val y = 40
                return (0 until 120).count { x -> ((p[y * 120 + x] shr 16) and 0xFF) > 120 }
            }
            val rest = width(h.advance(60))
            val press = androidx.compose.foundation.interaction.PressInteraction.Press(Offset.Zero)
            kotlinx.coroutines.runBlocking { interaction.emit(press) }
            val a = h.advance(40)
            val b = h.advance(120)
            h.capture("press-1-start", h.advance(1))
            h.capture("press-2-down", b)
            val dipped = width(b)
            assertTrue(dipped < rest, "the control dips while pressed: $rest then $dipped")
            assertTrue(dipped >= (rest * 0.94).toInt() - 1, "to about 0.96: $rest then $dipped")
            assertTrue(width(a) > dipped, "and it was still on its way down after 40 ms")
            kotlinx.coroutines.runBlocking { interaction.emit(androidx.compose.foundation.interaction.PressInteraction.Release(press)) }
            val back = (0 until 30).map { width(h.advance(8)) }
            h.capture("press-3-released", h.advance(1))
            assertTrue(back.all { it <= rest }, "it never passes full size on the way back: $back")
            assertEquals(rest, back.last())
        } finally {
            h.close()
        }
    }
}

private fun Modifier.androidxBackground(): Modifier = this.then(Modifier.background(androidx.compose.ui.graphics.Color(0xFFEDECE6)))
