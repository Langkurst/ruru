@file:OptIn(androidx.compose.ui.InternalComposeUiApi::class)

package io.github.langkurst.ruru.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import io.github.langkurst.ruru.app.AppModel
import io.github.langkurst.ruru.app.DemoPlatform
import io.github.langkurst.ruru.app.DeskPage
import io.github.langkurst.ruru.app.Phase
import io.github.langkurst.ruru.app.PhoneTab
import io.github.langkurst.ruru.core.PlaybackState
import io.github.langkurst.ruru.media.FakeNowPlaying
import io.github.langkurst.ruru.media.MediaAction
import io.github.langkurst.ruru.media.NowPlayingAvailability
import io.github.langkurst.ruru.media.NowPlayingHub
import io.github.langkurst.ruru.media.NowPlayingInfo
import io.github.langkurst.ruru.media.PlayStatus
import io.github.langkurst.ruru.ui.pages.PageAvailability
import io.github.langkurst.ruru.ui.pages.SystemKind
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
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The Now Playing card, drawn off screen: what it shows from a fake source, what its buttons send (the playing app
 * first, the headphones when the app refuses), the access and note lines, and a title that scrolls only when it is
 * too long for its space. (The drawing needs the native Skia library; without it these checks are skipped.)
 */
class NowPlayingCardTest {
    private class Shown(val texts: List<String>, val byLabel: Map<String, SemanticsNode>)

    private fun read(scene: ImageComposeScene): Shown {
        val texts = ArrayList<String>()
        val byLabel = LinkedHashMap<String, SemanticsNode>()
        fun walk(n: SemanticsNode) {
            n.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }?.let { texts += it }
            n.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull()?.let { byLabel.putIfAbsent(it, n) }
            n.children.forEach(::walk)
        }
        scene.semanticsOwners.forEach { walk(it.rootSemanticsNode) }
        return Shown(texts, byLabel)
    }

    private fun click(node: SemanticsNode) {
        node.config.getOrNull(SemanticsActions.OnClick)?.action?.invoke() ?: error("not clickable")
    }

    private var clock = 600_000_000L
    private fun ImageComposeScene.frames(n: Int = 24) = repeat(n) { render(clock); clock += 50_000_000L }

    private fun song(status: PlayStatus, title: String = "Test Song") = NowPlayingInfo(
        title = title, artist = "Test Artist", album = "Test Album", status = status, positionMs = 74_000, durationMs = 213_000, app = "test",
    )

    /** A demo-mode app on the wide layout (or a phone's width) with [fake] as what demo mode shows. */
    private fun <T> withScreen(widthDp: Int, fake: FakeNowPlaying, pages: PageAvailability? = null, block: (AppModel, ImageComposeScene?) -> T): T {
        Locale.setDefault(Locale.ENGLISH)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val model = AppModel(DemoPlatform(), scope, startInDemo = true)
        model.start()
        val ui = Executors.newSingleThreadExecutor { Thread(it, "now-playing-test-ui").apply { isDaemon = true } }
        val before = NowPlayingHub.demoSource
        NowPlayingHub.demoSource = fake
        try {
            runBlocking { withTimeout(20_000) { model.controller.value.state.first { it.phase == Phase.Connected } } }
            return ui.submit<T> {
                val scene = try {
                    ImageComposeScene(width = widthDp, height = 2400, density = Density(1f), coroutineContext = ui.asCoroutineDispatcher()) {
                        RuruTheme(dark = true) { RuruScreen(model, "0.0.0", pages = pages) }
                    }
                } catch (e: UnsatisfiedLinkError) {
                    println("skipped: no native Skia here (${e.message})")
                    null
                }
                try {
                    scene?.frames()
                    block(model, scene)
                } finally {
                    scene?.close()
                }
            }.get()
        } catch (e: ExecutionException) {
            throw e.cause ?: e
        } finally {
            NowPlayingHub.demoSource = before
            ui.shutdown()
            model.stop()
            scope.cancel()
        }
    }

    @Test
    fun `the Sound page shows the song, its times, and starts the source`() {
        val fake = FakeNowPlaying(song(PlayStatus.PAUSED))
        withScreen(1100, fake) { model, scene ->
            scene ?: return@withScreen
            model.page.value = DeskPage.Sound
            scene.frames()
            val shown = read(scene)
            assertTrue("Test Song" in shown.texts, "the title: ${shown.texts}")
            assertTrue(shown.texts.any { it.startsWith("Test Artist") && "Test Album" in it }, "artist and album: ${shown.texts}")
            assertTrue("1:14" in shown.texts, "time so far: ${shown.texts}")
            assertTrue("2 min left" in shown.texts, "time left, in words because the pane has the room: ${shown.texts}")
            assertTrue("Play" in shown.byLabel && "Next track" in shown.byLabel && "Previous track" in shown.byLabel, "buttons: ${shown.byLabel.keys}")
            assertTrue(fake.started >= 1, "the card asks its source to start")
        }
    }

    @Test
    fun `the card's pause goes to the playing app, not the headphones`() {
        val fake = FakeNowPlaying(song(PlayStatus.PLAYING))
        withScreen(1100, fake) { model, scene ->
            scene ?: return@withScreen
            model.page.value = DeskPage.Sound
            scene.frames()
            val before = model.controller.value.state.value.headset.playback?.state
            click(assertNotNull(read(scene).byLabel["Pause"]))
            scene.frames()
            assertEquals(listOf(MediaAction.PAUSE), fake.actions)
            assertTrue("Play" in read(scene).byLabel, "the card shows paused straight away")
            assertEquals(before, model.controller.value.state.value.headset.playback?.state, "the headphones were not asked")
            click(assertNotNull(read(scene).byLabel["Next track"]))
            assertEquals(listOf(MediaAction.PAUSE, MediaAction.NEXT), fake.actions)
        }
    }

    @Test
    fun `when the playing app refuses a button the headphones' own transport is used`() {
        val fake = FakeNowPlaying(song(PlayStatus.PLAYING)).also { it.accepts = false }
        withScreen(1100, fake) { model, scene ->
            scene ?: return@withScreen
            model.page.value = DeskPage.Sound
            scene.frames()
            click(assertNotNull(read(scene).byLabel["Pause"]))
            assertTrue(fake.actions.isEmpty())
            val paused = runBlocking {
                withTimeout(10_000) { model.controller.value.state.first { it.headset.playback?.state == PlaybackState.PAUSED } }
            }
            assertEquals(PlaybackState.PAUSED, paused.headset.playback?.state)
        }
    }

    @Test
    fun `a phone shows the same card, with its buttons under the bar`() {
        val fake = FakeNowPlaying(song(PlayStatus.PAUSED))
        withScreen(400, fake) { model, scene ->
            scene ?: return@withScreen
            model.tab.value = PhoneTab.Headphones
            scene.frames()
            val shown = read(scene)
            assertTrue("Test Song" in shown.texts, "the title: ${shown.texts}")
            assertTrue("Play" in shown.byLabel, "the buttons: ${shown.byLabel.keys}")
        }
    }

    @Test
    fun `with nothing playing the card is not drawn and the headphones' own buttons stay`() {
        val fake = FakeNowPlaying(null)
        withScreen(1100, fake) { model, scene ->
            scene ?: return@withScreen
            model.page.value = DeskPage.Sound
            scene.frames()
            val shown = read(scene)
            assertFalse(shown.texts.any { it.startsWith("Test") })
            assertTrue("Next track" in shown.byLabel || "Play" in shown.byLabel || "Pause" in shown.byLabel, "the old transport row: ${shown.byLabel.keys}")
        }
    }

    @Test
    fun `when the system wants access the card asks plainly, and the button opens the system's page`() {
        val fake = FakeNowPlaying(null, NowPlayingAvailability.NeedsAccess)
        withScreen(1100, fake) { model, scene ->
            scene ?: return@withScreen
            model.page.value = DeskPage.Sound
            scene.frames()
            val shown = read(scene)
            assertTrue(shown.texts.any { it.startsWith("Allow Wubwob to see which app is playing") }, "the explanation: ${shown.texts}")
            assertTrue(shown.texts.any { it.contains("does not read your notifications") })
            click(assertNotNull(shown.byLabel["Allow access"] ?: findByText(scene, "Allow access")))
            assertEquals(1, fake.accessRequests)
        }
    }

    private fun findByText(scene: ImageComposeScene, text: String): SemanticsNode? {
        var found: SemanticsNode? = null
        fun walk(n: SemanticsNode) {
            if (found == null && n.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text } == text && n.config.getOrNull(SemanticsActions.OnClick) != null) found = n
            n.children.forEach(::walk)
        }
        scene.semanticsOwners.forEach { walk(it.rootSemanticsNode) }
        return found
    }

    @Test
    fun `an iPhone says plainly that other apps cannot be seen`() {
        val fake = FakeNowPlaying(null, NowPlayingAvailability.NotPossible)
        withScreen(400, fake, pages = PageAvailability(system = SystemKind.IPhone, hasSleep = false)) { model, scene ->
            scene ?: return@withScreen
            model.tab.value = PhoneTab.Headphones
            scene.frames()
            assertTrue(read(scene).texts.any { it.startsWith("iPhone does not let apps see what other apps are playing") })
        }
    }

    @Test
    fun `a Mac says so too, and a Windows PC with no helper says nothing`() {
        val fake = FakeNowPlaying(null, NowPlayingAvailability.NotPossible)
        withScreen(1100, fake, pages = PageAvailability(system = SystemKind.Mac)) { model, scene ->
            scene ?: return@withScreen
            model.page.value = DeskPage.Sound
            scene.frames()
            assertTrue(read(scene).texts.any { it.startsWith("macOS does not let apps see") })
        }
        withScreen(1100, fake, pages = PageAvailability(system = SystemKind.Windows)) { model, scene ->
            scene ?: return@withScreen
            model.page.value = DeskPage.Sound
            scene.frames()
            assertFalse(read(scene).texts.any { it.contains("does not let apps see") })
        }
    }

    // ---- the title scrolls only when it is too long ----

    /** Draws the card alone in [widthDp] and returns its picture after about [seconds] of real time (the scroll waits and moves in real time). */
    private fun pictureAfter(title: String, seconds: Double, widthDp: Int = 360): List<ByteArray>? {
        val scene = try {
            ImageComposeScene(width = widthDp, height = 260, density = Density(1f)) {
                RuruTheme(dark = true) {
                    Box(Modifier.width(widthDp.dp)) {
                        NowPlayingCard(song(PlayStatus.PAUSED, title), CardButtons(true, true, true), {})
                    }
                }
            }
        } catch (e: UnsatisfiedLinkError) {
            println("skipped: no native Skia here (${e.message})")
            return null
        }
        try {
            var t = 0L
            fun shot(): ByteArray {
                val image = scene.render(t)
                return image.encodeToData()!!.bytes
            }
            repeat(4) { shot(); t += 16_000_000L }
            val first = shot()
            val started = System.nanoTime()
            while ((System.nanoTime() - started) / 1e9 < seconds) {
                Thread.sleep(40)
                t += 40_000_000L
                scene.render(t)
            }
            t += 16_000_000L
            return listOf(first, shot())
        } finally {
            scene.close()
        }
    }

    @Test
    fun `a long title scrolls`() {
        val (early, late) = pictureAfter("A very long title that cannot possibly fit in the width of this card however hard it tries", seconds = 3.5) ?: return
        assertFalse(early.contentEquals(late), "the title moved")
    }

    @Test
    fun `a short title stays still`() {
        val (early, late) = pictureAfter("Short", seconds = 3.5) ?: return
        assertContentEquals(early, late)
    }
}
