@file:OptIn(androidx.compose.ui.InternalComposeUiApi::class)

package io.github.langkurst.ruru.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import io.github.langkurst.ruru.app.AppModel
import io.github.langkurst.ruru.app.DemoPlatform
import io.github.langkurst.ruru.app.HeadsetController
import io.github.langkurst.ruru.app.Phase
import io.github.langkurst.ruru.app.eq.EqBackendStatus
import io.github.langkurst.ruru.app.eq.EqSetupAction
import io.github.langkurst.ruru.app.eq.EqSetupKind
import io.github.langkurst.ruru.app.eq.FakeEqBackend
import io.github.langkurst.ruru.app.eq.FakeLibraryApi
import io.github.langkurst.ruru.app.eq.LibraryModel
import io.github.langkurst.ruru.app.eq.LibraryProfile
import io.github.langkurst.ruru.app.eq.LibraryReason
import io.github.langkurst.ruru.app.eq.LibrarySort
import io.github.langkurst.ruru.app.eq.LibraryVersion
import io.github.langkurst.ruru.app.eq.OwnerKeys
import io.github.langkurst.ruru.app.eq.ProEqModel
import io.github.langkurst.ruru.app.eq.ProfilePrompt
import io.github.langkurst.ruru.app.eq.ProfilePrompter
import io.github.langkurst.ruru.app.settings.MemorySettingsStore
import io.github.langkurst.ruru.core.HeadphoneEq
import io.github.langkurst.ruru.dsp.EqProfile
import io.github.langkurst.ruru.dsp.EqProfileCurve
import io.github.langkurst.ruru.dsp.FilterType
import io.github.langkurst.ruru.dsp.ParametricBand
import io.github.langkurst.ruru.link.Words
import io.github.langkurst.ruru.ui.pages.LibraryPageHost
import io.github.langkurst.ruru.ui.pages.LocalLibrary
import io.github.langkurst.ruru.ui.pages.LocalOpenEqualiser
import io.github.langkurst.ruru.ui.pages.LocalProEq
import io.github.langkurst.ruru.ui.pages.LocalProfilePrompter
import io.github.langkurst.ruru.ui.pages.LocalSystemKind
import io.github.langkurst.ruru.ui.pages.SystemKind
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
 * The Library page as a person sees it, off screen, with a made-up library: the sort tabs and filters, a row's name, tags and versions, the
 * vote pill, hidden rows, and the row menu (what it offers, reporting, hiding). Everything is found by the words a screen reader gets.
 * (Needs the native Skia library; without it the checks are skipped.)
 */
class LibraryV2PageTest {
    private val tagA = "3f9a1c0d7b2e4a65c8d1e0f3a4b5c6d7"
    private val tagB = "9c4e2b7a1d5f08364ae9c1b2d3e4f5a6"

    private fun code(name: String) =
        EqProfile(name, "0.3.6", "Bose", "QuietComfort Ultra Headphones", EqProfileCurve.Parametric(-3.0, listOf(ParametricBand(100.0, 3.0, 0.7, FilterType.LOW_SHELF)))).toCode()

    private fun entry(id: String, title: String, votes: Int, name: String? = null, tags: List<String> = emptyList(), owner: String? = null, version: Int = 1, versions: Int = 1) =
        LibraryProfile(id, title, "Bose", "QuietComfort Ultra Headphones", null, null, votes, "community", null, code(title), "2026-12-01", name, tags, version, versions, "2026-12-01", owner?.let { OwnerKeys.markFor(it, id) })

    private class Rig(val scene: ImageComposeScene, val api: FakeLibraryApi, val library: LibraryModel) {
        var t = 1_000_000_000L
        fun frames(n: Int) = repeat(n) { scene.render(t).close(); t += 50_000_000L }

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

        /** The texts that were cut short with "...". */
        fun ellipsized(): List<String> = nodes().mapNotNull { n ->
            val get = n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action ?: return@mapNotNull null
            val layouts = ArrayList<androidx.compose.ui.text.TextLayoutResult>()
            if (get(layouts) && layouts.isNotEmpty() && layouts[0].let { l -> l.getLineEnd(l.lineCount - 1, visibleEnd = true) < l.layoutInput.text.text.trimEnd().length }) layouts[0].layoutInput.text.text else null
        }

        fun top(text: String): Float = nodes().first { n -> words(n).any { it == text } }.boundsInRoot.top

        fun height(text: String): Float = nodes().first { n -> words(n).any { it == text } }.boundsInRoot.height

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
        val managed = ArrayList<String>()
        var escapes = 0
        var backs = 0
        var equaliser = 0
        val prompter = ProfilePrompter()
        lateinit var controller: HeadsetController
    }

    private fun withPage(
        ownerTag: String? = null,
        withHooks: Boolean = false,
        rows: List<LibraryProfile>? = null,
        hide: String? = "b5",
        width: Int = 1000,
        height: Int = 2400,
        fontScale: Float = 1f,
        dark: Boolean = true,
        locale: Locale = Locale.ENGLISH,
        waitFor: String = "Warm evening",
        shot: String? = null,
        desk: Boolean = false,
        saved: String? = null,
        /** Windows with Equalizer APO not set up, and headphones with no bass, mid and treble of their own (or, when false, none connected). */
        noneCanPlay: Boolean? = null,
        block: (Rig, Taps) -> Unit,
    ) {
        Locale.setDefault(locale)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val model = AppModel(DemoPlatform(), scope, startInDemo = true)
        val taps = Taps()
        val versions = mapOf(
            "b2" to listOf(LibraryVersion(2, code("v2"), "2026-11-21T09:30:00Z"), LibraryVersion(1, code("v1"), "2026-11-12T20:05:00Z")),
        )
        val api = FakeLibraryApi(
            rows ?: listOf(
                entry("b1", "Harman target", 482, tags = listOf("neutral")),
                entry("b2", "Warm evening", 213, name = "Aroha", tags = listOf("warm", "vocals"), owner = tagA, version = 3, versions = 3),
                entry("b4", "Bass, but tidy", 58, name = "Sam", tags = listOf("bass"), owner = tagB),
                entry("b5", "Far too much bass", 4, name = "Sam", owner = tagB),
            ),
            weekFrom = "2026-11-26",
            versionsOf = versions,
        )
        val settings = MemorySettingsStore().also {
            it.putString(LibraryModel.VOTED_KEY, "b2")
            if (hide != null) it.putString(LibraryModel.HIDDEN_KEY, hide)
            if (saved != null) it.putString(LibraryModel.SAVED_KEY, saved)
        }
        val library = LibraryModel(api, settings, scope, searchPauseMs = 20)
        library.setHeadphones("Bose", "QuietComfort Ultra Headphones")
        model.start()
        try {
            runBlocking { withTimeout(20_000) { model.controller.value.state.first { it.phase == Phase.Connected } } }
            val controller = model.controller.value.also { taps.controller = it }
            val state = controller.state.value.let {
                when (noneCanPlay) {
                    null -> it
                    true -> it.copy(headset = it.headset.copy(eq = null))
                    false -> it.copy(phase = Phase.NoHeadset(null))
                }
            }
            val needed = EqBackendStatus.NeedsSetup(EqSetupAction(EqSetupKind.INSTALL, Words("eq_apo_not_installed"), Words("eq_apo_install")))
            val proEq = if (noneCanPlay == null) null else FakeEqBackend(initial = needed).let { b -> ProEqModel(MemorySettingsStore(), scope, real = b, demoBackend = { b }) }
            val scene = try {
                ImageComposeScene(width = width, height = height, density = Density(1f, fontScale)) {
                    RuruTheme(dark = dark) {
                        CompositionLocalProvider(LocalLibrary provides library, LocalProfilePrompter provides taps.prompter, LocalDesk provides desk, LocalProEq provides proEq,
                            LocalSystemKind provides SystemKind.Windows, LocalOpenEqualiser provides { taps.equaliser++ },
                        ) {
                            // Stands for the desktop's own handler, which goes back from the Library page on Escape: the test counts the Escapes that reach it.
                            val focus = remember { FocusRequester() }
                            LaunchedEffect(Unit) { focus.requestFocus() }
                            Box(
                                Modifier.background(Ruru.colors.bough).focusRequester(focus).focusable().onKeyEvent {
                                    if (it.key == Key.Escape && it.type == KeyEventType.KeyDown) { taps.escapes++; true } else false
                                },
                            ) {
                            LibraryPageHost(
                                state, controller, onBack = if (desk) null else ({ taps.backs++ }), ownerTag = ownerTag,
                                onManage = if (withHooks) ({ taps.managed += it.id }) else null,
                            )
}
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
                rig.until("the rows") { rig.has(waitFor) }
                rig.frames(20)
                block(rig, taps)
                if (shot != null) {
                    val dir = java.io.File(System.getProperty("ruru.shots") ?: "build/page-shots").also { it.mkdirs() }
                    java.io.File(dir, "$shot.png").writeBytes(scene.render(rig.t).encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)!!.bytes)
                }
            } finally {
                scene.close()
            }
        } finally {
            model.stop()
            scope.cancel()
        }
    }

    @Test
    fun `the tabs, the filters and a row show names, tags, versions and the vote in plain words`() = withPage { r, _ ->
        for (word in listOf("Top", "New", "Sound", "Saved")) assertTrue(r.has(word), "missing \"$word\"")
        for (word in listOf("Trending", "This week", "Music")) assertFalse(r.has(word), "\"$word\" has nothing to show here")
        assertFalse(r.has("All headphones. Remove filter"), "the list starts on the connected headphones")
        assertTrue(r.has("Shared by Aroha"))
        assertTrue(r.all().any { it == "Shared by Aroha. Show more from this person" }, "the name is a button")
        assertTrue(r.has("Version 3") && r.has("Earlier versions (2)"))
        assertFalse(r.has("Version 1"), "a profile with one version shows no version line")
        // Tags are quiet chips under the title; the filter's own tags are in its menu.
        assertEquals(1, r.all().count { it == "Warm" })
        r.click("Sound")
        r.until("the sound tags") { listOf("Any", "Bass", "Neutral", "Warm", "Vocals").all(r::has) }
        for (word in listOf("Bright", "Gaming", "Films", "Podcasts")) assertFalse(r.has(word), "nothing in the list is tagged $word")
        r.click("Any")
        r.until("closed") { !r.has("Any") }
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
    fun `a sort tab, a tag and an uploader each ask the library`() = withPage { r, _ ->
        r.click("New")
        r.until("newest asked") { r.api.asked.last().sort == LibrarySort.NEW && !r.library.ui.value.loading }
        r.click("Sound")
        r.until("the sound menu") { r.has("Vocals") }
        r.click("Bass")
        r.until("bass asked") { r.api.asked.last().tag == "bass" && !r.library.ui.value.loading }
        assertTrue(r.has("Bass, but tidy") && !r.has("Warm evening"))
        r.click("Sound: Bass")
        r.until("the sound menu again") { r.has("Any") && r.has("Vocals") }
        r.click("Any")
        r.until("tag lifted") { r.api.asked.last().tag == null && !r.library.ui.value.loading }
        r.click("Shared by Aroha. Show more from this person")
        r.until("one person asked") { r.api.asked.last().from == "b2" && !r.library.ui.value.loading }
        assertTrue(r.has("More from Aroha. Remove filter"))
        assertEquals(null, r.api.asked.last().maker, "an uploader's profiles are shown for every headphone")
        assertTrue(r.has("Warm evening") && !r.has("Harman target"))
        r.click("More from Aroha. Remove filter")
        r.until("lifted") { r.library.ui.value.from == null && r.has("Harman target") }
    }

    @Test
    fun `a tag only other headphones have keeps its menu, and one button looks there`() = withPage(
        rows = listOf(entry("b2", "Warm evening", 213, name = "Aroha", tags = listOf("warm")), entry("s1", "Loud and fast", 9, tags = listOf("metal")).copy(maker = "Sony", model = "WH-1000XM5")),
        hide = null,
    ) { r, _ ->
        assertFalse(r.has("Music"), "no kind of music here")
        r.library.setTag("metal")
        // Nothing for these headphones carries that tag: the one way on is every other headphone, with the tag still on.
        r.until("nothing here") { r.has("No sound settings here yet.") && r.has("Show all headphones") }
        r.click("Show all headphones")
        r.until("all asked, still metal") { r.library.ui.value.allHeadphones && r.api.asked.last().tag == "metal" && r.has("Loud and fast") }
        r.click("Music: Metal")
        r.until("the music menu") { r.has("Any") }
        r.click("Any")
        r.until("music lifted") { r.api.asked.last().tag == null && !r.library.ui.value.loading && r.has("Warm evening") }
        r.click("All headphones. Remove filter")
        r.until("narrowed again") { !r.library.ui.value.allHeadphones && !r.has("Loud and fast") && r.has("Warm evening") }
    }

    @Test
    fun `earlier versions open in place with their date and Try, and close again`() = withPage { r, _ ->
        r.click("Earlier versions (2)")
        r.until("versions") { r.has("Version 2") && r.has("2026-11-21") && r.has("2026-11-12") }
        assertTrue(r.has("Hide earlier versions"))
        assertTrue(r.has("Try"), "an earlier version can be heard too")
        assertFalse(r.has("Add"), "what can be heard is kept with Keep it")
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
        for (item in listOf("Add without playing it", "Share link", "Copy code", "Save", "Report", "Hide for me")) assertTrue(r.has(item), "the menu should offer $item")
        assertFalse(r.has("Manage"))
        r.click("Share link")
        r.until("copied") { r.has("Link copied") }
        r.click("More options", nth = 0)
        r.until("menu again") { r.has("Report") }
        r.click("Report")
        r.until("reasons") { r.has("Rude or offensive name") && r.has("Sounds wrong") && r.has("Spam") }
        r.click("Spam")
        r.until("reported") { r.api.reportsSent.size == 1 && r.has("Thanks. I'll take a look.") }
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
    fun `your own rows say Yours and offer Manage, and nothing to report or hide`() = withPage(ownerTag = tagA, withHooks = true) { r, taps ->
        assertTrue(r.has("Yours"))
        // Warm evening is the second row; its menu has no Report or Hide.
        r.click("More options", nth = 1)
        r.until("menu") { r.has("Manage") }
        for (item in listOf("Manage", "Share link", "Copy code", "Save")) assertTrue(r.has(item), "the menu should offer $item")
        assertFalse(r.has("Report") || r.has("Hide for me"), "you do not report or hide your own profile")
        r.click("Manage")
        assertEquals(listOf("b2"), taps.managed)
        // Someone else's row can be heard, but not managed.
        r.click("More options", nth = 0)
        r.until("menu 2") { r.has("Report") }
        assertFalse(r.has("Manage"))
        assertTrue(r.has("Hear Harman target"))
    }

    private fun general(id: String, title: String) = entry(id, title, 0).copy(maker = "Any", model = "All headphones")

    /** The wide page: the list on the left in its groups, the booth on the right. */
    private fun withBooth(block: (Rig, Taps) -> Unit) =
        withPage(rows = listOf(entry("b1", "Harman target", 482).copy(source = "autoeq", credit = "oratory1990"), general("ced05099598c", "Gentle bass boost"), general("g2", "Softer highs")), hide = null, width = 1280, waitFor = "Harman target", desk = true, block = block)

    @Test
    fun `on a wide window one press plays a profile, the booth says what is playing, and one press puts your sound back`() = withBooth { r, _ ->
        assertTrue(r.has("Press play to hear a setting"))
        assertTrue(r.has("You're hearing your own sound"), "said in a way that does not read as no music playing")
        r.click("Hear Gentle bass boost")
        r.until("playing") { r.has("Keep it") && r.has("Put mine back") && r.has("Stop Gentle bass boost and put my sound back") }
        assertTrue(r.has("Your own sound returns in 30 s") || r.has("Your own sound returns in 29 s"))
        assertTrue(r.has("What you hear") && r.has("The exact setting"), "with no full equaliser the plot says it is a close match")
        // Another row takes over in one press, and only that row is marked.
        r.click("Hear Harman target")
        r.until("switched") { r.has("Stop Harman target and put my sound back") && r.has("Hear Gentle bass boost") }
        r.click("Stop Harman target and put my sound back")
        r.until("put back") { r.has("Press play to hear a setting") && !r.has("Keep it") }
    }

    @Test
    fun `Keep it is one press and says where the sound went`() = withBooth { r, _ ->
        r.click("Hear Gentle bass boost")
        r.until("playing") { r.has("Keep it") }
        r.click("Keep it")
        r.until("kept") { !r.has("Keep it") && r.has("Kept. Your headphones now use this bass, mid and treble.") }
    }

    @Test
    fun `the list is grouped by headphones, credits the starters, and offers the empty place to the owner`() = withBooth { r, _ ->
        assertTrue(r.has("Made for your Bose QuietComfort Ultra Headphones") && r.has("For any headphones") && r.has("For other headphones"))
        assertTrue(r.top("Made for your Bose QuietComfort Ultra Headphones") < r.top("Harman target") && r.top("Harman target") < r.top("For any headphones") && r.top("For any headphones") < r.top("Gentle bass boost"))
        assertTrue(r.has("No owner has shared a sound setting made on Bose QuietComfort Ultra Headphones.") && r.has("Share mine"), "an AutoEq row is not an owner's")
        assertTrue(r.has("Starter from the app's maker"))
        assertFalse(r.has("Test my headphones"), "only where a test is offered")
        r.click("For other headphones")
        r.until("all") { r.library.ui.value.allHeadphones && r.has("All headphones. Remove filter") && !r.has("For any headphones") }
        r.click("All headphones. Remove filter")
        r.until("narrowed again") { r.has("For any headphones") }
    }

    @Test
    fun `where nothing can play, the page says what free program makes any headphones play, with one button to it`() {
        for ((width, connected) in listOf(1280 to true, 1280 to false, 900 to true)) {
            withPage(hide = null, width = width, height = 900, desk = true, noneCanPlay = connected) { r, taps ->
                assertTrue(r.has("Any headphones can play these"), "$width wide")
                val words = r.all().single { it.startsWith("You need Equalizer APO, a free program for Windows.") }
                assertEquals(!connected, "once they are connected" in words, "only with none connected is there anything to connect")
                assertFalse(r.has("Hear Harman target"))
                assertTrue(r.has("Add"), "with no play button, Add is the row's own button")
                assertTrue(r.ellipsized().none { it.startsWith("You need") || it.startsWith("Any headphones") }, "cut short at $width: ${r.ellipsized()}")
                r.click("Open the equaliser")
                assertEquals(1, taps.equaliser)
            }
        }
    }

    @Test
    fun `the empty place goes once an owner has shared for these headphones`() = withPage { r, _ ->
        assertTrue(r.has("Made for your Bose QuietComfort Ultra Headphones"))
        assertFalse(r.has("Share mine"))
    }

    // ---- First review round ----

    private fun manyRows() = (1..25).map { i -> entry("r%02d".format(i), "Row %02d".format(i), 100 - i) }

    @Test
    fun `when every row loaded is hidden but there is more, the next page is asked for instead of saying nothing is there`() =
        withPage(rows = manyRows(), hide = (1..20).joinToString(",") { "r%02d".format(it) }, waitFor = "Row 21") { r, _ ->
            assertTrue(r.has("Row 25"))
            assertFalse(r.has("No sound settings here yet."), "there are rows, so nothing is said to be missing")
            assertTrue(r.has("Show hidden (20)"))
        }

    @Test
    fun `Escape with the row menu open closes the menu only, and with it closed the Escape goes on`() = withPage { r, taps ->
        r.scene.sendKeyEvent(KeyEvent(Key.Escape, KeyEventType.KeyDown))
        r.scene.sendKeyEvent(KeyEvent(Key.Escape, KeyEventType.KeyUp))
        r.frames(3)
        assertEquals(1, taps.escapes, "the test's own handler does get an Escape when no menu is open")
        r.click("More options", nth = 0)
        r.until("menu") { r.has("Share link") }
        r.frames(5)
        r.scene.sendKeyEvent(KeyEvent(Key.Escape, KeyEventType.KeyDown))
        r.scene.sendKeyEvent(KeyEvent(Key.Escape, KeyEventType.KeyUp))
        r.until("menu closed") { !r.has("Share link") }
        assertEquals(1, taps.escapes, "the Escape that closed the menu did not also leave the page")
    }

    @Test
    fun `the report reasons have a Back, and an AutoEq row has no Report at all`() {
        val rows = listOf(entry("b1", "Harman target", 482).copy(source = "autoeq"), entry("b2", "Warm evening", 213, name = "Aroha", owner = tagA))
        withPage(rows = rows, hide = null) { r, _ ->
            r.click("More options", nth = 0)
            r.until("menu") { r.has("Share link") }
            assertFalse(r.has("Report"), "AutoEq profiles have no uploader to report")
            assertTrue(r.has("Hide for me"))
            r.click("Hide for me")
            r.until("hidden") { r.has("Hidden for you") }
            r.click("More options", nth = 0)
            r.until("menu 2") { r.has("Report") }
            r.click("Report")
            r.until("reasons") { r.has("Spam") && r.find("Back").size == 2 }
            // The page's own Back is in the header; the menu's is the second one.
            r.click("Back", nth = 1)
            r.until("menu again") { r.has("Share link") && r.has("Report") }
            assertFalse(r.has("Spam"))
        }
    }

    @Test
    fun `a notice never moves the list`() = withPage { r, _ ->
        val before = r.top("Warm evening")
        r.click("More options", nth = 0)
        r.until("menu") { r.has("Share link") }
        r.click("Share link")
        r.until("copied") { r.has("Link copied") }
        r.frames(10)
        assertEquals(before, r.top("Warm evening"), "the notice has its own place under the list")
    }

    @Test
    fun `an uploader with no nickname is Shared by someone, and not a button`() {
        val rows = listOf(entry("b1", "Harman target", 482, owner = tagA), entry("b2", "Warm evening", 213, name = "Aroha", owner = tagB))
        withPage(rows = rows, hide = null) { r, _ ->
            assertTrue(r.has("Shared by someone"))
            assertFalse(r.all().any { it.startsWith("Shared by someone.") }, "no nickname, nothing to filter by")
            assertTrue(r.all().any { it == "Shared by Aroha. Show more from this person" })
        }
    }

    private fun phoneRows() = listOf(
        entry("b1", "Harman target with a rather long title for checking wrapping", 482, tags = listOf("neutral")),
        entry("b2", "Warm evening", 213, name = "Aroha Whakamoemiti-Williams", tags = listOf("warm", "vocals", "podcasts"), owner = tagA, version = 3, versions = 3),
        entry("b4", "Bass, but tidy", 12345, name = "Sam", tags = listOf("bass"), owner = tagB),
    )

    @Test
    fun `on a 360 dp phone the sort tabs, the byline and Earlier versions are never cut short, in English and German at normal and double text`() {
        for ((locale, tabs) in listOf(Locale.ENGLISH to listOf("Top", "New"), Locale.GERMAN to listOf("Top", "Neu"))) {
            for (fs in listOf(1f, 2f)) {
                withPage(rows = phoneRows(), hide = null, width = 360, height = 1700, fontScale = fs, locale = locale) { r, _ ->
                    val cut = r.ellipsized()
                    if (fs == 2f) assertTrue(cut.any { it.startsWith("Harman target") }, "the check itself must see a title that is cut at two lines: $cut")
                    for (t in tabs) assertFalse(t in cut, "$t is cut short ($locale, text x$fs)")
                    assertTrue(cut.none { it.startsWith("Shared by") || it.startsWith("Geteilt von") }, "a byline is cut short ($locale, text x$fs): $cut")
                    assertTrue(cut.none { it.startsWith("Earlier versions") || it.startsWith("Frühere Versionen") }, "Earlier versions is cut short ($locale, text x$fs): $cut")
                }
            }
        }
    }

    @Test
    fun `the vote pill grows with the text size, so the count is never clipped`() {
        var normal = 0f
        var big = 0f
        // The desktop layout (the phone one is never smaller than 48 dp, see the tap-target test).
        withPage(rows = phoneRows(), hide = null, width = 360, height = 1700, fontScale = 1f, desk = true, waitFor = "Bass, but tidy") { r, _ -> normal = r.height("Upvote, 482 people") }
        withPage(rows = phoneRows(), hide = null, width = 360, height = 1700, fontScale = 2f, desk = true, waitFor = "Bass, but tidy") { r, _ -> big = r.height("Upvote, 482 people") }
        assertTrue(normal >= 32f, "at least 32 dp tall at normal text: $normal")
        assertTrue(big > normal + 8f, "taller with double text: $normal -> $big")
    }

    @Test
    fun `phone screenshots at 320 and 360 dp, English and German, normal and double text, light and dark`() {
        for (width in listOf(320, 360)) {
            for ((locale, code) in listOf(Locale.ENGLISH to "en", Locale.GERMAN to "de")) {
                for (fs in listOf(1f, 2f)) {
                    for (dark in listOf(true, false)) {
                        withPage(rows = phoneRows(), hide = null, width = width, height = 2800, fontScale = fs, dark = dark, locale = locale, shot = "phone$width-$code-x${fs.toInt()}-${if (dark) "dark" else "light"}") { _, _ -> }
                    }
                }
            }
        }
    }

    // ---- Fix round 2 ----

    private fun SemanticsNode.size() = boundsInRoot.width to boundsInRoot.height

    @Test
    fun `on a phone Back, the sort tabs, the play button, the vote pill, the row menu and the filters are tappable at 48 dp each way`() {
        for (fs in listOf(1f, 2f)) {
            withPage(rows = phoneRows(), hide = null, width = 360, height = 1700, fontScale = fs) { r, _ ->
                val wanted = listOf("Back", "Top", "New", "Sound", "Saved", "Hear Bass, but tidy", "Upvote, 482 people", "More options")
                for (name in wanted) {
                    val node = r.find(name).firstOrNull() ?: error("nothing to press says \"$name\"; there is: ${r.all().filter { it.isNotBlank() }.distinct()}")
                    val (w, h) = node.size()
                    assertTrue(w >= 47.9f && h >= 47.9f, "\"$name\" is $w x $h dp at text x$fs: a thumb needs 48")
                }
            }
        }
    }

    @Test
    fun `a phone's list starts in the top half of the screen, and Back is in the header`() = withPage(rows = phoneRows(), hide = null, width = 360, height = 780, waitFor = "Bass, but tidy") { r, taps ->
        val first = r.top("Made for your Bose QuietComfort Ultra Headphones")
        assertTrue(first < 300f, "the first group starts at $first dp of 780")
        assertTrue(r.top("Back") < 48f)
        r.click("Back")
        r.until("back") { taps.backs == 1 }
    }

    @Test
    fun `Add while a setting is playing keeps what was added, and says so`() = withPage(rows = phoneRows(), hide = null, width = 360, height = 1700, waitFor = "Bass, but tidy") { r, taps ->
        val before = r.top("Warm evening")
        r.click("Hear Bass, but tidy")
        r.until("playing") { r.has("Keep it") }
        assertEquals(before, r.top("Warm evening"), "what is playing is said under the list, so no row moves")
        // What the app does when Add is pressed on the card of another row: the headphones get its values, then the page is told.
        val added = HeadphoneEq(-3, 1, 4)
        taps.prompter.proposeText(code("other"), source = "Shared by Sam")
        taps.controller.setEq(added)
        taps.prompter.confirmed(taps.prompter.state.value as ProfilePrompt.Ready)
        r.until("said") { !r.has("Keep it") && r.has("Kept. Your headphones now use this bass, mid and treble.") }
        r.until("in the headphones") { taps.controller.state.value.headset.eq == added }
    }

    @Test
    fun `on the desktop layout the same controls keep their small size`() = withPage(rows = phoneRows(), hide = null, width = 700, height = 1700, desk = true) { r, _ ->
        for (name in listOf("Saved", "Sound", "More options")) {
            val h = r.find(name).first().size().second
            assertTrue(h < 40f, "\"$name\" is $h dp tall on the desktop; it keeps its look there")
        }
    }

    @Test
    fun `the Add button is never cut short at 320 dp, in English and German at normal and double text, and stays on the screen`() {
        for ((locale, add) in listOf(Locale.ENGLISH to "Add", Locale.GERMAN to "Hinzufügen")) {
            for (fs in listOf(1f, 2f)) {
                withPage(rows = phoneRows(), hide = null, width = 320, height = 2000, fontScale = fs, locale = locale) { r, _ ->
                    val cut = r.ellipsized()
                    if (fs == 2f) assertTrue(cut.any { it.startsWith("Harman target") }, "the check itself must see a title that is cut at two lines: $cut")
                    assertFalse(add in cut, "$add is cut short ($locale, text x$fs): $cut")
                    for (node in r.find(add)) assertTrue(node.boundsInRoot.right <= 320.5f && node.boundsInRoot.left >= 0f, "$add is off the screen ($locale, text x$fs): ${node.boundsInRoot}")
                }
            }
        }
    }

    @Test
    fun `Saved shows what is left when the first chunks of a long Saved list are all gone, with no Show more to press`() {
        val ids = (1..120).map { "r%03d".format(it) }
        val rows = ids.drop(100).map { entry(it, "Kept %s".format(it.drop(1)), 5) }
        withPage(rows = rows, hide = null, saved = ids.joinToString(","), waitFor = "Kept 101") { r, _ ->
            r.click("Saved")
            r.until("the twenty that are left, without pressing anything") {
                r.library.ui.value.let { it.showSaved && !it.loading && !it.loadingMore && it.next == null && it.profiles.size == 20 }
            }
            r.frames(10)
            assertTrue(r.has("Kept 101"))
            assertFalse(r.has("Show more"), "nothing more to ask for")
        }
    }
}
