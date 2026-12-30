@file:OptIn(androidx.compose.ui.InternalComposeUiApi::class)

package io.github.langkurst.ruru.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.ui.unit.dp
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
        scene.render(clock).close()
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

    private fun composed(name: String) = RecomposeProbe.named[name] ?: 0

    /** Runs [body] with the probe on and the counts cleared after the first frames (the words and fonts load then). */
    private fun probing(s: ImageComposeScene, body: () -> Unit) {
        RecomposeProbe.enabled = true
        try {
            repeat(5) { frames(s, 4); Thread.sleep(20) }
            RecomposeProbe.named.clear()
            body()
        } finally {
            RecomposeProbe.enabled = false
            s.close()
        }
    }

    @Test
    fun `the number chip fading in and out does not compose the slider`() {
        val s = scene { LevelSlider(value = 10, range = 0..30, onCommit = { }, label = "Volume", live = true, chip = true) } ?: return
        probing(s) {
            s.sendPointerEvent(PointerEventType.Press, Offset(100f, 14f))
            frames(s, 60) // the chip fades in over 120 ms
            s.sendPointerEvent(PointerEventType.Release, Offset(100f, 14f))
            frames(s, 80) // and out over 160 ms
            assertTrue(composed("LevelSlider") <= 1, "the slider composed ${composed("LevelSlider")} times while the chip faded in and out")
        }
    }

    @Test
    fun `the gliding pill does not compose the segmented control once per frame`() {
        var selected by mutableIntStateOf(0)
        val s = scene { Segmented(listOf(0 to "Off", 1 to "Still", 2 to "Motion"), selected, { selected = it }, "Immersive Audio") } ?: return
        probing(s) {
            selected = 2
            frames(s, 100) // the block glides for 240 ms and the labels cross-fade
            selected = 0
            frames(s, 100)
            assertTrue(composed("Segmented") <= 3, "the segmented control composed ${composed("Segmented")} times during two glides")
        }
    }

    @Test
    fun `a rolling figure does not compose once per frame`() {
        var text by mutableStateOf("22 of 31")
        val s = scene { RollingFigure(text, Ruru.type.mono, Ruru.colors.ink) } ?: return
        probing(s) {
            UserInput.reset()
            UserInput.pressed()
            text = "23 of 31"
            frames(s, 80) // the roll takes 180 ms
            UserInput.pressed()
            text = "24 of 31"
            frames(s, 80)
            assertTrue(composed("RollingFigure") <= 4, "the figure composed ${composed("RollingFigure")} times during two rolls")
            UserInput.reset()
        }
    }

    @Test
    fun `the saved star does not compose once per frame`() {
        var fav by mutableStateOf(false)
        val s = scene { FavouriteStar("Quiet", fav) { fav = it } } ?: return
        probing(s) {
            fav = true
            frames(s, 80) // the pop takes 200 ms
            fav = false
            frames(s, 80)
            assertTrue(composed("FavouriteStar") <= 3, "the star composed ${composed("FavouriteStar")} times while it popped and faded")
        }
    }

    @Test
    fun `a pressed button does not compose once per frame`() {
        val interaction = androidx.compose.foundation.interaction.MutableInteractionSource()
        val s = scene { Box(Modifier.pressSpring(interaction).size(80.dp, 40.dp)) } ?: return
        probing(s) {
            val press = androidx.compose.foundation.interaction.PressInteraction.Press(Offset.Zero)
            kotlinx.coroutines.runBlocking { interaction.emit(press) }
            frames(s, 60) // dips over 120 ms
            kotlinx.coroutines.runBlocking { interaction.emit(androidx.compose.foundation.interaction.PressInteraction.Release(press)) }
            frames(s, 80) // and springs back
            assertTrue(composed("pressSpring") <= 3, "the press scale composed ${composed("pressSpring")} times for one press")
        }
    }

    @Test
    fun `the status strip fading and lifting does not compose it once per frame`() {
        fun app(phase: io.github.langkurst.ruru.app.Phase, battery: Int, charging: Boolean? = null) = io.github.langkurst.ruru.app.AppState(
            phase = phase,
            headset = io.github.langkurst.ruru.core.HeadphoneState(batteryPercent = battery, isCharging = charging),
        )
        var state by mutableStateOf(app(io.github.langkurst.ruru.app.Phase.Starting, 80))
        val s = scene { StatusStrip(state, null, connectedMs = 100_000) } ?: return
        probing(s) {
            state = app(io.github.langkurst.ruru.app.Phase.Connected, 9, false) // the low battery shows: it fades in and lifts
            frames(s, 100)
            state = app(io.github.langkurst.ruru.app.Phase.Connected, 9, true) // charging: it fades out
            frames(s, 100)
            assertTrue(composed("StatusStrip") <= 8, "the strip composed ${composed("StatusStrip")} times while it came and went")
        }
    }

    @Test
    fun `a tick drawing itself does not compose once per frame`() {
        val s = scene { DrawnTick(Ruru.colors.calm) } ?: return
        probing(s) {
            // Composed again as a new tick, it draws over 250 ms: only the start counts.
            frames(s, 80)
            assertTrue(composed("DrawnTick") <= 1, "the tick composed ${composed("DrawnTick")} times while it drew")
        }
    }

    @Test
    fun `a hold ring filling does not compose the button once per frame`() {
        val s = scene { QuietButton("Remove", { }, small = true, onHold = { }) } ?: return
        probing(s) {
            s.sendPointerEvent(PointerEventType.Press, Offset(10f, 10f))
            frames(s, 100) // the ring fills for 400 ms
            s.sendPointerEvent(PointerEventType.Release, Offset(10f, 10f))
            frames(s, 80) // and drains
            assertTrue(composed("QuietButton") <= 6, "the button composed ${composed("QuietButton")} times for a short hold")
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
            RecomposeProbe.named.clear()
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
            // The slider itself: its thumb is read while drawing, so about 230 moves compose it at most for the first press, never once per move.
            assertTrue(composed("LevelSlider") <= 2, "the slider composed ${composed("LevelSlider")} times during one drag")
        } finally {
            RecomposeProbe.enabled = false
            s.close()
        }
    }
}
