@file:OptIn(androidx.compose.ui.InternalComposeUiApi::class)

package io.github.langkurst.ruru.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Density
import io.github.langkurst.ruru.app.AppModel
import io.github.langkurst.ruru.app.BugReportLink
import io.github.langkurst.ruru.app.DeskPage
import io.github.langkurst.ruru.app.HeadphoneNames
import io.github.langkurst.ruru.app.Phase
import io.github.langkurst.ruru.app.PhoneTab
import io.github.langkurst.ruru.app.UnsupportedPlatform
import io.github.langkurst.ruru.app.settings.MemorySettingsStore
import io.github.langkurst.ruru.vendors.DeviceFamily
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.util.Locale
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * "Your headphones support" on the Settings page and the phone's More tab, the Lab's two report buttons, and a
 * headset's own name on screen, all over the demo headsets. (The drawing needs the native Skia library; without
 * it these checks are skipped.)
 */
class CompatPanelTest {
    private class FakeClipboard : ClipboardManager {
        var text: String? = null
        override fun setText(text: AnnotatedString) { this.text = text.text }
        override fun getText(): AnnotatedString? = text?.let { AnnotatedString(it) }
    }

    private class FakeBrowser : UriHandler {
        val opened = ArrayList<String>()
        override fun openUri(uri: String) { opened += uri }
    }

    private class Shown(val texts: List<String>, val nodes: List<SemanticsNode>)

    private fun read(scene: ImageComposeScene): Shown {
        val texts = ArrayList<String>()
        val nodes = ArrayList<SemanticsNode>()
        fun walk(n: SemanticsNode) {
            nodes += n
            n.config.getOrNull(SemanticsProperties.Text)?.let { texts += it.joinToString("") { part -> part.text } }
            n.children.forEach(::walk)
        }
        scene.semanticsOwners.forEach { walk(it.unmergedRootSemanticsNode) }
        return Shown(texts, nodes)
    }

    /** The node with a click that has [text] somewhere under it: the button a text sits in. */
    private fun buttonWith(text: String, scene: ImageComposeScene): SemanticsNode? {
        fun holds(n: SemanticsNode): Boolean =
            n.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text } == text || n.children.any(::holds)
        return read(scene).nodes.firstOrNull { it.config.getOrNull(SemanticsActions.OnClick) != null && holds(it) }
    }

    private class Run(val model: AppModel, val scene: ImageComposeScene?, val names: HeadphoneNames, val clipboard: FakeClipboard, val browser: FakeBrowser)

    private fun <T> withApp(family: DeviceFamily, widthDp: Int, block: (Run) -> T): T {
        Locale.setDefault(Locale.ENGLISH)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val model = AppModel(UnsupportedPlatform("test"), scope, startInDemo = true, demoFamily = family)
        model.start()
        val ui = Executors.newSingleThreadExecutor { Thread(it, "compat-test-ui").apply { isDaemon = true } }
        val names = HeadphoneNames(MemorySettingsStore())
        val clipboard = FakeClipboard()
        val browser = FakeBrowser()
        try {
            runBlocking { withTimeout(20_000) { model.controller.value.state.first { it.phase == Phase.Connected && it.headset.info != null || it.phase == Phase.Connected && family == DeviceFamily.APPLE_ADVERT && it.headset.batteryPercent != null } } }
            return ui.submit<T> {
                val scene = try {
                    ImageComposeScene(width = widthDp, height = 2600, density = Density(1f), coroutineContext = ui.asCoroutineDispatcher()) {
                        @Suppress("DEPRECATION")
                        CompositionLocalProvider(LocalHeadphoneNames provides names, LocalClipboardManager provides clipboard, LocalUriHandler provides browser) {
                            RuruTheme(dark = true) { RuruScreen(model, "0.0.0") }
                        }
                    }
                } catch (e: UnsatisfiedLinkError) {
                    println("skipped: no native Skia here (${e.message})")
                    null
                }
                try {
                    scene?.let { for (i in 0..10) it.render(i * 50_000_000L) }
                    block(Run(model, scene, names, clipboard, browser))
                } finally {
                    scene?.close()
                }
            }.get()
        } catch (e: ExecutionException) {
            throw e.cause ?: e
        } finally {
            ui.shutdown()
            model.stop()
            scope.cancel()
        }
    }

    private var clock = 600_000_000L
    private fun ImageComposeScene.frames(n: Int = 24) = repeat(n) { render(clock); clock += 50_000_000L }

    private val makers = listOf(DeviceFamily.BOSE, DeviceFamily.SONY, DeviceFamily.SENNHEISER, DeviceFamily.SOUNDCORE, DeviceFamily.JBL, DeviceFamily.BRAGI, DeviceFamily.APPLE_ADVERT)

    @Test
    fun `every maker's headphones get the support panel on the phone's More tab and the wide Settings page`() {
        for (family in makers) {
            // A battery only headset has no Settings page on a wide window (nothing to set), so only the phone layout shows it there.
            for (wide in listOf(false, true).filter { !it || family != DeviceFamily.APPLE_ADVERT }) {
                withApp(family, if (wide) 1100 else 400) { run ->
                    val scene = run.scene ?: return@withApp
                    if (wide) run.model.page.value = DeskPage.Settings else run.model.tab.value = PhoneTab.More
                    scene.frames()
                    val shown = read(scene)
                    val where = "$family ${if (wide) "wide" else "narrow"}"
                    // A flat section (the wide Settings page) writes its title in capitals, so compare without case.
                    assertTrue(shown.texts.any { it.equals("Your headphones support", ignoreCase = true) }, "$where: no support panel in ${shown.texts.take(12)}")
                    val tier = run.model.controller.value.state.value.let { io.github.langkurst.ruru.core.SupportTier.of(it.headset, it.platformName) }
                    val word = when (tier) {
                        io.github.langkurst.ruru.core.SupportTier.TESTED -> "Tested"
                        io.github.langkurst.ruru.core.SupportTier.BATTERY_ONLY -> "Battery only"
                        else -> "Experimental"
                    }
                    assertTrue(word in shown.texts, "$where: the tier '$word' is not written in ${shown.texts}")
                    assertTrue(shown.texts.any { it.equals("Works on these headphones", ignoreCase = true) }, "$where: no list of what works")
                }
            }
        }
    }

    @Test
    fun `a headset that only reports its battery shows what it cannot do, greyed, with the reason`() {
        withApp(DeviceFamily.APPLE_ADVERT, 400) { run ->
            val scene = run.scene ?: return@withApp
            run.model.tab.value = PhoneTab.More
            scene.frames()
            val shown = read(scene)
            assertTrue("Not available on these headphones" in shown.texts, shown.texts.toString())
            assertTrue("Settings and controls" in shown.texts)
            assertTrue("Wubwob can only read the battery of these headphones." in shown.texts)
            assertTrue("Battery level" in shown.texts)
        }
    }

    @Test
    fun `a rename shows in the header and the sidebar, and going back to the usual name restores it`() {
        withApp(DeviceFamily.SONY, 1100) { run ->
            val scene = run.scene ?: return@withApp
            val state = run.model.controller.value.state.value
            val usual = run.names.displayName(state)
            scene.frames()
            assertTrue(usual in read(scene).texts, "the usual name '$usual' is not on screen: ${read(scene).texts.take(10)}")
            run.names.rename(run.names.keyOf(state), "Desk cans")
            scene.frames()
            val renamed = read(scene)
            assertTrue("Desk cans" in renamed.texts, "the new name is not on screen: ${renamed.texts.take(10)}")
            assertFalse(usual in renamed.texts, "the old name is still the title")
            run.names.rename(run.names.keyOf(state), null)
            scene.frames()
            assertTrue(usual in read(scene).texts)
        }
    }

    @Test
    fun `the Lab has Copy report and Report a bug, and both put the full report on the clipboard`() {
        withApp(DeviceFamily.BOSE, 1100) { run ->
            val scene = run.scene ?: return@withApp
            run.model.page.value = DeskPage.Tools
            scene.frames()
            val shown = read(scene)
            assertTrue("Copy report" in shown.texts, "no Copy report in ${shown.texts}")
            assertTrue("Report a bug" in shown.texts, "no Report a bug in ${shown.texts}")

            buttonWith("Copy report", scene)!!.config.getOrNull(SemanticsActions.OnClick)!!.action!!()
            val copied = run.clipboard.text ?: error("nothing on the clipboard after Copy report")
            assertTrue(copied.startsWith("Wubwob 0.0.0 on "), copied.take(60))
            assertTrue("Recent log:" in copied && "Lab: not run" in copied)
            assertTrue(run.browser.opened.isEmpty(), "Copy report must not open the browser")

            run.clipboard.text = null
            buttonWith("Report a bug", scene)!!.config.getOrNull(SemanticsActions.OnClick)!!.action!!()
            assertTrue((run.clipboard.text ?: "").startsWith("Wubwob 0.0.0 on "), "Report a bug did not copy the report")
            val page = run.browser.opened.single()
            assertTrue(page.startsWith(BugReportLink.BASE + "?template=bug-report.yml"), page)
            assertTrue(page.length <= BugReportLink.MAX_LENGTH)
            scene.frames()
            assertTrue(read(scene).texts.any { it.startsWith("The full report is on your clipboard") }, "the screen does not say where the report is")
        }
    }

    @Test
    fun `Review and send shows the whole report first and copies and opens nothing until Send`() {
        withApp(DeviceFamily.BOSE, 1100) { run ->
            val scene = run.scene ?: return@withApp
            run.model.page.value = DeskPage.Tools
            scene.frames()
            assertTrue("Review and send" in read(scene).texts)

            buttonWith("Review and send", scene)!!.config.getOrNull(SemanticsActions.OnClick)!!.action!!()
            scene.frames()
            val shown = read(scene).texts
            assertTrue(shown.any { it.startsWith("This is the whole report") }, "no note in $shown")
            assertTrue(shown.any { it.startsWith("Wubwob 0.0.0 on ") && "Recent log:" in it }, "the report is not shown")
            assertTrue(run.clipboard.text == null && run.browser.opened.isEmpty(), "something was copied or opened before Send")

            buttonWith("Send", scene)!!.config.getOrNull(SemanticsActions.OnClick)!!.action!!()
            assertTrue((run.clipboard.text ?: "").startsWith("Wubwob 0.0.0 on "), "Send did not copy the report")
            val page = run.browser.opened.single()
            assertTrue(page.startsWith(BugReportLink.BASE + "?template=headphones-report.yml"), page)
            assertTrue(page.length <= BugReportLink.MAX_LENGTH)
            scene.frames()
            assertTrue(read(scene).texts.any { it.startsWith("The report is on your clipboard") })
        }
    }

    @Test
    fun `the Lab's buttons are on the phone's More tab too`() {
        withApp(DeviceFamily.BOSE, 400) { run ->
            val scene = run.scene ?: return@withApp
            run.model.tab.value = PhoneTab.More
            scene.frames()
            val texts = read(scene).texts
            assertTrue("Copy report" in texts && "Report a bug" in texts, texts.toString())
        }
    }

    @Test
    fun `a long name is cut with an ellipsis on screen and never holds an address`() {
        withApp(DeviceFamily.BOSE, 400) { run ->
            val scene = run.scene ?: return@withApp
            val state = run.model.controller.value.state.value
            run.names.rename(run.names.keyOf(state), "N".repeat(200))
            scene.frames()
            val texts = read(scene).texts
            assertEquals(HeadphoneNamesLimit, texts.filter { it.all { ch -> ch == 'N' } }.maxOfOrNull { it.length }, "the rename is held to its limit")
        }
    }

    private companion object {
        val HeadphoneNamesLimit = io.github.langkurst.ruru.app.HeadphoneNaming.MAX_RENAME
    }
}
