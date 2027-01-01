@file:OptIn(androidx.compose.ui.InternalComposeUiApi::class)

package io.github.langkurst.ruru.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import io.github.langkurst.ruru.app.eq.DropHover
import io.github.langkurst.ruru.ui.pages.DropZone
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Image
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * The drop zone drawn off screen in each of its states: nothing before a drag, "Drop to add this sound setting" with its ring while a profile
 * file is over the window, the quiet "Ruru can add .ruru-eq and AutoEq files" for anything else, the spring that eases it in and out
 * on the frame clock, and reduced motion. (The drawing needs the native Skia library; without it these checks are skipped.)
 */
class DropZoneTest {
    private val width = 420
    private val height = 200

    private class Pic(val bitmap: Bitmap) {
        val w get() = bitmap.width
        val h get() = bitmap.height
        fun luma(x: Int, y: Int): Double {
            val c = bitmap.getColor(x, y)
            return (0.2126 * ((c shr 16) and 0xFF) + 0.7152 * ((c shr 8) and 0xFF) + 0.0722 * (c and 0xFF)) / 255.0
        }

        /** How many pixels differ from [other] by more than a little. */
        fun differing(other: Pic): Int {
            var n = 0
            for (y in 0 until h) for (x in 0 until w) if (kotlin.math.abs(luma(x, y) - other.luma(x, y)) > 0.02) n++
            return n
        }

        /** The brightest pixel in the middle band, where the words are. */
        fun brightestInMiddle(): Double {
            var best = 0.0
            for (y in h / 2 - 20 until h / 2 + 20) for (x in 0 until w) best = maxOf(best, luma(x, y))
            return best
        }

        /** The average brightness of a 2 px ring just inside the edge, where the border is. */
        fun edgeBrightness(): Double {
            var sum = 0.0
            var n = 0
            for (x in 20 until w - 20) for (y in intArrayOf(1, 2, h - 3, h - 2)) { sum += luma(x, y); n++ }
            return sum / n
        }
    }

    private fun pic(image: Image) = Pic(Bitmap.makeFromImage(image))

    /** A scene with the zone over a flat page colour; [step] draws [frames] frames 40 ms apart. */
    private class Rig(val scene: ImageComposeScene, val set: (DropHover) -> Unit) {
        var t = 0L
        fun frames(n: Int): Image {
            var last: Image? = null
            repeat(n) { last?.close(); last = scene.render(t); t += 40_000_000L }
            return last!!
        }
    }

    private fun rig(initial: DropHover, reduce: Boolean = false, block: (Rig) -> Unit) {
        var hover by mutableStateOf(initial)
        val scene = try {
            ImageComposeScene(width = width, height = height, density = Density(1f)) {
                RuruTheme(dark = true, reduceMotion = reduce) {
                    Box(Modifier.fillMaxSize().background(Ruru.colors.bough).padding(0.dp)) { DropZone(hover, Modifier.fillMaxSize()) }
                }
            }
        } catch (e: UnsatisfiedLinkError) {
            println("skipped: no native Skia here (${e.message})")
            return
        }
        try {
            block(Rig(scene) { hover = it })
        } finally {
            scene.close()
        }
    }

    @Test
    fun `before a drag the zone draws nothing at all`() = rig(DropHover.None) { r ->
        val a = pic(r.frames(6))
        val b = pic(r.frames(6))
        assertEquals(0, a.differing(b))
        // Every pixel is the page colour: nothing of the zone is there.
        val bg = a.luma(3, 3)
        assertTrue((0 until a.h step 7).all { y -> (0 until a.w step 7).all { x -> kotlin.math.abs(a.luma(x, y) - bg) < 0.01 } })
    }

    @Test
    fun `a profile file over the window fades the zone in with its words and its ring`() = rig(DropHover.None) { r ->
        val empty = pic(r.frames(4))
        r.set(DropHover.Profile)
        val early = pic(r.frames(2))
        val settled = pic(r.frames(40))
        assertTrue(settled.differing(empty) > 3_000, "the zone covers the area once it has come in")
        assertTrue(settled.brightestInMiddle() > 0.75, "the words are drawn in the ink colour")
        assertTrue(settled.edgeBrightness() > empty.edgeBrightness() + 0.08, "the ring is drawn at the edge")
        assertTrue(early.differing(settled) > 1_000, "it eases in over several frames rather than appearing in one")
        // A spring on the frame clock: the same frames give the same pictures.
        assertEquals(0, settled.differing(pic(r.frames(1))), "and it comes to rest")
    }

    @Test
    fun `another kind of file gets a quieter zone with different words and no ring`() = rig(DropHover.Profile) { r ->
        val profile = pic(r.frames(40))
        r.set(DropHover.Other)
        val other = pic(r.frames(40))
        assertNotEquals(0, other.differing(profile), "the words are different")
        assertTrue(other.edgeBrightness() < profile.edgeBrightness() - 0.05, "the ring is gone, only a faint border is left")
        assertTrue(other.brightestInMiddle() > 0.4, "there is still a sentence to read")
    }

    @Test
    fun `when the file leaves the zone goes away again`() = rig(DropHover.None) { r ->
        val empty = pic(r.frames(4))
        r.set(DropHover.Profile)
        r.frames(40)
        r.set(DropHover.None)
        val gone = pic(r.frames(60))
        assertEquals(0, gone.differing(empty), "nothing of it is left")
    }

    @Test
    fun `with reduced motion the zone is there at once and goes at once`() = rig(DropHover.None, reduce = true) { r ->
        val empty = pic(r.frames(3))
        r.set(DropHover.Profile)
        val first = pic(r.frames(3))
        assertTrue(first.differing(empty) > 3_000, "no easing: it is already drawn")
        assertEquals(0, first.differing(pic(r.frames(10))), "and it does not move")
        r.set(DropHover.None)
        assertEquals(0, pic(r.frames(3)).differing(empty), "it goes at once too")
    }

    @Test
    fun `with motion it has not finished after the first frames, unlike reduced motion`() {
        var eased = 0
        var snapped = 0
        rig(DropHover.None) { r ->
            val empty = pic(r.frames(3))
            r.set(DropHover.Profile)
            eased = pic(r.frames(2)).differing(empty)
        }
        rig(DropHover.None, reduce = true) { r ->
            val empty = pic(r.frames(3))
            r.set(DropHover.Profile)
            snapped = pic(r.frames(2)).differing(empty)
        }
        if (snapped > 0) assertTrue(eased < snapped, "eased $eased pixels in the first frames, snapped $snapped")
    }
}
