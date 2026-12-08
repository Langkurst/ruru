@file:OptIn(androidx.compose.ui.InternalComposeUiApi::class)

package io.github.langkurst.ruru.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import kotlinx.coroutines.Dispatchers
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The smoothness rule of the motion spec: an animated value is read while drawing, so a running animation does not compose its parent (or the control itself)
 * again. A slider drag and a switch flip may compose the panel around them once for the state change, and never once per frame.
 * (The drawing needs the native Skia library; without it these checks are skipped.)
 */
class MotionRecompositionTest {
    private var clock = 1_000_000_000L

    private fun frames(scene: ImageComposeScene, n: Int) = repeat(n) {
        clock += 4_166_667L // 240 Hz
        scene.render(clock)
    }

    private fun scene(content: @androidx.compose.runtime.Composable () -> Unit): ImageComposeScene? = try {
        ImageComposeScene(width = 300, height = 120, density = Density(1f), coroutineContext = Dispatchers.Unconfined) {
            RuruTheme(dark = true) { content() }
        }
    } catch (e: Throwable) {
        if (e is AssertionError) throw e
        org.junit.Assume.assumeNoException("no native Skia here", e)
        null
    }

    @Test
    fun `a switch flip composes the panel and the switch once, not once per frame`() {
        var on by mutableStateOf(false)
        var panel = 0
        val s = scene {
            Column(Modifier) {
                SideEffect { panel++ }
                Toggle(checked = on, onChange = { on = it }, label = "Wind Block")
            }
        } ?: return
        RecomposeProbe.enabled = true
        try {
            frames(s, 3)
            panel = 0
            RecomposeProbe.named.clear()
            on = true
            frames(s, 100) // 400 ms: the thumb travels the whole way
            assertTrue(panel <= 1, "the panel composed $panel times during one flip")
            assertTrue((RecomposeProbe.named["Toggle"] ?: 0) <= 1, "the switch composed ${RecomposeProbe.named["Toggle"]} times during one flip")
            on = false
            frames(s, 100)
            assertTrue(panel <= 2, "the panel composed $panel times during two flips")
        } finally {
            RecomposeProbe.enabled = false
            s.close()
        }
    }

    @Test
    fun `a slider drag does not compose the panel around it for the moves`() {
        var value by mutableIntStateOf(10)
        var panel = 0
        val s = scene {
            Column(Modifier) {
                SideEffect { panel++ }
                LevelSlider(value = 10, range = 0..30, onCommit = { value = it }, label = "Volume", live = true)
            }
        } ?: return
        RecomposeProbe.enabled = true
        try {
            frames(s, 3)
            panel = 0
            s.sendPointerEvent(PointerEventType.Press, Offset(20f, 14f))
            frames(s, 1)
            var x = 20f
            while (x < 250f) {
                x += 1f
                s.sendPointerEvent(PointerEventType.Move, Offset(x, 14f))
                frames(s, 1)
            }
            s.sendPointerEvent(PointerEventType.Release, Offset(x, 14f))
            frames(s, 100)
            assertEquals(0, panel, "the panel around the slider composed $panel times while it was dragged (the slider reads no state the panel does)")
        } finally {
            RecomposeProbe.enabled = false
            s.close()
        }
    }
}
