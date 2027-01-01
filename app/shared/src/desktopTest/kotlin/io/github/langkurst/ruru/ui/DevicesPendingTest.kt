@file:OptIn(androidx.compose.ui.InternalComposeUiApi::class)

package io.github.langkurst.ruru.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import io.github.langkurst.ruru.app.DemoPlatform
import io.github.langkurst.ruru.app.HeadsetController
import io.github.langkurst.ruru.core.HeadphoneState
import io.github.langkurst.ruru.core.PairedDevice
import io.github.langkurst.ruru.ui.pages.DevicesPanel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The Devices panel's pending switch: pressing "Switch to this" shows that row as switching (spinner and a shimmering "Switching") until the
 * headphones report the device playing, or 3 s pass, and the two groups are labelled. The headphones' report is stood in for by the state
 * the panel is drawn from; the press itself goes to a controller that was never started, so nothing is sent anywhere. (Needs the native
 * Skia library; without it the checks are skipped.)
 */
class DevicesPendingTest {
    private class Rig(val scene: ImageComposeScene) {
        var t = 1_000_000_000L
        fun frames(n: Int, stepMs: Long = 16) = repeat(n) { scene.render(t).close(); t += stepMs * 1_000_000L }

        fun nodes(): List<SemanticsNode> {
            val all = ArrayList<SemanticsNode>()
            fun walk(n: SemanticsNode) {
                all += n
                n.children.forEach(::walk)
            }
            scene.semanticsOwners.forEach { walk(it.unmergedRootSemanticsNode) }
            return all
        }

        fun texts(): List<String> = nodes().mapNotNull { n -> n.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text } }

        /** Draws frames until [condition] holds (the words come from the resources on another thread), or fails after 10 s. */
        fun until(what: String, condition: () -> Boolean) {
            val end = System.nanoTime() + 10_000_000_000L
            while (!condition() && System.nanoTime() < end) { frames(1); Thread.sleep(10) }
            assertTrue(condition(), "never saw: $what")
        }

        fun press(description: String) {
            val node = nodes().firstOrNull { n -> n.config.getOrNull(SemanticsProperties.ContentDescription)?.any { it == description } == true }
                ?: error("no button '$description'")
            node.config.getOrNull(SemanticsActions.OnClick)!!.action!!.invoke()
        }
    }

    private fun devices(playing: String) = HeadphoneState(
        pairedDevices = listOf(
            PairedDevice("A", "Laptop", isActiveSource = playing == "A", isThisPhone = true, isConnected = true),
            PairedDevice("B", "Phone", isActiveSource = playing == "B", isConnected = true),
            PairedDevice("C", "Old tablet", isConnected = false),
        ),
    )

    private fun withPanel(block: (Rig, (String) -> Unit) -> Unit) {
        Locale.setDefault(Locale.ENGLISH)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        var shown by mutableStateOf(devices("A"))
        val controller = HeadsetController(DemoPlatform(), scope, demo = true)
        val scene = try {
            ImageComposeScene(width = 700, height = 700, density = Density(1f)) {
                RuruTheme(dark = true) { DevicesPanel(shown, controller) }
            }
        } catch (e: UnsatisfiedLinkError) {
            println("skipped: no native Skia here (${e.message})")
            scope.cancel()
            return
        }
        try {
            val rig = Rig(scene)
            rig.until("the Switch button") { "Switch to this" in rig.texts() }
            block(rig) { playing -> shown = devices(playing) }
        } finally {
            scene.close()
            scope.cancel()
        }
    }

    @Test
    fun `the connected and the not connected devices have their own labelled groups`() = withPanel { r, _ ->
        val texts = r.texts()
        assertTrue("Connected" in texts, "the Connected label is there: $texts")
        assertTrue("Not connected" in texts, "the Not connected label is there: $texts")
        assertEquals(1, texts.count { it == "Switch to this" }, "only the connected device that is not playing offers a switch")
        assertFalse("Switching" in texts, "nothing is switching before a press")
    }

    @Test
    fun `pressing Switch to this shows the row switching until the headphones report it, then it is playing`() = withPanel { r, report ->
        r.press("Switch the sound to Phone")
        r.until("Switching") { "Switching" in r.texts() }
        assertFalse("Switch to this" in r.texts(), "the button gives way to the pending line")
        report("B")
        r.until("Switching to go") { "Switching" !in r.texts() }
        assertTrue("Playing now" in r.texts(), "the Phone says Playing now")
        assertTrue("Connected, this device" in r.texts(), "the Laptop is no longer playing")
    }

    @Test
    fun `with no answer the row goes back after three seconds and the button returns`() = withPanel { r, _ ->
        r.press("Switch the sound to Phone")
        r.until("Switching") { "Switching" in r.texts() }
        r.until("Switching to give up") { "Switching" !in r.texts() }
        r.until("the button back") { "Switch to this" in r.texts() }
    }
}
