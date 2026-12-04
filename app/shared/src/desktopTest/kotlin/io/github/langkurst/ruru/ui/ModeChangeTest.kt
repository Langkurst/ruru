@file:OptIn(androidx.compose.ui.InternalComposeUiApi::class)

package io.github.langkurst.ruru.ui

import androidx.compose.runtime.CompositionLocalProvider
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
import io.github.langkurst.ruru.core.ListeningMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The pending change in the listening-mode list: choosing a mode shows the spinner and "Switching" on its row until the headphones
 * report it, then the activity line says it was confirmed and how long it took; with no answer the row goes back by itself.
 * The headphones are played by a state the test changes (nothing is sent: the controller is never started).
 * (The drawing needs the native Skia library; without it the scene tests are skipped.)
 */
/** Runs work on the one thread that owns a scene. */
private class UiThread(private val ex: java.util.concurrent.ExecutorService) {
    operator fun <T> invoke(work: () -> T): T = try {
        ex.submit<T> { work() }.get()
    } catch (e: ExecutionException) {
        throw e.cause ?: e
    }
}

class ModeChangeTest {
    private val modes = listOf(
        ListeningMode(0, "Quiet", isPreset = true, isEditable = false, isConfigured = true),
        ListeningMode(1, "Aware", isPreset = true, isEditable = false, isConfigured = true),
        ListeningMode(2, "Immersion", isPreset = true, isEditable = false, isConfigured = true),
    )

    @Test
    fun `choosing another mode makes it pending and confirming records its name and time`() {
        val c = ModeChange()
        assertNull(c.pending)
        assertNull(c.confirmed, "nothing is confirmed before the first change")
        c.choose(1, current = 0)
        assertEquals(1, c.pending)
        c.confirm("Aware")
        assertNull(c.pending)
        assertEquals("Aware", c.confirmed?.name)
        assertTrue((c.confirmed?.millis ?: -1L) >= 0L)
        c.choose(2, current = 1)
        assertNull(c.confirmed, "a new change clears the old line")
    }

    @Test
    fun `choosing the mode the headphones are already in waits for nothing, and giving up only drops the same mode`() {
        val c = ModeChange()
        c.choose(0, current = 0)
        assertNull(c.pending)
        c.choose(1, current = 0)
        c.giveUp(2)
        assertEquals(1, c.pending, "an old timeout must not drop a newer choice")
        c.giveUp(1)
        assertNull(c.pending)
        assertNull(c.confirmed, "giving up says nothing")
    }

    @Test
    fun `choosing the pending mode again starts a fresh wait`() {
        val c = ModeChange()
        c.choose(1, current = 0)
        val first = c.attempt
        c.choose(1, current = 0)
        assertEquals(1, c.pending)
        assertTrue(c.attempt > first, "a second tap must restart the timeout, not leave the first one running")
    }

    @Test
    fun `the confirmed line goes when the headphones later move to another mode`() {
        val c = ModeChange()
        c.choose(1, current = 0)
        c.confirm("Aware")
        c.noteCurrent(1)
        assertEquals("Aware", c.confirmed?.name, "still in the confirmed mode, so the line stays")
        c.noteCurrent(2)
        assertNull(c.confirmed, "the mode changed (the headphone button, say), so the line would be wrong")
    }

    @Test
    fun `a change with no name to show confirms nothing`() {
        val c = ModeChange()
        c.choose(1, current = 0)
        c.confirm("  ")
        assertNull(c.pending)
        assertNull(c.confirmed, "no line that reads ' confirmed by the headphones'")
    }

    @Test
    fun `the time is shown in seconds with one decimal and the language's own decimal mark`() {
        assertEquals("0.4", secondsText(380, "."))
        assertEquals("0.0", secondsText(20, "."))
        assertEquals("1,3", secondsText(1_260, ","))
        assertEquals("12.0", secondsText(11_980, "."))
    }

    private fun texts(scene: ImageComposeScene): List<String> {
        val out = ArrayList<String>()
        fun walk(n: SemanticsNode) {
            n.config.getOrNull(SemanticsProperties.Text)?.let { out += it.joinToString("") { t -> t.text } }
            n.children.forEach(::walk)
        }
        scene.semanticsOwners.forEach { walk(it.rootSemanticsNode) }
        return out
    }

    private fun press(scene: ImageComposeScene, label: String) {
        val found = ArrayList<SemanticsNode>()
        fun walk(n: SemanticsNode) {
            if (n.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }?.contains(label) == true &&
                n.config.getOrNull(SemanticsActions.OnClick) != null
            ) found += n
            n.children.forEach(::walk)
        }
        scene.semanticsOwners.forEach { walk(it.rootSemanticsNode) }
        val node = assertNotNull(found.firstOrNull(), "no pressable row named $label")
        node.config[SemanticsActions.OnClick].action?.invoke()
    }

    /**
     * Draws the mode list on one thread that owns the scene and runs [block] on the test thread, which reaches the scene through `onUi`
     * (so the scene's own clock can run while the test waits). `report` is what the headphones say their mode now is.
     */
    private fun withList(timeoutMs: Long = MODE_PENDING_MS, block: (ImageComposeScene, UiThread, (Int) -> Unit) -> Unit) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val controller = HeadsetController(DemoPlatform(), scope, demo = true)
        val ui = Executors.newSingleThreadExecutor { Thread(it, "mode-change-test-ui").apply { isDaemon = true } }
        val change = ModeChange(timeoutMs)
        var headset by mutableStateOf(HeadphoneState(currentModeIndex = 0, modes = modes))
        val onUi = UiThread(ui)
        var scene: ImageComposeScene? = null
        try {
            scene = onUi {
                try {
                    ImageComposeScene(width = 360, height = 420, density = Density(1f), coroutineContext = ui.asCoroutineDispatcher()) {
                        RuruTheme(dark = true, reduceMotion = true) {
                            CompositionLocalProvider(LocalDesk provides true) { ModesPanel(headset, controller, change = change) }
                        }
                    }.also { for (i in 0..4) it.render(i * 50_000_000L) }
                } catch (e: UnsatisfiedLinkError) {
                    println("skipped: no native Skia here (${e.message})")
                    null
                }
            }
            scene?.let { block(it, onUi) { index -> onUi { headset = headset.copy(currentModeIndex = index) } } }
        } finally {
            scene?.let { s -> onUi { s.close() } }
            ui.shutdown()
            scope.cancel()
        }
    }

    @Test
    fun `a chosen mode shows Switching until the headphones report it, then the activity line appears`() = withList { scene, onUi, report ->
        var t = 300_000_000L
        fun frames(n: Int = 3) = onUi { repeat(n) { scene.render(t); t += 50_000_000L } }
        fun tap(label: String) = onUi { press(scene, label) }
        fun shown() = onUi { texts(scene) }
        frames()
        assertTrue(shown().none { "confirmed by the headphones" in it }, "no activity line before the first change: ${shown()}")
        assertTrue(shown().none { it.contains("Switching") })
        tap("Aware")
        frames()
        val waiting = shown()
        assertTrue(waiting.any { it.contains("Aware") && it.contains("Switching") }, "the chosen row says Switching until the headphones answer: $waiting")
        assertTrue(waiting.none { it.contains("confirmed by the headphones") }, "nothing is confirmed yet: $waiting")
        report(1)
        frames()
        val done = shown()
        assertTrue(done.none { it.contains("Switching") }, "Switching goes once the headphones report the mode: $done")
        assertTrue(done.any { it.startsWith("Aware confirmed by the headphones") }, "the activity line names the mode: $done")
        assertTrue(done.any { Regex("""\d+\.\d s""").matches(it.trim()) }, "the activity line shows how long it took: $done")
        report(2)
        frames()
        val moved = shown()
        assertTrue(moved.none { it.contains("confirmed by the headphones") }, "the line goes once the headphones are in another mode: $moved")
    }

    @Test
    fun `with no answer the row goes back by itself and nothing is said`() = withList(timeoutMs = 250L) { scene, onUi, _ ->
        var t = 300_000_000L
        fun frames(n: Int = 3) = onUi { repeat(n) { scene.render(t); t += 50_000_000L } }
        fun tap(label: String) = onUi { press(scene, label) }
        fun shown() = onUi { texts(scene) }
        tap("Immersion")
        frames()
        assertTrue(shown().any { it.contains("Immersion") && it.contains("Switching") }, "pending first: ${shown()}")
        Thread.sleep(700)
        frames(6)
        val after = shown()
        assertTrue(after.none { it.contains("Switching") }, "the pending state is dropped after the timeout: $after")
        assertTrue(after.none { it.contains("confirmed by the headphones") }, "an unanswered change is not confirmed: $after")
    }
}
