@file:OptIn(androidx.compose.ui.InternalComposeUiApi::class)

package io.github.langkurst.ruru.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The shared status parts, drawn off screen: the group label's capitals and count, a list row's button and selected state,
 * and the stream-in that must not hide anything under reduced motion. (The drawing needs the native Skia library; without it these are skipped.)
 */
class StatusTest {
    private fun scene(reduceMotion: Boolean = false, content: @androidx.compose.runtime.Composable () -> Unit): ImageComposeScene? = try {
        ImageComposeScene(width = 300, height = 200, density = Density(1f)) {
            RuruTheme(dark = true, reduceMotion = reduceMotion) { Column { content() } }
        }
    } catch (e: UnsatisfiedLinkError) {
        println("skipped: no native Skia here (${e.message})")
        null
    }

    private fun nodes(scene: ImageComposeScene): List<SemanticsNode> {
        val out = ArrayList<SemanticsNode>()
        fun walk(n: SemanticsNode) {
            out += n
            n.children.forEach(::walk)
        }
        scene.semanticsOwners.forEach { walk(it.rootSemanticsNode) }
        return out
    }

    private fun texts(scene: ImageComposeScene) = nodes(scene).mapNotNull { it.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { t -> t.text } }

    @Test
    fun `a group label shows its text in capitals and the count`() {
        val s = scene { GroupLabel("Connected", count = 2) } ?: return
        try {
            s.render(0L).close()
            val shown = texts(s)
            assertTrue(shown.any { "Connected" in it }, "the label is there, in sentence case: $shown")
            assertTrue(shown.any { it.endsWith("2") }, "the count is missing: $shown")
            assertTrue(nodes(s).any { it.config.getOrNull(SemanticsProperties.Heading) != null }, "a group label is a heading")
        } finally {
            s.close()
        }
    }

    @Test
    fun `a group label without a count shows no count`() {
        val s = scene { GroupLabel("Modes") } ?: return
        try {
            s.render(0L).close()
            assertEquals(listOf("Modes"), texts(s).map { it.trim() })
        } finally {
            s.close()
        }
    }

    @Test
    fun `a row with onClick can be pressed and a selected row says it is selected`() {
        var clicked = 0
        val s = scene {
            ListRow("Quiet", subtitle = "Noise 10", glyph = Glyph.Active, selected = true, onClick = { clicked++ })
            ListRow("Aware", glyph = Glyph.Idle, onClick = {})
            ListRow("Only text")
        } ?: return
        try {
            s.render(0L).close()
            val all = nodes(s)
            val quiet = all.first { n -> n.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }?.contains("Quiet") == true }
            assertNotNull(quiet.config.getOrNull(SemanticsActions.OnClick), "a row with onClick is clickable")
            assertEquals(true, quiet.config.getOrNull(SemanticsProperties.Selected), "the selected row reports selected")
            quiet.config[SemanticsActions.OnClick].action?.invoke()
            assertEquals(1, clicked)
            val aware = all.first { n -> n.config.getOrNull(SemanticsProperties.Text)?.joinToString("")?.contains("Aware") == true }
            assertTrue(aware.config.getOrNull(SemanticsProperties.Selected) != true, "an unselected row is not selected")
            val plain = all.first { n -> n.config.getOrNull(SemanticsProperties.Text)?.joinToString("")?.contains("Only text") == true }
            assertEquals(null, plain.config.getOrNull(SemanticsActions.OnClick), "a row without onClick is not a button")
            // Title and subtitle are one reading.
            assertTrue(quiet.config.getOrNull(SemanticsProperties.Text)!!.joinToString("").let { "Noise 10" in it }, "the subtitle is read with the title")
        } finally {
            s.close()
        }
    }

    /** The pixel at the middle of a 40 x 40 dp red box drawn with [index] of streamIn. */
    private fun middle(reduceMotion: Boolean, index: Int, atNs: Long): Int? {
        val s = scene(reduceMotion) { Box(Modifier.size(40.dp).streamIn(index).background(Color(0xFFFF0000))) } ?: return null
        try {
            val image = s.render(atNs).toComposeImageBitmap()
            val px = IntArray(1)
            image.readPixels(px, startX = 20, startY = 20, width = 1, height = 1)
            return px[0]
        } finally {
            s.close()
        }
    }

    private fun alphaOver(p: Int) = ((p ushr 24) and 0xFF)

    @Test
    fun `stream in shows everything at once under reduced motion and starts hidden otherwise`() {
        val reduced = middle(reduceMotion = true, index = 50, atNs = 0L) ?: return
        assertEquals(0xFF, alphaOver(reduced), "reduced motion: the box is fully there on the first frame")
        assertEquals(0xFF, (reduced shr 16) and 0xFF, "reduced motion: the box is its own red")
        // 50 steps of 40 ms is 2 s away: the first frame must not show the box yet (the test fails if the modifier does nothing).
        val moving = middle(reduceMotion = false, index = 50, atNs = 0L) ?: return
        assertTrue(alphaOver(moving) < 0xFF || ((moving shr 16) and 0xFF) < 0xFF, "moving: the box waits for its turn, got ${moving.toUInt().toString(16)}")
        // A negative index (a value update) never hides anything.
        val none = middle(reduceMotion = false, index = -1, atNs = 0L) ?: return
        assertEquals(0xFF, alphaOver(none))
        assertEquals(0xFF, (none shr 16) and 0xFF)
    }
}
