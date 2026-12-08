package io.github.langkurst.ruru.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Rolling figures with wide characters (Japanese, Korean, Chinese), a roll that is interrupted, and the reduced-motion pill. Frames are saved to shots/motion-*.png. */
class MotionFigureTest {
    /** The fonts and the words arrive on another thread: give them a moment without moving the animation much. */
    private fun warm(h: MotionHarness) = repeat(30) { h.advance(1); Thread.sleep(15) }

    private fun ink(h: MotionHarness, image: org.jetbrains.skia.Image): Int {
        val p = h.pixels(image)
        val bg = p[p.size - 1]
        return p.count { it != bg }
    }

    @Test
    fun `a figure with a wide character is laid out like plain text`() {
        // Japanese "%2$d中%1$d", Korean and Chinese figures: the wide character is as wide as it is, and nothing overlaps it.
        for (text in listOf("31中22", "3분 22초", "31兆22", "12 / 中")) {
            val plain = MotionHarness.open(260, 50) { Box(Modifier.padding(8.dp)) { val ink = Ruru.colors.ink; BasicText(text, style = Ruru.type.mono, color = { ink }) } } ?: return
            val figure = MotionHarness.open(260, 50) { Box(Modifier.padding(8.dp)) { RollingFigure(text, Ruru.type.mono, Ruru.colors.ink) } } ?: return
            try {
                warm(plain); warm(figure)
                val a = plain.advance(40)
                val b = figure.advance(40)
                figure.capture("figure-wide-${text.hashCode().toUInt()}", b)
                val wide = plain.boundsOfText(text)!!
                val mine = figure.boundsOfText(text)!!
                assertTrue(abs(wide.width - mine.width) <= 1.5f, "\"$text\": the figure is ${mine.width} wide, the same text is ${wide.width}")
                assertTrue(abs(wide.height - mine.height) <= 2f, "\"$text\": the figure is ${mine.height} tall, the same text is ${wide.height}")
                val inkPlain = ink(plain, a)
                val inkFigure = ink(figure, b)
                assertTrue(inkFigure > 0 && abs(inkPlain - inkFigure) <= inkPlain / 10, "\"$text\": it draws the same glyphs as plain text ($inkFigure against $inkPlain pixels)")
            } finally {
                plain.close()
                figure.close()
            }
        }
    }

    @Test
    fun `a wide character does not roll and the digits beside it do`() {
        UserInput.reset()
        var text by mutableStateOf("31中22")
        val h = MotionHarness.open(260, 50) { Box(Modifier.padding(8.dp)) { RollingFigure(text, Ruru.type.mono, Ruru.colors.ink) } } ?: return
        try {
            warm(h)
            h.advance(40)
            UserInput.pressed()
            text = "31中23"
            val a = h.advance(8)
            val b = h.advance(30)
            val c = h.advance(300)
            h.capture("figure-wide-roll-1", a)
            h.capture("figure-wide-roll-2", b)
            h.capture("figure-wide-roll-3", c)
            val figure = h.boundsOfText("31中23")!!
            val digit = MotionHarness.open(60, 50) { Box(Modifier.padding(8.dp)) { RollingFigure("0", Ruru.type.mono, Ruru.colors.ink) } }!!
            val digitWidth = try { warm(digit); digit.advance(30); digit.boundsOfText("0")!!.width } finally { digit.close() }
            // Everything before the last digit stays still through the roll; only the last digit's cell changes.
            val pa = h.pixels(a); val pb = h.pixels(b)
            val changed = (0 until 50).flatMap { y -> (0 until 260).filter { x -> pa[y * 260 + x] != pb[y * 260 + x] } }
            assertTrue(changed.size > 20, "the last digit rolls")
            assertTrue(changed.min() >= figure.right - digitWidth - 1.5f, "nothing but the last digit changes: first change at ${changed.min()}, last digit starts at ${figure.right - digitWidth}")
        } finally {
            h.close()
            UserInput.reset()
        }
    }

    @Test
    fun `a second change in the middle of a roll carries on from where it is`() {
        UserInput.reset()
        var text by mutableStateOf("10")
        val h = MotionHarness.open(120, 50) { Box(Modifier.padding(8.dp)) { RollingFigure(text, Ruru.type.mono, Ruru.colors.ink) } } ?: return
        val rest = MotionHarness.open(120, 50) { Box(Modifier.padding(8.dp)) { RollingFigure("11", Ruru.type.mono, Ruru.colors.ink) } } ?: return
        try {
            warm(h); warm(rest)
            h.advance(40)
            val still = rest.advance(40)
            UserInput.pressed()
            text = "11"
            val half = h.advance(28) // the roll is part of the way
            h.capture("figure-interrupt-1-half", half)
            UserInput.pressed()
            text = "12"
            val next = h.advance(4) // the very next frame
            h.capture("figure-interrupt-2-next", next)
            // How different two frames are, in brightness summed over the picture (a digit that moves a little differs a little).
            fun differ(x: org.jetbrains.skia.Image, y: org.jetbrains.skia.Image) = h.pixels(x).zip(h.pixels(y)).sumOf { (p, q) -> abs(((p shr 16) and 0xFF) - ((q shr 16) and 0xFF)).toLong() }
            val moved = differ(half, next)
            val snapped = differ(half, still)
            assertTrue(snapped > 2_000, "the half-rolled figure is not the settled one ($snapped)")
            assertTrue(moved < snapped * 0.6, "the next frame carries on from the half-rolled figure ($moved apart), it does not jump back to a settled \"11\" ($snapped apart)")
            val end = h.advance(400)
            val fresh = MotionHarness.open(120, 50) { Box(Modifier.padding(8.dp)) { RollingFigure("12", Ruru.type.mono, Ruru.colors.ink) } } ?: return
            try {
                warm(fresh)
                assertEquals(fresh.pixels(fresh.advance(40)).toList(), h.pixels(end).toList(), "and it ends on the last figure, exactly")
            } finally {
                fresh.close()
            }
        } finally {
            h.close()
            rest.close()
            UserInput.reset()
        }
    }

    // ---- the pill gives each word the room it needs
    @Test
    fun `the pill leaves a long word at least 6 dp clear of the border in German, Japanese and Korean`() {
        // The width the phone gives the control at 320dp: less than the words need, so each place gives up room in proportion.
        for (words in listOf(listOf("Aus", "Ruhig", "Bewegung"), listOf("オフ", "静止", "モーション"), listOf("끔", "정지", "모션"))) {
            val h = MotionHarness.open(190, 50) {
                androidx.compose.runtime.CompositionLocalProvider(LocalPanelStyle provides PanelStyle.Section) {
                    Box(Modifier.padding(8.dp)) { Segmented(words.mapIndexed { i, w -> i to w }, 0, { }, "Immersive Audio") }
                }
            } ?: return
            try {
                warm(h)
                h.capture("pill-room-${words.last().hashCode().toUInt()}", h.advance(300))
                val control = h.boundsOfDescription("Immersive Audio")!!
                val last = h.boundsOfText(words.last())!!
                val first = h.boundsOfText(words.first())!!
                assertTrue(control.right - last.right >= 6f, "${words.last()}: ${control.right - last.right} clear of the right border (control $control, word $last)")
                assertTrue(first.left - control.left >= 6f, "${words.first()}: ${first.left - control.left} clear of the left border")
            } finally {
                h.close()
            }
        }
    }

    // ---- the pill with reduced motion
    @Test
    fun `with reduced motion the segmented block does not travel, it cross-fades in under 120 ms`() {
        var selected by mutableIntStateOf(0)
        val h = MotionHarness.open(300, 50, reduceMotion = true) {
            Box(Modifier.padding(8.dp)) { Segmented(listOf(0 to "Off", 1 to "Still", 2 to "Motion"), selected, { selected = it }, "Immersive Audio") }
        } ?: return
        try {
            warm(h)
            h.advance(60)
            fun red(img: org.jetbrains.skia.Image, x: Int) = (h.pixels(img)[14 * 300 + x] shr 16) and 0xFF
            // The control is 284 wide inside the 8 dp padding; each place is a third of it. A point in the middle of each place, along a row above the labels.
            val places = listOf("Off", "Still", "Motion").map { h.boundsOfText(it)!!.let { r -> ((r.left + r.right) / 2).toInt() } }
            selected = 2
            val times = listOf(4, 12, 24, 40, 60, 100, 140)
            val rows = times.map { t -> val img = h.advance(t - (times.takeWhile { it < t }.lastOrNull() ?: 0)); places.map { red(img, it) } }
            h.capture("pill-reduced-1-mid", h.advance(1))
            val night = 19
            val bark = 37
            val middle = rows.map { it[1] }
            assertTrue(middle.all { it <= night + 2 }, "no block passes through the middle place: $middle")
            val newPlace = rows.map { it[2] }
            assertTrue(newPlace.zipWithNext().all { (a, b) -> b >= a - 2 }, "the new place fades in: $newPlace")
            assertTrue(newPlace.last() in (bark - 3)..(bark + 3), "and is whole by 140 ms: $newPlace")
            assertTrue(newPlace[times.indexOf(100)] >= bark - 4, "the fade is done within about 100 ms: $newPlace")
            val oldPlace = rows.map { it[0] }
            assertTrue(oldPlace.zipWithNext().all { (a, b) -> b <= a + 2 } && oldPlace.last() <= night + 2, "the old place fades out: $oldPlace")
        } finally {
            h.close()
        }
    }
}
