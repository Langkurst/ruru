@file:OptIn(androidx.compose.ui.InternalComposeUiApi::class)

package io.github.langkurst.ruru.ui

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import io.github.langkurst.ruru.app.AppModel
import io.github.langkurst.ruru.app.DemoPlatform
import io.github.langkurst.ruru.app.DeskPage
import io.github.langkurst.ruru.app.Phase
import io.github.langkurst.ruru.app.PhoneTab
import io.github.langkurst.ruru.app.eq.FakeLibraryApi
import io.github.langkurst.ruru.app.eq.LibraryModel
import io.github.langkurst.ruru.app.eq.LibraryProfile
import io.github.langkurst.ruru.app.settings.MemorySettingsStore
import io.github.langkurst.ruru.dsp.EqProfile
import io.github.langkurst.ruru.dsp.EqProfileCurve
import io.github.langkurst.ruru.dsp.FilterType
import io.github.langkurst.ruru.dsp.ParametricBand
import io.github.langkurst.ruru.ui.pages.PageAvailability
import io.github.langkurst.ruru.ui.pages.SystemKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals

class LibraryLifecycleTest {
    /** Opening the page asks twice while it is narrowed to the connected headphones: for the profiles made for any headphones, and for the ones made for these. */
    private val OPENING = 2

    private fun code(name: String) =
        EqProfile(name, "0.3.5", "Bose", "QuietComfort Ultra Headphones", EqProfileCurve.Parametric(-3.0, listOf(ParametricBand(100.0, 3.0, 0.7, FilterType.LOW_SHELF)))).toCode()

    private fun entry(id: String, votes: Int) =
        LibraryProfile(id, "Profile $id", "Bose", "QuietComfort Ultra Headphones", null, null, votes, "community", null, code(id), null)

    private fun ctrl(key: Key) = KeyEvent(key, KeyEventType.KeyDown, isCtrlPressed = true)

    private fun rig(widthDp: Int, mac: Boolean, block: (AppModel, FakeLibraryApi, LibraryModel, ImageComposeScene, (Int) -> Unit) -> Unit) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val model = AppModel(DemoPlatform(), scope, startInDemo = true)
        val api = FakeLibraryApi(listOf(entry("a", 40), entry("b", 7)))
        val library = LibraryModel(api, MemorySettingsStore(), scope, searchPauseMs = 20)
        val pages = PageAvailability(DeskPage.entries.toSet(), if (mac) SystemKind.Mac else SystemKind.Windows)
        model.start()
        try {
            runBlocking { withTimeout(20_000) { model.controller.value.state.first { it.phase == Phase.Connected } } }
            val scene = try {
                ImageComposeScene(width = widthDp, height = 720, density = Density(1f)) { RuruTheme(dark = true) { RuruScreen(model, "0.0.0", pages = pages, library = library) } }
            } catch (e: UnsatisfiedLinkError) { println("PROBE skipped no skia"); return }
            try {
                var t = 0L
                val frames = { n: Int -> repeat(n) { scene.render(t).close(); t += 50_000_000L } }
                frames(11)
                block(model, api, library, scene, frames)
            } finally { scene.close() }
        } finally { model.stop(); scope.cancel() }
    }

    /** The Library page is open on a wide window; the window is narrowed past the 880 dp breakpoint and widened again. */
    @Test fun resizingAcrossTheBreakpointDoesNotAskTheLibraryAgain() = rig(1100, false) { model, api, library, scene, frames ->
        scene.sendKeyEvent(ctrl(Key.Three)); frames(3)
        runBlocking { delay(300) }; frames(3)
        println("PROBE resize: asked after open = ${api.asked.size}, page=${model.page.value}")
        assertEquals(OPENING, api.asked.size)
        scene.constraints = Constraints.fixed(400, 720); frames(6); runBlocking { delay(300) }; frames(3)
        println("PROBE resize: asked after narrowing = ${api.asked.size}, tab=${model.tab.value}")
        scene.constraints = Constraints.fixed(1100, 720); frames(6); runBlocking { delay(300) }; frames(3)
        println("PROBE resize: asked after widening = ${api.asked.size}")
        assertEquals(OPENING, api.asked.size, "a resize is not the person opening the page")
    }

    /** Mac: Library is reached with page = Library but has no sidebar row; Ctrl+digits still map to the rows. */
    @Test fun macHasNoRowButPageStillOpens() = rig(1100, true) { model, api, library, scene, frames ->
        model.page.value = DeskPage.Library; frames(6); runBlocking { delay(300) }; frames(3)
        println("PROBE mac: asked=${api.asked.size} open=${library.ui.value.open}")
        assertEquals(OPENING, api.asked.size)
        scene.sendKeyEvent(ctrl(Key.Two)); frames(3)
        println("PROBE mac: Ctrl+2 -> ${model.page.value}")
    }

    /** Phone layout: page and tab both set by the opener; leaving via Back (tab=Sound) closes. And a desk page left at Library on a phone. */
    @Test fun phoneBackClosesLibrary() = rig(400, false) { model, api, library, scene, frames ->
        model.tab.value = PhoneTab.Library; frames(6); runBlocking { delay(300) }; frames(3)
        assertEquals(OPENING, api.asked.size)
        model.tab.value = PhoneTab.Sound; frames(6)
        println("PROBE phone: open after leaving = ${library.ui.value.open}")
        assertEquals(false, library.ui.value.open)
    }

    @Test fun escapeOnTheLibraryPageGoesBackToWhereItWasOpenedFrom() = rig(1100, false) { model, api, library, scene, frames ->
        model.page.value = DeskPage.Night; frames(3)
        model.openLibrary(); frames(6)
        assertEquals(DeskPage.Library, model.page.value)
        scene.sendKeyEvent(KeyEvent(Key.Escape, KeyEventType.KeyDown)); frames(4)
        assertEquals(DeskPage.Night, model.page.value)
        assertEquals(false, library.ui.value.open)
    }

    @Test fun backFromLibraryReturnsToTheTabItWasOpenedFrom() = rig(400, false) { model, api, library, scene, frames ->
        model.tab.value = PhoneTab.More; frames(3)
        model.openLibrary(); frames(3)
        assertEquals(PhoneTab.Library, model.tab.value)
        model.leaveLibrary(); frames(3)
        assertEquals(PhoneTab.More, model.tab.value)
    }
}
