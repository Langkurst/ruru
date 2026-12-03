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
import io.github.langkurst.ruru.app.DemoPlatform
import io.github.langkurst.ruru.app.Phase
import io.github.langkurst.ruru.app.eq.FakeLibraryApi
import io.github.langkurst.ruru.app.eq.LibraryModel
import io.github.langkurst.ruru.app.eq.LibraryProfile
import io.github.langkurst.ruru.app.eq.LibraryReason
import io.github.langkurst.ruru.app.eq.LibrarySort
import io.github.langkurst.ruru.app.eq.LibraryVersion
import io.github.langkurst.ruru.app.eq.ProfilePrompter
import io.github.langkurst.ruru.app.settings.MemorySettingsStore
import io.github.langkurst.ruru.dsp.EqProfile
import io.github.langkurst.ruru.dsp.EqProfileCurve
import io.github.langkurst.ruru.dsp.FilterType
import io.github.langkurst.ruru.dsp.ParametricBand
import io.github.langkurst.ruru.ui.pages.LibraryPageHost
import io.github.langkurst.ruru.ui.pages.LocalLibrary
import io.github.langkurst.ruru.ui.pages.LocalProfilePrompter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The Library page as a person sees it, off screen, with a made-up library: the sort tabs and chips, a row's name, tags and versions, the
 * vote pill, hidden rows, and the row menu (what it offers, reporting, hiding). Everything is found by the words a screen reader gets.
 * (Needs the native Skia library; without it the checks are skipped.)
 */
class LibraryV2PageTest {
    private val ownerA = "3f9a1c0d7b2e4a65c8d1e0f3a4b5c6d7"
    private val ownerB = "9c4e2b7a1d5f08364ae9c1b2d3e4f5a6"

    private fun code(name: String) =
        EqProfile(name, "0.3.6", "Bose", "QuietComfort Ultra Headphones", EqProfileCurve.Parametric(-3.0, listOf(ParametricBand(100.0, 3.0, 0.7, FilterType.LOW_SHELF)))).toCode()

    private fun entry(id: String, title: String, votes: Int, name: String? = null, tags: List<String> = emptyList(), owner: String? = null, version: Int = 1, versions: Int = 1) =
        LibraryProfile(id, title, "Bose", "QuietComfort Ultra Headphones", null, null, votes, "community", null, code(title), "2026-12-01", name, tags, version, versions, "2026-12-01", owner)

    private class Rig(val scene: ImageComposeScene, val api: FakeLibraryApi, val library: LibraryModel) {
        var t = 1_000_000_000L
        fun frames(n: Int) = repeat(n) { scene.render(t); t += 50_000_000L }

        /** Every node of every window (the page and any open menu), words merged the way a screen reader gets them. */
        fun nodes(): List<SemanticsNode> {
            val out = ArrayList<SemanticsNode>()
            fun walk(n: SemanticsNode) { out += n; n.children.forEach(::walk) }
            scene.semanticsOwners.forEach { walk(it.rootSemanticsNode) }
            return out
        }

        fun words(n: SemanticsNode): List<String> =
            (n.config.getOrNull(SemanticsProperties.Text)?.map { it.text } ?: emptyList()) + (n.config.getOrNull(SemanticsProperties.ContentDescription) ?: emptyList())

        fun all(): List<String> = nodes().flatMap(::words)

        fun has(text: String) = all().any { it == text }

        fun find(text: String): List<SemanticsNode> = nodes().filter { n -> words(n).any { it == text } && n.config.getOrNull(SemanticsActions.OnClick) != null }

        fun click(text: String, nth: Int = 0) {
            val node = find(text).getOrNull(nth) ?: error("nothing to press says \"$text\"; there is: ${all().filter { it.isNotBlank() }.distinct()}")
            node.config.getOrNull(SemanticsActions.OnClick)!!.action!!.invoke()
            frames(4)
        }

        fun until(what: String, check: () -> Boolean) {
            val end = System.nanoTime() + 10_000_000_000L
            while (!check() && System.nanoTime() < end) { frames(1); Thread.sleep(10) }
            assertTrue(check(), "$what; there is: ${all().filter { it.isNotBlank() }.distinct()}")
        }
    }

    private class Taps {
        val tried = ArrayList<String>()
        val managed = ArrayList<String>()
    }

    private fun withPage(ownerTag: String? = null, withHooks: Boolean = false, block: (Rig, Taps) -> Unit) {
        Locale.setDefault(Locale.ENGLISH)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val model = AppModel(DemoPlatform(), scope, startInDemo = true)
        val taps = Taps()
        val versions = mapOf(
            "b2" to listOf(LibraryVersion(2, code("v2"), "2026-11-21T09:30:00Z"), LibraryVersion(1, code("v1"), "2026-11-12T20:05:00Z")),
        )
        val api = FakeLibraryApi(
            listOf(
                entry("b1", "Harman target", 482, tags = listOf("neutral")),
                entry("b2", "Warm evening", 213, name = "Aroha", tags = listOf("warm", "vocals"), owner = ownerA, version = 3, versions = 3),
                entry("b4", "Bass, but tidy", 58, name = "Sam", tags = listOf("bass"), owner = ownerB),
                entry("b5", "Far too much bass", 4, name = "Sam", owner = ownerB),
            ),
            weekFrom = "2026-11-26",
            versionsOf = versions,
        )
        val settings = MemorySettingsStore().also {
            it.putString(LibraryModel.VOTED_KEY, "b2")
            it.putString(LibraryModel.HIDDEN_KEY, "b5")
        }
        val library = LibraryModel(api, settings, scope, searchPauseMs = 20)
        library.setHeadphones("Bose", "QuietComfort Ultra Headphones")
        model.start()
        try {
            runBlocking { withTimeout(20_000) { model.controller.value.state.first { it.phase == Phase.Connected } } }
            val controller = model.controller.value
            val state = controller.state.value
            val scene = try {
                ImageComposeScene(width = 1000, height = 2400, density = Density(1f)) {
                    RuruTheme(dark = true) {
                        CompositionLocalProvider(LocalLibrary provides library, LocalProfilePrompter provides ProfilePrompter()) {
                            LibraryPageHost(
                                state, controller, ownerTag = ownerTag,
                                onTry = if (withHooks) ({ taps.tried += it.id }) else null,
                                onManage = if (withHooks) ({ taps.managed += it.id }) else null,
                            )
                        }
                    }
                }
            } catch (e: UnsatisfiedLinkError) {
                println("skipped: no native Skia here (${e.message})")
                return
            }
            try {
                val rig = Rig(scene, api, library)
                library.open()
                rig.until("the rows") { rig.has("Warm evening") && rig.has("Harman target") }
                rig.frames(20)
                block(rig, taps)
            } finally {
                scene.close()
            }
        } finally {
            model.stop()
            scope.cancel()
        }
    }

    @Test
    fun `the tabs, the chips and a row show names, tags, versions and the vote in plain words`() = withPage { r, _ ->
        for (word in listOf("Top", "Trending", "New", "This week", "Saved", "Bass", "Neutral", "Warm", "Bright", "Vocals", "Gaming", "Films", "Podcasts", "All headphones")) {
            assertTrue(r.has(word), "missing \"$word\"")
        }
        assertTrue(r.has("Shared by Aroha"))
        assertTrue(r.all().any { it == "Shared by Aroha. Show more from this person" }, "the name is a button")
        assertTrue(r.has("Version 3") && r.has("Earlier versions (2)"))
        assertFalse(r.has("Version 1"), "a profile with one version shows no version line")
        // Tags are quiet chips under the title; chip text and row text both exist ("Warm" is also a filter chip, so look for the second).
        assertEquals(2, r.all().count { it == "Warm" })
        // The vote: not yet voted says how many, this install's own vote offers to take it back.
        assertTrue(r.has("Upvote, 482 people"))
        assertTrue(r.has("Remove your upvote"))
        assertFalse(r.has("Upvote, 213 people"), "a voted row never says Upvote")
        // The row this person hid is left out, and one quiet button says so.
        assertFalse(r.has("Far too much bass"))
        assertTrue(r.has("Show hidden (1)"))
    }

    @Test
    fun `Show hidden brings the hidden row back dimmed, and Show again puts it back for good`() = withPage { r, _ ->
        r.click("Show hidden (1)")
        r.until("shown") { r.has("Far too much bass") && r.has("Hide them again") }
        r.click("More options", nth = r.all().filter { it == "More options" }.size - 1)
        r.until("menu") { r.has("Show again") }
        r.click("Show again")
        r.until("unhidden") { r.library.ui.value.hidden.isEmpty() }
        assertFalse(r.has("Show hidden (1)"))
    }

    @Test
    fun `a sort tab, a tag chip and an uploader each ask the library`() = withPage { r, _ ->
        r.click("Trending")
        r.until("trending asked") { r.api.asked.last().sort == LibrarySort.TRENDING && !r.library.ui.value.loading }
        r.click("Bass")
        r.until("bass asked") { r.api.asked.last().tag == "bass" && !r.library.ui.value.loading }
        assertTrue(r.has("Bass, but tidy") && !r.has("Warm evening"))
        r.click("Bass")
        r.until("tag lifted") { r.api.asked.last().tag == null && !r.library.ui.value.loading }
        r.click("Shared by Aroha. Show more from this person")
        r.until("owner asked") { r.api.asked.last().owner == ownerA && !r.library.ui.value.loading }
        assertTrue(r.has("More from Aroha. Remove filter"))
        assertEquals(null, r.api.asked.last().maker, "an uploader's profiles are shown for every headphone")
        assertTrue(r.has("Warm evening") && !r.has("Harman target"))
        r.click("More from Aroha. Remove filter")
        r.until("lifted") { r.library.ui.value.owner == null && r.has("Harman target") }
    }

    @Test
    fun `earlier versions open in place with their date and Add, and close again`() = withPage { r, _ ->
        r.click("Earlier versions (2)")
        r.until("versions") { r.has("Version 2") && r.has("2026-11-21") && r.has("2026-11-12") }
        assertTrue(r.has("Hide earlier versions"))
        assertFalse(r.has("Try"), "no Try buttons unless the page is given a way to try")
        r.click("Hide earlier versions")
        r.until("closed") { !r.has("Version 2") }
        assertTrue(r.has("Earlier versions (2)"))
    }

    @Test
    fun `pressing the vote takes the upvote back, and pressing an open one votes`() = withPage { r, _ ->
        r.click("Remove your upvote")
        r.until("taken back") { r.api.unvotesSent.size == 1 && r.has("Upvote, 213 people") }
        r.click("Upvote, 482 people")
        r.until("voted") { r.api.votesSent.size == 1 && r.has("Remove your upvote") }
    }

    @Test
    fun `the row menu offers the plain actions, reports with one of three reasons, and hides with Undo`() = withPage { r, _ ->
        // Row order is Top: Harman target, Warm evening, Bass, but tidy. Open the menu of the first row.
        r.click("More options", nth = 0)
        r.until("menu") { r.has("Share link") }
        for (item in listOf("Share link", "Copy code", "Save", "Report", "Hide for me")) assertTrue(r.has(item), "the menu should offer $item")
        assertFalse(r.has("Try for 30 seconds"), "Try only appears when the page is given a way to try")
        assertFalse(r.has("Manage"))
        r.click("Share link")
        r.until("copied") { r.has("Link copied") }
        r.click("More options", nth = 0)
        r.until("menu again") { r.has("Report") }
        r.click("Report")
        r.until("reasons") { r.has("Rude or offensive name") && r.has("Sounds wrong") && r.has("Spam") }
        r.click("Spam")
        r.until("reported") { r.api.reportsSent.size == 1 && r.has("Thanks. We'll take a look.") }
        assertEquals("b1", r.api.reportsSent.single().first)
        assertEquals(LibraryReason.SPAM, r.api.reportsSent.single().third)
        // The same row cannot be reported twice: the menu says it was.
        r.click("More options", nth = 0)
        r.until("menu third") { r.has("Reported") }
        assertFalse(r.has("Report"))
        r.click("Hide for me")
        r.until("hidden") { r.has("Hidden for you") && !r.has("Harman target") }
        r.click("Undo")
        r.until("undone") { r.has("Harman target") }
    }

    @Test
    fun `your own rows say Yours and offer Manage, Try is there when the page can try, and nothing to report or hide`() = withPage(ownerTag = ownerA, withHooks = true) { r, taps ->
        assertTrue(r.has("Yours"))
        // Warm evening is the second row; its menu has no Report or Hide.
        r.click("More options", nth = 1)
        r.until("menu") { r.has("Manage") }
        for (item in listOf("Try for 30 seconds", "Manage", "Share link", "Copy code", "Save")) assertTrue(r.has(item), "the menu should offer $item")
        assertFalse(r.has("Report") || r.has("Hide for me"), "you do not report or hide your own profile")
        r.click("Manage")
        assertEquals(listOf("b2"), taps.managed)
        // Someone else's row can be tried but not managed.
        r.click("More options", nth = 0)
        r.until("menu 2") { r.has("Try for 30 seconds") }
        assertFalse(r.has("Manage"))
        r.click("Try for 30 seconds")
        assertEquals(listOf("b1"), taps.tried)
    }
}
