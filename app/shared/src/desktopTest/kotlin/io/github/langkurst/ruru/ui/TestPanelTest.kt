@file:OptIn(androidx.compose.ui.InternalComposeUiApi::class)

package io.github.langkurst.ruru.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import io.github.langkurst.ruru.app.AppModel
import io.github.langkurst.ruru.app.AppState
import io.github.langkurst.ruru.app.DeskPage
import io.github.langkurst.ruru.app.Phase
import io.github.langkurst.ruru.app.PhoneTab
import io.github.langkurst.ruru.app.UnsupportedPlatform
import io.github.langkurst.ruru.app.settings.MemorySettingsStore
import io.github.langkurst.ruru.app.tools.HeadphoneTest
import io.github.langkurst.ruru.app.tools.TestAnswer
import io.github.langkurst.ruru.app.tools.TestHeadset
import io.github.langkurst.ruru.app.tools.TestSender
import io.github.langkurst.ruru.core.DeviceInfo
import io.github.langkurst.ruru.core.HeadphoneCapabilities
import io.github.langkurst.ruru.core.HeadphoneEq
import io.github.langkurst.ruru.core.HeadphoneState
import io.github.langkurst.ruru.ui.pages.LocalHeadphoneTest
import io.github.langkurst.ruru.ui.pages.TestPanel
import io.github.langkurst.ruru.vendors.DeviceFamily
import io.github.langkurst.ruru.vendors.HeadsetCommand
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.util.Locale
import java.util.concurrent.ExecutionException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The "Test my headphones" panel on screen: everything is shown before Send, and the second test explains itself before it starts. */
class TestPanelTest {
    private class Headset : TestHeadset {
        override val state = MutableStateFlow(
            AppState(
                phase = Phase.Connected, platformName = "Windows",
                headset = HeadphoneState(
                    capabilities = HeadphoneCapabilities(ownSettings = true),
                    info = DeviceInfo(modelName = "QuietComfort Ultra Headphones", firmwareVersion = "1.6.7"),
                    eq = HeadphoneEq(0, 0, 0), eqRange = -10..10, volume = 15, volumeMax = 31,
                ).let { it.copy(connection = it.connection.copy(deviceName = "Bose QC Ultra Headphones")) },
            ),
        )

        override suspend fun send(command: HeadsetCommand): Boolean {
            state.update { s ->
                s.copy(headset = when (command) {
                    is HeadsetCommand.SetEq -> s.headset.copy(eq = command.eq)
                    is HeadsetCommand.SetVolume -> s.headset.copy(volume = command.level)
                    else -> error("the test sent $command")
                })
            }
            return true
        }

        override suspend fun scan() = listOf("[1] a: 1 bytes 01", "[2] b: 1 bytes 01", "[3] c: no reply")
    }

    private class Sender : TestSender {
        val bodies = ArrayList<String>()
        override suspend fun send(body: String): TestAnswer = TestAnswer(counted = true, testers = 3, needed = 5).also { bodies += body }
        override suspend fun remove(body: String) = Unit
    }

    private fun nodes(scene: ImageComposeScene): List<SemanticsNode> {
        val out = ArrayList<SemanticsNode>()
        fun walk(n: SemanticsNode) { out += n; n.children.forEach(::walk) }
        scene.semanticsOwners.forEach { walk(it.unmergedRootSemanticsNode) }
        return out
    }

    private fun texts(scene: ImageComposeScene): List<String> = nodes(scene).mapNotNull { n -> n.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text } }

    private fun button(text: String, scene: ImageComposeScene): SemanticsNode? {
        fun holds(n: SemanticsNode): Boolean = n.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text } == text || n.children.any(::holds)
        return nodes(scene).firstOrNull { it.config.getOrNull(SemanticsActions.OnClick) != null && holds(it) }
    }

    /** The Tested or Experimental label beside the headphones' name. It opens the note that offers the test. */
    private fun chip(scene: ImageComposeScene): SemanticsNode? = nodes(scene).firstOrNull { n ->
        n.config.getOrNull(SemanticsActions.OnClick) != null && n.config.getOrNull(SemanticsProperties.ContentDescription)?.any { it == "Tested" || it == "Experimental" } == true
    }

    private fun press(text: String, scene: ImageComposeScene) {
        val node = button(text, scene) ?: error("no button '$text' in ${texts(scene)}")
        node.config.getOrNull(SemanticsActions.OnClick)!!.action!!()
    }

    private var clock = 0L
    private fun ImageComposeScene.until(what: String, check: (List<String>) -> Boolean) {
        val end = System.currentTimeMillis() + 15_000
        while (true) {
            repeat(3) { render(clock).close(); clock += 50_000_000L }
            val now = texts(this)
            if (check(now)) return
            if (System.currentTimeMillis() > end) error("never $what: $now")
            Thread.sleep(20)
        }
    }

    /** Runs [block] on a drawing thread over [content]; skipped where Skia is missing, as in the other screen tests. */
    private fun drawn(width: Int, content: @androidx.compose.runtime.Composable () -> Unit, height: Int = 2600, block: (ImageComposeScene) -> Unit) {
        Locale.setDefault(Locale.ENGLISH)
        val ui = uiThread()
        try {
            ui.submit {
                val scene = try {
                    ImageComposeScene(width = width, height = height, density = Density(1f), coroutineContext = ui.asCoroutineDispatcher()) { RuruTheme(dark = true) { content() } }
                } catch (e: UnsatisfiedLinkError) {
                    println("skipped: no native Skia here (${e.message})")
                    return@submit
                }
                try { block(scene) } finally { scene.close() }
            }.get()
        } catch (e: ExecutionException) {
            throw e.cause ?: e
        } finally {
            ui.shutdown()
        }
    }

    @Test
    fun `everything that is sent is on the screen first, and only Send sends it`() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val headset = Headset()
        val sender = Sender()
        val test = HeadphoneTest(headset, MemorySettingsStore(), sender, "0.3.9", scope, settleMs = 300)
        test.watch()
        try {
            drawn(700, { TestPanel(headset.state.value, test) }) { scene ->
                scene.until("offered") { "It changes nothing" in it.joinToString() }
                assertTrue(button("Send", scene) == null, "there is nothing to send yet")
                press("Test my headphones", scene)
                scene.until("found") { "What it found" in it }
                val shown = texts(scene)
                for (part in listOf("Bose QuietComfort Ultra Headphones", "1.6.7", "2 of 3 questions", "Windows, Ruru 0.3.9")) assertTrue(part in shown, "$part is not shown: $shown")
                assertTrue(shown.any { it.startsWith("A random code goes with it") })
                // The second test says what it changes, what it leaves and what could go wrong, before its button.
                assertTrue(shown.any { it.contains("Bass, Volume") } && "The volume only goes down." in shown)
                assertTrue(shown.any { it.startsWith("It leaves names, paired devices") } && shown.any { it.startsWith("Ruru has never changed a setting on most models") })
                assertEquals(emptyList(), sender.bodies)

                press("Start the second test", scene)
                scene.until("asked about the bass") { "1 of 2: Bass" in it && "Did you hear it change?" in it }
                assertTrue(button("Send", scene) == null, "nothing can be sent in the middle of a change")
                press("Yes", scene)
                scene.until("asked about the volume") { "2 of 2: Volume" in it && "Did you hear it change?" in it }
                press("No", scene)
                scene.until("finished") { "heard it change, put back" in it && "heard no change, put back" in it }

                press("Send", scene)
                scene.until("thanked") { all -> all.any { it.startsWith("Thank you. Testers for this model so far: 3.") } }
                assertEquals(1, sender.bodies.size)
                assertTrue(button("Send", scene) == null)
                scene.until("can be taken back") { "Take it back" in it }
            }
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `one press on another page runs the test and brings what it found onto the screen`() {
        for (wide in listOf(true, false)) {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val model = AppModel(UnsupportedPlatform("test"), scope, startInDemo = true)
            model.start()
            try {
                runBlocking { withTimeout(20_000) { model.controller.value.state.first { it.phase == Phase.Connected && it.headset.info?.modelName != null } } }
                val test = HeadphoneTest(model.controller.value, MemorySettingsStore(), Sender(), "0.3.9")
                val where = if (wide) "wide" else "narrow"
                // A window as low as a phone held upright: on a phone the panel starts far below the fold of More.
                drawn(if (wide) 1100 else 400, { CompositionLocalProvider(LocalHeadphoneTest provides test) { RuruScreen(model, "0.3.9") } }, height = 800) { scene ->
                    scene.until("$where shows the label") { chip(scene) != null }
                    assertTrue(button("Test my headphones", scene) == null, "$where: the first page has no test button until the label is opened")
                    chip(scene)!!.config.getOrNull(SemanticsActions.OnClick)!!.action!!()
                    scene.until("$where offers the test under the label") { button("Test my headphones", scene) != null }
                    press("Test my headphones", scene)
                    // No second press: the look has started, and its result scrolls into view.
                    scene.until("$where found something") { "What it found" in it }
                    scene.until("$where scrolled to it") {
                        val found = nodes(scene).first { n -> n.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text } == "What it found" }.boundsInRoot
                        found.height > 0f && found.top >= 0f && found.bottom <= 800f
                    }
                    // The scroll is asked for once: afterwards the page stays where the person puts it.
                    scene.until("$where finished arriving") { !test.ui.value.arriving }
                }
                test.close()
            } finally {
                model.stop()
                scope.cancel()
            }
        }
    }

    @Test
    fun `the test is on the Tools page and in More on a phone for every maker, and pretend headphones can't send`() {
        for (family in listOf(DeviceFamily.BOSE, DeviceFamily.SONY, DeviceFamily.APPLE_ADVERT)) for (wide in listOf(true, false)) {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val model = AppModel(UnsupportedPlatform("test"), scope, startInDemo = true, demoFamily = family)
            model.start()
            try {
                runBlocking { withTimeout(20_000) { model.controller.value.state.first { it.phase == Phase.Connected && it.headset.info?.modelName != null } } }
                val sender = Sender()
                val test = HeadphoneTest(model.controller.value, MemorySettingsStore(), sender, "0.3.9")
                model.page.value = DeskPage.Tools
                model.tab.value = PhoneTab.More
                drawn(if (wide) 1100 else 400, { CompositionLocalProvider(LocalHeadphoneTest provides test) { RuruScreen(model, "0.3.9") } }) { scene ->
                    val where = "$family ${if (wide) "wide" else "narrow"}"
                    scene.until("$where offered the test") { button("Test my headphones", scene) != null }
                    press("Test my headphones", scene)
                    scene.until("$where found something") { "What it found" in it }
                    assertTrue("These are Ruru's pretend headphones, so there is nothing to send." in texts(scene), "$where: ${texts(scene)}")
                    assertFalse(button("Send", scene) != null, "$where offers Send")
                }
                assertEquals(emptyList(), sender.bodies)
                test.close()
            } finally {
                model.stop()
                scope.cancel()
            }
        }
    }
}
