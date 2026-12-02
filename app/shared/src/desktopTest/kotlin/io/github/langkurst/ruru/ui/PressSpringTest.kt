@file:OptIn(androidx.compose.ui.InternalComposeUiApi::class)

package io.github.langkurst.ruru.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.jetbrains.skia.Bitmap
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The press spring, drawn off screen: a white 60 dp box on black. One pixel just inside its left edge is white until the box
 * dips to 0.96 on a press (its edge moves in by more than a pixel), is black while it is held, and white again once it has sprung
 * back. Nothing moves for a disabled control or with reduced motion. (Needs the native Skia library; without it the checks are skipped.)
 */
class PressSpringTest {
    private class Rig(val scene: ImageComposeScene, val interaction: MutableInteractionSource) {
        var t = 0L

        /** The pixel at (x, y) after [frames] frames 16 ms apart. */
        fun pixel(frames: Int, x: Int = 20, y: Int = 50): Int {
            var bmp: Bitmap? = null
            repeat(frames) {
                val image = scene.render(t)
                t += 16_000_000L
                bmp = Bitmap.makeFromImage(image)
            }
            return bmp!!.getColor(x, y) and 0xFFFFFF
        }
    }

    private fun rig(enabled: Boolean = true, reduce: Boolean = false, block: (Rig) -> Unit) {
        val interaction = MutableInteractionSource()
        val scene = try {
            ImageComposeScene(width = 100, height = 100, density = Density(1f)) {
                CompositionLocalProvider(LocalReduceMotion provides reduce) {
                    Box(Modifier.fillMaxSize().background(Color.Black)) {
                        Box(Modifier.fillMaxSize().padding(20.dp).pressSpring(interaction, enabled).background(Color.White))
                    }
                }
            }
        } catch (e: UnsatisfiedLinkError) {
            println("skipped: no native Skia here (${e.message})")
            return
        }
        try {
            block(Rig(scene, interaction))
        } finally {
            scene.close()
        }
    }

    private val white = 0xFFFFFF
    private val black = 0x000000

    @Test
    fun `a press dips the control and letting go springs it back`() = rig { r ->
        assertEquals(white, r.pixel(6), "at rest the box fills its place")
        val press = PressInteraction.Press(Offset.Zero)
        r.interaction.tryEmit(press)
        assertEquals(black, r.pixel(30), "pressed, the box is a little smaller, so its edge pixel shows the page")
        r.interaction.tryEmit(PressInteraction.Release(press))
        assertEquals(white, r.pixel(40), "let go, it is back at full size")
    }

    @Test
    fun `the dip is a spring that takes a few frames, not a jump`() = rig { r ->
        r.pixel(6)
        r.interaction.tryEmit(PressInteraction.Press(Offset.Zero))
        // The first frame after the press has not moved the edge yet; a spring starts from rest.
        assertEquals(white, r.pixel(1), "the first frame")
        assertEquals(black, r.pixel(30))
    }

    @Test
    fun `a disabled control does not dip`() = rig(enabled = false) { r ->
        r.pixel(6)
        r.interaction.tryEmit(PressInteraction.Press(Offset.Zero))
        assertEquals(white, r.pixel(30))
    }

    @Test
    fun `with reduced motion nothing moves`() = rig(reduce = true) { r ->
        r.pixel(6)
        r.interaction.tryEmit(PressInteraction.Press(Offset.Zero))
        assertEquals(white, r.pixel(30))
    }

    @Test
    fun `the dip is small enough to be a nudge`() {
        assertTrue(PRESS_SCALE in 0.9f..0.99f)
        assertTrue(ROW_PRESS_SCALE in PRESS_SCALE..1f)
    }
}
