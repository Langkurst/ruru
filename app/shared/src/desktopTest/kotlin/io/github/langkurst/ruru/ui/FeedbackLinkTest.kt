@file:OptIn(androidx.compose.ui.InternalComposeUiApi::class)

package io.github.langkurst.ruru.ui

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import io.github.langkurst.ruru.app.AppModel
import io.github.langkurst.ruru.app.DemoPlatform
import io.github.langkurst.ruru.app.FEEDBACK_URL
import io.github.langkurst.ruru.app.Phase
import io.github.langkurst.ruru.app.PhoneTab
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.File
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The Suggestions and bugs link has to be on the wide sidebar and on the phone's More tab, and the
 * address it opens has to be the one the website and the issue forms use.
 * (The drawing needs the native Skia library; without it the checks that draw are skipped.)
 */
class FeedbackLinkTest {
    private val label = "Suggestions and bugs"

    private fun texts(scene: ImageComposeScene): List<String> {
        val out = ArrayList<String>()
        fun walk(n: SemanticsNode) {
            n.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }?.let { out += it }
            n.children.forEach(::walk)
        }
        scene.semanticsOwners.forEach { walk(it.rootSemanticsNode) }
        return out
    }

    private fun withScene(widthDp: Int, block: (AppModel, ImageComposeScene) -> Unit) {
        Locale.setDefault(Locale.ENGLISH)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val model = AppModel(DemoPlatform(), scope, startInDemo = true)
        model.start()
        try {
            runBlocking { withTimeout(20_000) { model.controller.value.state.first { it.phase == Phase.Connected } } }
            val scene = try {
                ImageComposeScene(width = widthDp, height = 720, density = Density(1f)) {
                    RuruTheme(dark = true) { RuruScreen(model, "0.0.0") }
                }
            } catch (e: UnsatisfiedLinkError) {
                println("skipped: no native Skia here (${e.message})")
                return
            }
            try {
                for (i in 0..10) scene.render(i * 50_000_000L).close()
                block(model, scene)
            } finally {
                scene.close()
            }
        } finally {
            model.stop()
            scope.cancel()
        }
    }

    /** The names of what can be pressed and has no words of its own (the round buttons of the top bar). */
    private fun buttons(scene: ImageComposeScene): List<String> {
        val out = ArrayList<String>()
        fun walk(n: SemanticsNode) {
            if (n.config.getOrNull(SemanticsActions.OnClick) != null) n.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString("")?.let { out += it }
            n.children.forEach(::walk)
        }
        scene.semanticsOwners.forEach { walk(it.rootSemanticsNode) }
        return out
    }

    @Test
    fun `the top bar of a computer window has the Suggestions and bugs button`() = withScene(1100) { _, scene ->
        assertTrue(label in buttons(scene), "no \"$label\" in the top bar: ${buttons(scene)}")
    }

    @Test
    fun `the More tab shows the Suggestions and bugs link`() = withScene(400) { model, scene ->
        scene.sendPointerEvent(PointerEventType.Press, Offset(300f, 700f))
        scene.sendPointerEvent(PointerEventType.Release, Offset(300f, 700f))
        for (i in 11..30) scene.render(i * 50_000_000L).close()
        assertEquals(PhoneTab.More, model.tab.value, "the More tab did not open")
        assertTrue(label in texts(scene), "no \"$label\" on the More tab: ${texts(scene)}")
    }

    @Test
    fun `the link opens the same GitHub page as the website and the footer of the forms`() {
        assertEquals("https://github.com/Langkurst/ruru/issues/new/choose", FEEDBACK_URL)
        val root = generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
            .first { File(it, "settings.gradle.kts").isFile }
        assertTrue(FEEDBACK_URL in File(root, "site/index.html").readText(), "site/index.html does not link $FEEDBACK_URL")
        for (form in listOf("bug-report.yml", "suggestion.yml")) {
            assertTrue(File(root, ".github/ISSUE_TEMPLATE/$form").isFile, "$form is missing")
        }
    }
}
