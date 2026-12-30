@file:OptIn(androidx.compose.ui.InternalComposeUiApi::class)

package io.github.langkurst.ruru.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The vote pill (the owl and the count): what a screen reader is told, that a tap calls back, that it is quiet when idle, and that reduced
 * motion stops all of its movement. (Needs the native Skia library; without it the checks are skipped.)
 */
class VotePillTest {
    private class Rig(val scene: ImageComposeScene) {
        var t = 1_000_000_000L
        fun frames(n: Int, stepMs: Long = 16) = repeat(n) { scene.render(t).close(); t += stepMs * 1_000_000L }

        fun pill(): SemanticsNode? {
            var found: SemanticsNode? = null
            fun walk(n: SemanticsNode) {
                if (found == null && n.config.getOrNull(SemanticsProperties.ContentDescription) != null) found = n
                n.children.forEach(::walk)
            }
            scene.semanticsOwners.forEach { walk(it.unmergedRootSemanticsNode) }
            return found
        }

        fun label(): String? = pill()?.config?.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ")

        /** Draws frames until the label is there (the words are loaded from the resources on another thread). */
        fun untilLabel() {
            val end = System.nanoTime() + 10_000_000_000L
            while (label() == null && System.nanoTime() < end) { frames(1); Thread.sleep(10) }
            assertTrue(label() != null, "the pill never got its label")
        }
    }

    private class State {
        var votes by mutableIntStateOf(12)
        var voted by mutableStateOf(false)
        var taps = 0
    }

    private fun withPill(reduceMotion: Boolean = false, block: (Rig, State) -> Unit) {
        Locale.setDefault(Locale.ENGLISH)
        val s = State()
        val scene = try {
            ImageComposeScene(width = 200, height = 64, density = Density(1f)) {
                RuruTheme(dark = true, reduceMotion = reduceMotion) { VotePill(s.votes, s.voted, { s.taps++ }) }
            }
        } catch (e: UnsatisfiedLinkError) {
            println("skipped: no native Skia here (${e.message})")
            return
        }
        try {
            val rig = Rig(scene)
            rig.untilLabel()
            rig.frames(40)
            block(rig, s)
        } finally {
            scene.close()
        }
    }

    @Test
    fun `a screen reader hears plain words, with the count before a vote and a way to take it back after`() = withPill { r, s ->
        assertEquals("Upvote, 12 people", r.label())
        assertEquals(Role.Button, r.pill()!!.config.getOrNull(SemanticsProperties.Role))
        s.voted = true
        s.votes = 13
        r.frames(60)
        assertEquals("Remove your upvote", r.label())
        s.voted = false
        s.votes = 1
        r.frames(60)
        assertEquals("Upvote, 1 person", r.label())
    }

    @Test
    fun `a tap, and the screen reader's own click, both call back once each`() = withPill { r, s ->
        r.scene.sendPointerEvent(PointerEventType.Press, Offset(40f, 16f))
        r.scene.sendPointerEvent(PointerEventType.Release, Offset(40f, 16f))
        r.frames(3)
        assertEquals(1, s.taps)
        r.pill()!!.config.getOrNull(SemanticsActions.OnClick)!!.action!!.invoke()
        assertEquals(2, s.taps)
    }

    @Test
    fun `nothing moves while it is idle, the owl and the number move for a vote, then it is quiet again`() = withPill { r, s ->
        r.frames(5)
        assertFalse(r.scene.hasInvalidations(), "an idle pill must not keep drawing")
        s.voted = true
        s.votes = 13
        r.frames(3)
        assertTrue(r.scene.hasInvalidations(), "the blink, the wings and the number are moving")
        r.frames(80)
        assertFalse(r.scene.hasInvalidations(), "and it settles")
        s.voted = false
        s.votes = 12
        r.frames(3)
        assertTrue(r.scene.hasInvalidations(), "taking the vote back moves too, gently")
        r.frames(80)
        assertFalse(r.scene.hasInvalidations())
    }

    @Test
    fun `with reduced motion nothing moves at all, the pill just changes`() = withPill(reduceMotion = true) { r, s ->
        s.voted = true
        s.votes = 13
        // The colour may fade, but only for the short reduced-motion fade (under 120 ms); nothing moves, so after 160 ms nothing is still running.
        r.frames(10)
        assertFalse(r.scene.hasInvalidations(), "no animation may run on with reduced motion")
        assertEquals("Remove your upvote", r.label())
    }

    @Test
    fun `big counts are written short so a row never has to wrap`() {
        assertEquals("12", compactCount(12))
        assertEquals("999", compactCount(999))
        assertEquals("1k", compactCount(1000))
        assertEquals("1.2k", compactCount(1234))
        assertEquals("9.9k", compactCount(9999))
        assertEquals("12k", compactCount(12_345))
        assertEquals("999k", compactCount(999_999))
        assertEquals("3m", compactCount(3_000_000))
        assertEquals("1.2m", compactCount(1_250_000))
    }
}
