package io.github.langkurst.ruru.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import io.github.langkurst.ruru.app.CallNotice
import io.github.langkurst.ruru.core.ListeningMode
import org.jetbrains.skia.EncodedImageFormat
import kotlinx.coroutines.asCoroutineDispatcher
import java.io.File
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CallNoticeCardTest {
    private fun mode(name: String) = ListeningMode(0, name, isPreset = true, isEditable = false, isConfigured = true)

    private fun nodes(scene: ImageComposeScene): List<SemanticsNode> {
        val out = ArrayList<SemanticsNode>()
        fun walk(n: SemanticsNode) { out += n; n.children.forEach(::walk) }
        scene.semanticsOwners.forEach { walk(it.rootSemanticsNode) }
        return out
    }

    private fun words(n: SemanticsNode) = n.config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text }.orEmpty()

    /** Draws the notices under each other; the pictures are for a person to look at (build/call-notice). */
    private fun draw(name: String, dark: Boolean, vararg notices: CallNotice, block: (ImageComposeScene, () -> Int) -> Unit) {
        var presses = 0
        val ui = uiThread()
        val scene = ui.submit<ImageComposeScene?> {
            try {
                ImageComposeScene(380, 130 * notices.size, Density(1f), coroutineContext = ui.asCoroutineDispatcher()) {
                    RuruTheme(dark = dark, reduceMotion = true) {
                        Column(Modifier.background(Ruru.colors.night).padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) { notices.forEach { n -> CallNoticeCard(n) { presses++ } } }
                    }
                }.also { s -> for (i in 0..4) s.render(i * 50_000_000L).close() }
            } catch (e: UnsatisfiedLinkError) { println("skipped: no native Skia here (${e.message})"); null }
        }.get()
        try {
            if (scene != null) ui.submit {
                File("build/call-notice").also { it.mkdirs() }.resolve("$name.png").writeBytes(scene.render(300_000_000L).encodeToData(EncodedImageFormat.PNG)!!.bytes)
                block(scene) { presses }
            }.get()
        } finally {
            if (scene != null) ui.submit { scene.close() }.get()
            ui.shutdown()
        }
    }

    @Test
    fun `it names the program and the mode, and its button brings the old mode back`() =
        draw("dark", true, CallNotice.Started("Discord", mode("Aware"), mode("Quiet")), CallNotice.Started(null, mode("Aware"), mode("My desk at work")), CallNotice.Over(mode("Quiet"))) { scene, presses ->
            val all = nodes(scene).map(::words)
            for (line in listOf("Call in Discord", "Aware is on until it ends.", "Call started", "Call over", "Quiet is back on.")) assertTrue(all.any { line in it }, "$line: $all")
            val button = nodes(scene).first { words(it) == "Back to Quiet" && it.config.getOrNull(SemanticsActions.OnClick) != null }
            button.config[SemanticsActions.OnClick].action?.invoke()
            assertEquals(1, presses())
            assertEquals(2, nodes(scene).count { it.config.getOrNull(SemanticsActions.OnClick) != null }, "a call that is over has no button")
        }

    @Test
    fun `it fits in the longest language and in the light look`() {
        val was = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            draw("german-light", false, CallNotice.Started("GoTo Meeting", mode("Aware"), mode("Immersion")), CallNotice.Over(mode("Immersion"))) { scene, _ ->
                assertTrue(nodes(scene).any { "GoTo Meeting" in words(it) })
            }
        } finally {
            Locale.setDefault(was)
        }
    }
}
