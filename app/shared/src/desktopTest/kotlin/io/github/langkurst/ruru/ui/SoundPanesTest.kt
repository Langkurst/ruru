@file:OptIn(androidx.compose.ui.InternalComposeUiApi::class)

package io.github.langkurst.ruru.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import io.github.langkurst.ruru.app.AppState
import io.github.langkurst.ruru.app.DemoPlatform
import io.github.langkurst.ruru.app.HeadsetController
import io.github.langkurst.ruru.app.Phase
import io.github.langkurst.ruru.core.HeadphoneCapabilities
import io.github.langkurst.ruru.core.HeadphoneState
import io.github.langkurst.ruru.core.ListeningMode
import io.github.langkurst.ruru.core.NoiseSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The wide Sound page's cards: the modes card for a built-in mode and for one of the person's own, its editor and its question, the line after a
 * confirmed change, the dial and the equaliser. Nothing is sent: the controller is
 * never started. (The drawing needs the native Skia library; without it the scene tests are skipped.)
 */
class SoundPanesTest {
    private class OnUi(private val ex: ExecutorService) {
        operator fun <T> invoke(work: () -> T): T = try {
            ex.submit<T> { work() }.get()
        } catch (e: ExecutionException) {
            throw e.cause ?: e
        }
    }

    private val modes = listOf(
        ListeningMode(0, "Quiet", isPreset = true, isEditable = false, isConfigured = true),
        ListeningMode(1, "Aware", isPreset = true, isEditable = false, isConfigured = true),
        ListeningMode(2, "Commute", isPreset = false, isEditable = true, isConfigured = true, settings = NoiseSettings(cancellingLevel = 7, windBlock = true)),
        ListeningMode(3, "", isPreset = false, isEditable = true, isConfigured = false),
    )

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
        assertNotNull(found.firstOrNull(), "nothing to press named $label").config[SemanticsActions.OnClick].action?.invoke()
    }

    private fun boundsOf(scene: ImageComposeScene, match: (String) -> Boolean): Rect? {
        var found: Rect? = null
        fun walk(n: SemanticsNode) {
            val t = n.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }
            val d = n.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString("")
            if (found == null && ((t != null && match(t)) || (d != null && match(d)))) found = n.boundsInRoot
            n.children.forEach(::walk)
        }
        scene.semanticsOwners.forEach { walk(it.rootSemanticsNode) }
        return found
    }

    private val defaultHeadset = HeadphoneState(currentModeIndex = 0, modes = modes, noise = NoiseSettings())

    private fun withPage(
        headset: HeadphoneState = defaultHeadset,
        width: Int = 1000,
        height: Int = 640,
        block: (ImageComposeScene, OnUi, (Int) -> Unit) -> Unit,
    ) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val controller = HeadsetController(DemoPlatform(), scope, demo = true)
        val ui = uiThread()
        var state by mutableStateOf(AppState(Phase.Connected, headset))
        val onUi = OnUi(ui)
        var scene: ImageComposeScene? = null
        try {
            scene = onUi {
                try {
                    ImageComposeScene(width = width, height = height, density = Density(1f), coroutineContext = ui.asCoroutineDispatcher()) {
                        RuruTheme(dark = true, reduceMotion = true) {
                            CompositionLocalProvider(LocalDesk provides true) { SoundPanes(state, controller, onOpenEqualiser = null) }
                        }
                    }.also { for (i in 0..4) it.render(i * 50_000_000L).close() }
                } catch (e: UnsatisfiedLinkError) {
                    println("skipped: no native Skia here (${e.message})")
                    null
                }
            }
            scene?.let { block(it, onUi) { index -> onUi { state = state.copy(headset = state.headset.copy(currentModeIndex = index)) } } }
        } finally {
            scene?.let { s -> onUi { s.close() } }
            ui.shutdown()
            scope.cancel()
        }
    }

    @Test
    fun `the modes say which are built in, and a built-in mode's card says it cannot be changed`() = withPage { scene, onUi, _ ->
        val shown = onUi { texts(scene) }
        assertTrue(shown.any { it.contains("Quiet") && it.contains("Built in") }, "a built-in mode says so: $shown")
        assertTrue(shown.none { it.contains("Commute") && it.contains("Built in") }, "an own mode does not: $shown")
        assertTrue(shown.any { it == "Its settings are fixed." }, "a built-in mode cannot be changed: $shown")
        assertTrue(shown.any { it.startsWith("Make your own mode") }, "the link to make one, since a slot is free: $shown")
        assertTrue(shown.none { it == "Remove" }, "no Remove for a built-in mode: $shown")
        assertTrue(shown.any { it.contains("Commute") && it.contains("Noise 7, Wind Block") }, "an own mode shows its summary: $shown")
    }

    @Test
    fun `the make-your-own link opens the new-mode editor`() = withPage { scene, onUi, _ ->
        onUi { press(scene, "Make your own mode") }
        onUi { for (i in 5..8) scene.render(i * 50_000_000L).close() }
        val shown = onUi { texts(scene) }
        assertTrue(shown.any { it.startsWith("Name for the new mode") }, "the editor is open: $shown")
    }

    @Test
    fun `an own mode shows Remove, and it asks first`() = withPage { scene, onUi, report ->
        report(2)
        onUi { for (i in 5..8) scene.render(i * 50_000_000L).close() }
        val shown = onUi { texts(scene) }
        assertTrue(shown.any { it == "Remove" }, "Remove for the person's own mode: $shown")
        assertTrue(shown.none { it == "Its settings are fixed." }, "an own mode can be changed: $shown")
        onUi { press(scene, "Remove") }
        onUi { for (i in 9..12) scene.render(i * 50_000_000L).close() }
        val asked = onUi { texts(scene) }
        assertTrue(asked.any { it.contains("Commute") && it.contains("?") }, "the remove confirm names the mode: $asked")
    }

    @Test
    fun `a chosen mode shows Switching, then the line under the modes says it is confirmed`() = withPage { scene, onUi, report ->
        var t = 300_000_000L
        fun frames(n: Int = 3) = onUi { repeat(n) { scene.render(t).close(); t += 50_000_000L } }
        assertTrue(onUi { texts(scene) }.none { "confirmed by the headphones" in it })
        onUi { press(scene, "Aware") }
        frames()
        assertTrue(onUi { texts(scene) }.any { it.contains("Aware") && it.contains("Switching") }, "the row says Switching until the headphones answer")
        report(1)
        frames(8)
        val done = onUi { texts(scene) }
        assertTrue(done.none { it.contains("Switching") }, "Switching goes once the headphones report the mode: $done")
        assertTrue(done.any { it.startsWith("Aware confirmed by the headphones") }, "the activity line names the mode: $done")
    }

    @Test
    fun `nothing on the page moves when a mode is pressed or when the headphones answer`() = withPage { scene, onUi, report ->
        var t = 300_000_000L
        fun top(): Float? { repeat(8) { scene.render(t).close(); t += 50_000_000L }; return boundsOf(scene) { it.contains("Commute") }?.top }
        val before = onUi { top() }
        assertNotNull(before)
        onUi { press(scene, "Aware") }
        assertEquals(before, onUi { top() }, "while it switches")
        report(1)
        assertEquals(before, onUi { top() }, "once they have answered")
        val line = onUi { boundsOf(scene) { it.startsWith("Aware confirmed") } }
        assertTrue(line != null && line.height >= 13f, "the line under the modes shows whole letters: $line")
    }

    @Test
    fun `a link's arrow is drawn but not part of its words`() = withPage { scene, onUi, _ ->
        val shown = onUi { texts(scene) }
        assertTrue(shown.any { it == "Make your own mode" }, "the link reads as its words only: $shown")
        assertTrue(shown.none { it.contains("→") }, "the arrow is hidden from screen readers: $shown")
    }

    @Test
    fun `the remove question opens in the modes card, right under the button that asked`() = withPage { scene, onUi, report ->
        report(2)
        onUi { for (i in 5..8) scene.render(i * 50_000_000L).close() }
        val button = onUi { boundsOf(scene) { it == "Remove" } }!!
        onUi { press(scene, "Remove") }
        onUi { for (i in 9..12) scene.render(i * 50_000_000L).close() }
        val ask = onUi { boundsOf(scene) { it.startsWith("Remove Commute?") } }
        assertNotNull(ask, "the confirm is shown")
        val tile = onUi { boundsOf(scene) { it.contains("Quiet") && it.contains("Built in") } }!!
        assertTrue(ask.top >= button.bottom && ask.top - button.bottom < 60f, "the question is right under the button: $ask under $button")
        assertTrue(ask.bottom <= tile.top, "and above the modes: $ask, $tile")
    }

    @Test
    fun `removing while the new-mode editor is open closes the editor`() = withPage { scene, onUi, report ->
        report(2)
        onUi { for (i in 5..8) scene.render(i * 50_000_000L).close() }
        onUi { press(scene, "Add a mode") }
        onUi { for (i in 9..12) scene.render(i * 50_000_000L).close() }
        assertTrue(onUi { texts(scene) }.any { it.startsWith("Name for the new mode") }, "the editor opened")
        onUi { press(scene, "Remove") }
        onUi { for (i in 13..16) scene.render(i * 50_000_000L).close() }
        val shown = onUi { texts(scene) }
        assertTrue(shown.none { it.startsWith("Name for the new mode") }, "the editor closed: $shown")
        assertTrue(shown.any { it.startsWith("Remove Commute?") }, "the confirm is shown: $shown")
    }

    @Test
    fun `the new-mode editor is scrolled into view when the page is taller than the window`() = withPage(height = 330) { scene, onUi, _ ->
        onUi { press(scene, "Make your own mode") }
        onUi { for (i in 5..20) scene.render(i * 50_000_000L).close() }
        val field = onUi { boundsOf(scene) { it.startsWith("Name for the new mode") } }
        assertNotNull(field, "the editor is open")
        assertTrue(field.bottom <= 330f && field.top >= 0f, "the editor is in view: $field")
    }

    private val locked = HeadphoneCapabilities(liveNoiseControl = false)

    @Test
    fun `controls that are off say why when the header does not`() {
        // No modes at all, and a mode that is neither built in nor editable: the header has no "Can't be changed", so the section says it.
        val none = HeadphoneState(modes = emptyList(), noise = NoiseSettings(), capabilities = locked)
        withPage(headset = none) { scene, onUi, _ ->
            assertTrue(onUi { texts(scene) }.any { it.contains("can't be changed") }, "no modes: the noise section explains")
        }
        val fixed = listOf(ListeningMode(0, "Fixed", isPreset = false, isEditable = false, isConfigured = true))
        val odd = HeadphoneState(currentModeIndex = 0, modes = fixed, noise = NoiseSettings(), capabilities = locked)
        withPage(headset = odd) { scene, onUi, _ ->
            assertTrue(onUi { texts(scene) }.any { it.contains("Fixed is built into") }, "a locked own mode: the noise section explains")
        }
    }

    @Test
    fun `a built-in mode says it once, in the header`() = withPage(headset = defaultHeadset.copy(capabilities = locked)) { scene, onUi, _ ->
        val shown = onUi { texts(scene) }
        assertTrue(shown.any { it == "Its settings are fixed." }, "the header says it: $shown")
        assertTrue(shown.none { it.contains("built into the headphones") }, "the noise section does not repeat it: $shown")
    }

    @Test
    fun `the favourite star is a 32dp target`() = withPage(headset = defaultHeadset.copy(capabilities = HeadphoneCapabilities(favoriteModes = true))) { scene, onUi, _ ->
        val star = onUi { boundsOf(scene) { it.startsWith("Add Quiet to favourites") } }
        assertNotNull(star, "a star on the first row")
        assertTrue(star.height >= 32f && star.width >= 32f, "the star keeps 32dp: $star")
    }

    /** The dial: what a screen reader hears, and where its cards sit. */
    private fun dial(scene: ImageComposeScene): SemanticsNode {
        var found: SemanticsNode? = null
        fun walk(n: SemanticsNode) {
            if (n.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString("") == "Noise cancelling level") found = n
            n.children.forEach(::walk)
        }
        scene.semanticsOwners.forEach { walk(it.rootSemanticsNode) }
        return assertNotNull(found, "no dial")
    }

    @Test
    fun `the dial is read as a level from 0 to 10 and can be set in one of the person's own modes`() = withPage(headset = defaultHeadset.copy(currentModeIndex = 2, noise = NoiseSettings(cancellingLevel = 7), capabilities = locked)) { scene, onUi, report ->
        val range = onUi { dial(scene).config[SemanticsProperties.ProgressBarRangeInfo] }
        assertEquals(7f, range.current)
        assertEquals(0f..10f, range.range)
        assertNotNull(onUi { dial(scene).config.getOrNull(SemanticsActions.SetProgress) }, "an own mode's dial can be turned")
        report(0)
        onUi { for (i in 5..8) scene.render(i * 50_000_000L).close() }
        assertEquals(null, onUi { dial(scene).config.getOrNull(SemanticsActions.SetProgress) }, "a built-in mode's dial cannot, when the headphones have no live control")
    }

    @Test
    fun `the cards stand three, two and one to a row as the window narrows`() {
        val all = defaultHeadset.copy(eq = io.github.langkurst.ruru.core.HeadphoneEq())
        fun places(width: Int): List<Rect> {
            var out = emptyList<Rect>()
            withPage(all, width = width, height = 1800) { scene, onUi, _ -> out = onUi { listOf(dial(scene).boundsInRoot, boundsOf(scene) { it == "Listening mode" }!!, boundsOf(scene) { it == "Equaliser in the headphones" }!!) } }
            return out
        }
        val wide = places(1240)
        if (wide.isEmpty()) return
        assertTrue(wide[0].right < wide[1].left && wide[1].right < wide[2].left && wide[2].top < 100f, "three beside each other: $wide")
        val middle = places(960)
        assertTrue(middle[0].right < middle[1].left && middle[2].top > middle[0].bottom, "two, with the equaliser under them: $middle")
        val narrow = places(700)
        assertTrue(narrow[1].top > narrow[0].bottom && narrow[2].top > narrow[1].bottom, "one under the other: $narrow")
    }

    @Test
    fun `Wind Block and Immersive Audio each have one plain line saying what they do`() = withPage { scene, onUi, _ ->
        val shown = onUi { texts(scene) }
        assertTrue(shown.any { it == "Cuts the rush of wind across the microphones." }, "what Wind Block does: $shown")
        assertTrue(shown.any { it == "Makes the sound seem to come from around you." }, "what Immersive Audio does: $shown")
        assertTrue(shown.count { it == "Cuts the rush of wind across the microphones." } == 1, "said once: $shown")
    }

    private val tilted = defaultHeadset.copy(eq = io.github.langkurst.ruru.core.HeadphoneEq(3, 0, -2))

    @Test
    fun `a tap on Reset to flat asks first and changes nothing`() = withPage(tilted) { scene, onUi, _ ->
        assertTrue(onUi { texts(scene) }.none { it.startsWith("Reset the equaliser") }, "no question before the tap")
        onUi { press(scene, "Reset to flat") }
        onUi { for (i in 9..12) scene.render(i * 50_000_000L).close() }
        val shown = onUi { texts(scene) }
        assertTrue(shown.any { it == "Reset the equaliser to flat?" }, "the question is asked: $shown")
        assertTrue(shown.any { it == "Reset" } && shown.any { it == "Cancel" }, "with Reset and Cancel: $shown")
        onUi { press(scene, "Cancel") }
        onUi { for (i in 13..16) scene.render(i * 50_000_000L).close() }
        assertTrue(onUi { texts(scene) }.none { it.startsWith("Reset the equaliser") }, "Cancel closes it")
    }

    private fun focusedText(scene: ImageComposeScene): String? {
        var found: String? = null
        fun walk(n: SemanticsNode) {
            if (found == null && n.config.getOrNull(SemanticsProperties.Focused) == true) found = n.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }
            n.children.forEach(::walk)
        }
        scene.semanticsOwners.forEach { walk(it.rootSemanticsNode) }
        return found
    }

    @Test
    fun `the Reset question takes the place of the link in the equaliser's card, takes the focus, and Cancel gives it back`() = withPage(tilted) { scene, onUi, _ ->
        val link = onUi { boundsOf(scene) { it == "Reset to flat" } }!!
        val label = onUi { boundsOf(scene) { it == "Equaliser in the headphones" } }!!
        onUi { press(scene, "Reset to flat") }
        onUi { for (i in 9..16) scene.render(i * 50_000_000L).close() }
        onUi {
            val dir = java.io.File(System.getProperty("user.dir")).resolve("../../shots").also { it.mkdirs() }
            scene.render(17 * 50_000_000L).encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)?.bytes?.let { dir.resolve("motion-reset-question.png").writeBytes(it) }
        }
        val question = onUi { boundsOf(scene) { it == "Reset the equaliser to flat?" } }!!
        assertTrue(question.left < link.right && question.top > label.top, "the question is where the link was: $question, $link, under $label")
        assertTrue(question.top <= link.bottom, "it starts at the height of the link: $question and $link")
        assertEquals("Cancel", onUi { focusedText(scene) }, "the focus moves to the question, on the safe answer")
        onUi { press(scene, "Cancel") }
        onUi { for (i in 17..24) scene.render(i * 50_000_000L).close() }
        assertEquals("Reset to flat", onUi { focusedText(scene) }, "Cancel gives the focus back to the link")
    }

    @Test
    fun `holding Reset to flat skips the question`() = withPage(tilted) { scene, onUi, _ ->
        val b = onUi { boundsOf(scene) { it == "Reset to flat" } }!!
        val at = androidx.compose.ui.geometry.Offset((b.left + b.right) / 2f, (b.top + b.bottom) / 2f)
        onUi { scene.sendPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Press, at) }
        var t = 1_000_000_000L
        onUi { repeat(160) { scene.render(t).close(); t += 4_166_667L } }
        assertTrue(onUi { texts(scene) }.none { it.startsWith("Reset the equaliser") }, "no question while holding")
        onUi { repeat(60) { scene.render(t).close(); t += 4_166_667L } }
        onUi { scene.sendPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Release, at) }
        onUi { repeat(10) { scene.render(t).close(); t += 4_166_667L } }
        assertTrue(onUi { texts(scene) }.none { it.startsWith("Reset the equaliser") }, "a hold acts at once and does not ask")
    }
}
