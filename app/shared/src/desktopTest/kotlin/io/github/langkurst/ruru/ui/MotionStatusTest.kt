package io.github.langkurst.ruru.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.langkurst.ruru.app.AppState
import io.github.langkurst.ruru.app.Phase
import io.github.langkurst.ruru.core.HeadphoneState
import io.github.langkurst.ruru.ui.res.Res
import io.github.langkurst.ruru.ui.res.header_connected
import io.github.langkurst.ruru.ui.res.header_connecting
import io.github.langkurst.ruru.ui.res.status_label
import io.github.langkurst.ruru.ui.res.status_strip_battery_low
import io.github.langkurst.ruru.ui.res.status_strip_switching
import org.jetbrains.compose.resources.stringResource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Touches 8 and 9: the status strip and the STATUS stamp. Frames are saved to shots/motion-*.png. */
class MotionStatusTest {
    private fun state(phase: Phase, battery: Int? = null, charging: Boolean? = null) =
        AppState(phase = phase, headset = HeadphoneState(batteryPercent = battery, isCharging = charging))

    // ---- 8. what the strip says
    @Test
    fun `the strip says only what the controller already knows, most important first`() {
        val connecting = Phase.Connecting("QC")
        assertEquals(StripKind.Connecting, stripKind(connecting, 10, false, "Quiet", true))
        assertEquals(StripKind.Switching("Quiet"), stripKind(Phase.Connected, 10, false, "Quiet", true), "a mode change waiting beats a low battery")
        assertEquals(StripKind.LowBattery(14), stripKind(Phase.Connected, 14, false, null, true), "under 15 per cent beats the connected tick")
        assertEquals(StripKind.LowBattery(0), stripKind(Phase.Connected, 0, null, null, false))
        assertEquals(StripKind.Connected, stripKind(Phase.Connected, 15, false, null, true), "15 is not low")
        assertNull(stripKind(Phase.Connected, 80, false, null, false), "nothing to say: no strip")
        assertNull(stripKind(Phase.Connected, 5, true, null, false), "charging is not a low battery")
        assertNull(stripKind(Phase.NoHeadset(null), 5, false, null, true), "no headphones, no strip (the page says so itself)")
        assertEquals(StripKind.SaveFailed, stripKind(Phase.NoHeadset(null), 5, false, null, true, saveFailed = true), "a failed save is said whatever else is going on")
        assertNull(stripKind(Phase.Starting, null, null, null, true))
    }

    /** Pixels that are not the night background. */
    private fun ink(h: MotionHarness, image: org.jetbrains.skia.Image): Int {
        val p = h.pixels(image)
        val bg = p[p.size - 1]
        return p.count { it != bg }
    }

    /** How much light is on the screen above the background (it grows as something fades in, even where no new pixel is touched). */
    private fun glow(h: MotionHarness, image: org.jetbrains.skia.Image): Long {
        val p = h.pixels(image)
        val bg = (p[p.size - 1] shr 16) and 0xFF
        return p.sumOf { (((it shr 16) and 0xFF) - bg).coerceAtLeast(0).toLong() }
    }

    /** Strings come from the resource files on another thread: let them arrive in real time without moving the animation much. */
    private fun warm(h: MotionHarness) = repeat(40) { h.advance(1); Thread.sleep(15) }

    @Test
    fun `the strip fades up, then the connected tick leaves after three seconds`() {
        var app by mutableStateOf(state(Phase.Starting))
        val h = MotionHarness.open(320, 90) {
            // Reading the words once up front loads them, so the strip's own first frame has its text.
            stringResource(Res.string.header_connected); stringResource(Res.string.header_connecting)
            Column { StatusStrip(app, null, connectedMs = 1_500) }
        } ?: return
        try {
            warm(h)
            app = state(Phase.Connected, battery = 80)
            val a = h.advance(8)
            val b = h.advance(40)
            val c = h.advance(500)
            h.capture("strip-1-start", a)
            h.capture("strip-2-growing", b)
            h.capture("strip-3-shown", c)
            val (na, nb, nc) = Triple(glow(h, a), glow(h, b), glow(h, c))
            assertTrue(na < nb && nb < nc, "it fades in: $na < $nb < $nc")
            val mid = h.advance(400)
            assertEquals(ink(h, c), ink(h, mid), "it stays still while it is shown (tick drawn): ${ink(h, mid)}")
            // The delay runs in real time (as it does in the app), so wait it out for real, then let the fade play.
            Thread.sleep(1_700)
            h.advance(20)
            val gone = h.advance(500)
            assertEquals(0, ink(h, gone), "and is gone once the three seconds and the fade are up")
        } finally {
            h.close()
        }
    }

    @Test
    fun `nothing below the strip moves while it fades in and out`() {
        var waiting by mutableStateOf<String?>(null)
        val app = state(Phase.Connected, battery = 80)
        val h = MotionHarness.open(320, 120) {
            stringResource(Res.string.status_strip_switching, "Quiet")
            Column {
                StatusStrip(app, waiting, connectedMs = 100)
                androidx.compose.foundation.layout.Box(
                    androidx.compose.ui.Modifier.fillMaxWidth().height(10.dp).background(androidx.compose.ui.graphics.Color.White),
                )
            }
        } ?: return
        try {
            warm(h)
            Thread.sleep(300)
            h.advance(600)
            fun markerTop(img: org.jetbrains.skia.Image): Int {
                val p = h.pixels(img)
                return (0 until 120).firstOrNull { y -> ((p[y * 320 + 300] shr 16) and 0xFF) > 200 } ?: -1
            }
            val before = markerTop(h.advance(20))
            waiting = "Quiet"
            // The room for the strip is there from the first frame; while it fades in the marker stays where it is.
            val during = listOf(8, 24, 60, 120, 300).map { markerTop(h.advance(it)) }
            assertEquals(1, during.toSet().size, "the content below does not move while the strip fades in: $during")
            assertTrue(during.first() > before, "it made room once: $before then $during")
            waiting = null
            val leaving = listOf(8, 40, 100).map { markerTop(h.advance(it)) }
            assertEquals(listOf(during.first()), leaving.distinct(), "nor while it fades out: $leaving")
            assertEquals(before, markerTop(h.advance(400)), "and the room is given back once it has gone")
        } finally {
            h.close()
        }
    }

    @Test
    fun `where the screen already says connected the strip leaves the connected tick out`() {
        var app by mutableStateOf(state(Phase.Starting))
        val h = MotionHarness.open(320, 90) {
            stringResource(Res.string.header_connected)
            Column { StatusStrip(app, null, connectedMs = 100, connectedTick = false) }
        } ?: return
        try {
            warm(h)
            app = state(Phase.Connected, battery = 80)
            h.advance(100)
            Thread.sleep(150)
            assertEquals(0, ink(h, h.advance(300)), "no strip, so \"Connected\" is said once (by the header)")
        } finally {
            h.close()
        }
    }

    @Test
    fun `the strip says it is connecting while the link comes back`() {
        val app = state(Phase.Connecting("QC"), battery = 80)
        val h = MotionHarness.open(320, 90) {
            stringResource(Res.string.header_connecting)
            Column { StatusStrip(app, null, connectedMs = 100) }
        } ?: return
        try {
            warm(h)
            Thread.sleep(300)
            val shown = h.advance(600)
            h.capture("strip-connecting", shown)
            assertTrue(ink(h, shown) > 100, "the connecting line is drawn")
        } finally {
            h.close()
        }
    }

    @Test
    fun `a low battery stays until it is charged`() {
        var app by mutableStateOf(state(Phase.Connected, battery = 9, charging = false))
        val h = MotionHarness.open(320, 90) {
            stringResource(Res.string.status_strip_battery_low, 9)
            Column { StatusStrip(app, null, connectedMs = 100) }
        } ?: return
        try {
            warm(h)
            Thread.sleep(300)
            h.advance(2000)
            val shown = h.advance(100)
            h.capture("strip-low-battery", shown)
            assertTrue(ink(h, shown) > 100, "still there after the connected tick's three seconds")
            app = state(Phase.Connected, battery = 9, charging = true)
            val gone = h.advance(600)
            assertEquals(0, ink(h, gone), "gone as soon as it charges")
        } finally {
            h.close()
        }
    }

    @Test
    fun `a mode change waiting shows its name until the headphones answer`() {
        var waiting by mutableStateOf<String?>(null)
        val app = state(Phase.Connected, battery = 80)
        val h = MotionHarness.open(320, 90) {
            stringResource(Res.string.status_strip_switching, "Quiet")
            Column { StatusStrip(app, waiting, connectedMs = 100) }
        } ?: return
        try {
            warm(h)
            Thread.sleep(300)
            h.advance(600)
            assertEquals(0, ink(h, h.advance(300)), "nothing to say yet")
            waiting = "Quiet"
            val shown = h.advance(500)
            h.capture("strip-switching", shown)
            assertTrue(ink(h, shown) > 100)
            waiting = null
            assertEquals(0, ink(h, h.advance(600)))
        } finally {
            h.close()
        }
    }

    @Test
    fun `with reduced motion the strip only fades, and is whole within a tenth of a second`() {
        var app by mutableStateOf(state(Phase.Starting))
        val h = MotionHarness.open(320, 90, reduceMotion = true) {
            stringResource(Res.string.header_connected)
            Column { StatusStrip(app, null, connectedMs = 60_000) }
        } ?: return
        try {
            warm(h)
            app = state(Phase.Connected, battery = 80)
            val a = h.advance(130)
            val b = h.advance(400)
            assertEquals(ink(h, b), ink(h, a), "all of it is there after 130 ms; nothing grows")
        } finally {
            h.close()
        }
    }

    // ---- 9. STATUS
    @Test
    fun `the status stamp has the label over the value and leaves out a last seen it cannot fill`() {
        val h = MotionHarness.open(260, 60) {
            stringResource(Res.string.status_label); stringResource(Res.string.header_connected)
            StatusStamp(state(Phase.Connected, battery = 80))
        } ?: return
        try {
            warm(h)
            val img = h.advance(60)
            h.capture("status-stamp", img)
            assertTrue(ink(h, img) > 100, "the label and the value are drawn")
            val p = h.pixels(img)
            // Two lines: some ink in the top 16 px (the label) and some below it (the value) and no third block of ink far below.
            fun rows(range: IntRange) = range.count { y -> (0 until 260).any { x -> p[y * 260 + x] != p[p.size - 1] } }
            assertTrue(rows(0..15) > 3 && rows(16..40) > 3 && rows(45..59) == 0, "label over value, nothing else")
        } finally {
            h.close()
        }
    }
}
