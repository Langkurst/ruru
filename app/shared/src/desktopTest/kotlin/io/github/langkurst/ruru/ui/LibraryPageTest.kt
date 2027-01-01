@file:OptIn(androidx.compose.ui.InternalComposeUiApi::class)

package io.github.langkurst.ruru.ui

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.unit.Density
import io.github.langkurst.ruru.app.AppModel
import io.github.langkurst.ruru.app.DeskPage
import io.github.langkurst.ruru.app.DemoPlatform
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
import kotlin.test.assertTrue

/**
 * The shared library's page in the real screen, off screen and in demo mode, with a made-up library that counts every request it gets.
 * The privacy rule: starting the app, and looking at any other page, asks the library nothing; opening the Library page asks it once;
 * leaving the page lets go of it. (Needs the native Skia library; without it the checks are skipped.)
 */
class LibraryPageTest {
    private fun code(name: String) =
        EqProfile(name, "0.3.5", "Bose", "QuietComfort Ultra Headphones", EqProfileCurve.Parametric(-3.0, listOf(ParametricBand(100.0, 3.0, 0.7, FilterType.LOW_SHELF)))).toCode()

    private fun entry(id: String, votes: Int) =
        LibraryProfile(id, "Profile $id", "Bose", "QuietComfort Ultra Headphones", null, null, votes, "community", null, code(id), null)

    private class Rig(val model: AppModel, val api: FakeLibraryApi, val library: LibraryModel, val scene: ImageComposeScene) {
        var t = 0L

        fun frames(n: Int) = repeat(n) { scene.render(t).close(); t += 50_000_000L }

        /** Draws frames until [check] holds (the library answers on another thread). */
        fun until(what: String, check: () -> Boolean) {
            val end = System.nanoTime() + 10_000_000_000L
            while (!check() && System.nanoTime() < end) { frames(1); Thread.sleep(10) }
            assertTrue(check(), what)
        }
    }

    private fun withApp(widthDp: Int, pages: PageAvailability? = null, block: (Rig) -> Unit) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val model = AppModel(DemoPlatform(), scope, startInDemo = true)
        val api = FakeLibraryApi(listOf(entry("a", 40), entry("b", 7)))
        val library = LibraryModel(api, MemorySettingsStore(), scope, searchPauseMs = 20)
        model.start()
        try {
            runBlocking { withTimeout(20_000) { model.controller.value.state.first { it.phase == Phase.Connected } } }
            val scene = try {
                ImageComposeScene(width = widthDp, height = 720, density = Density(1f)) {
                    RuruTheme(dark = true) { RuruScreen(model, "0.0.0", pages = pages, library = library) }
                }
            } catch (e: UnsatisfiedLinkError) {
                println("skipped: no native Skia here (${e.message})")
                return
            }
            try {
                val rig = Rig(model, api, library, scene)
                rig.frames(11)
                block(rig)
            } finally {
                scene.close()
            }
        } finally {
            model.stop()
            scope.cancel()
        }
    }

    private fun ctrl(key: Key) = KeyEvent(key, KeyEventType.KeyDown, isCtrlPressed = true)
    private val everything = PageAvailability(DeskPage.entries.toSet(), SystemKind.Windows)

    @Test
    fun `starting the app and visiting its other pages makes no library request`() = withApp(1100, everything) { r ->
        runBlocking { delay(300) }
        r.frames(6)
        assertEquals(0, r.api.asked.size, "nothing is asked at start")
        // The other four tabs, and the two pages that open from Settings: none of them asks either.
        for (key in listOf(Key.Three, Key.Four, Key.Five, Key.One)) {
            r.scene.sendKeyEvent(ctrl(key))
            r.frames(12)
            runBlocking { delay(100) }
        }
        for (page in listOf(DeskPage.Night, DeskPage.Tools)) {
            r.model.page.value = page
            r.frames(12)
            runBlocking { delay(100) }
        }
        assertEquals(0, r.api.asked.size, "no other page asks the library")
        assertEquals(false, r.library.ui.value.open)
    }

    @Test
    fun `the Library is the second tab, and opening it asks the library once`() = withApp(1100, everything) { r ->
        r.scene.sendKeyEvent(ctrl(Key.Two))
        r.frames(2)
        assertEquals(DeskPage.Library, r.model.page.value, "Ctrl+2 is the second tab")
        r.until("asked") { r.api.asked.size == 2 && r.library.ui.value.answered }
        assertEquals(listOf("a", "b"), r.library.ui.value.profiles.map { it.id })
        r.frames(10)
        assertEquals(2, r.api.asked.size, "once for each group, not on every frame")
        // Leaving the page lets go of the library; coming back asks again, because the person opened it again.
        r.scene.sendKeyEvent(ctrl(Key.One))
        r.until("closed") { !r.library.ui.value.open }
        r.scene.sendKeyEvent(ctrl(Key.Two))
        r.until("asked again") { r.api.asked.size == 4 }
    }

    @Test
    fun `with no library in the build there is no Library row`() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val model = AppModel(DemoPlatform(), scope, startInDemo = true)
        model.start()
        try {
            runBlocking { withTimeout(20_000) { model.controller.value.state.first { it.phase == Phase.Connected } } }
            val scene = try {
                ImageComposeScene(width = 1100, height = 720, density = Density(1f)) { RuruTheme(dark = true) { RuruScreen(model, "0.0.0", pages = everything) } }
            } catch (e: UnsatisfiedLinkError) {
                println("skipped: no native Skia here (${e.message})")
                return
            }
            try {
                for (i in 0..10) scene.render(i * 50_000_000L).close()
                scene.sendKeyEvent(ctrl(Key.Two))
                for (i in 11..14) scene.render(i * 50_000_000L).close()
                assertEquals(DeskPage.Equaliser, model.page.value, "Ctrl+2 is the Equaliser when there is no library")
            } finally {
                scene.close()
            }
        } finally {
            model.stop()
            scope.cancel()
        }
    }

    @Test
    fun `on a phone the Sound tab asks nothing and the Library step asks once`() = withApp(400, everything) { r ->
        r.model.tab.value = PhoneTab.Sound
        r.frames(12)
        runBlocking { delay(200) }
        assertEquals(0, r.api.asked.size, "the card that leads to the page asks nothing")
        r.model.tab.value = PhoneTab.Library
        r.until("asked") { r.api.asked.size == 2 && r.library.ui.value.answered }
        r.model.tab.value = PhoneTab.Sound
        r.until("closed") { !r.library.ui.value.open }
    }
}
