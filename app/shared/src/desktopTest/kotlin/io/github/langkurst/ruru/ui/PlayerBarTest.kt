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
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The player bar along the bottom of every page, drawn off screen: it is there on every computer page (not only Sound), it has the song and
 * the three buttons, its buttons go the same way as the card's (the playing app first), a phone shows the slim one on the tabs that have no card,
 * and with nothing playing it says so and keeps the headphones' own buttons. (Needs the native Skia library; without it these checks are skipped.)
 */
class PlayerBarTest {
    private class Shown(val texts: List<String>, val byLabel: Map<String, SemanticsNode>, val tags: List<String>)

    private fun read(scene: ImageComposeScene): Shown {
        val texts = ArrayList<String>()
        val byLabel = LinkedHashMap<String, SemanticsNode>()
        val tags = ArrayList<String>()
        fun walk(n: SemanticsNode) {
            n.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }?.let { texts += it }
            n.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull()?.let { byLabel.putIfAbsent(it, n) }
            n.config.getOrNull(SemanticsProperties.TestTag)?.let { tags += it }
            n.children.forEach(::walk)
        }
        scene.semanticsOwners.forEach { walk(it.rootSemanticsNode) }
        return Shown(texts, byLabel, tags)
    }

    private fun click(node: SemanticsNode) {
        node.config.getOrNull(SemanticsActions.OnClick)?.action?.invoke() ?: error("not clickable")
    }

    private var clock = 600_000_000L
    private fun ImageComposeScene.frames(n: Int = 24) = repeat(n) { render(clock); clock += 50_000_000L }

    private fun song(status: PlayStatus) = NowPlayingInfo(
        title = "Test Song", artist = "Test Artist", album = "Test Album", status = status, positionMs = 74_000, durationMs = 213_000, app = "test",
    )

    private fun <T> withScreen(widthDp: Int, fake: FakeNowPlaying, block: (AppModel, ImageComposeScene?) -> T): T {
        Locale.setDefault(Locale.ENGLISH)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val model = AppModel(DemoPlatform(), scope, startInDemo = true)
        model.start()
        val ui = Executors.newSingleThreadExecutor { Thread(it, "player-bar-test-ui").apply { isDaemon = true } }
        val before = NowPlayingHub.demoSource
        NowPlayingHub.demoSource = fake
        try {
            runBlocking { withTimeout(20_000) { model.controller.value.state.first { it.phase == Phase.Connected } } }
            return ui.submit<T> {
                val scene = try {
                    ImageComposeScene(width = widthDp, height = 1400, density = Density(1f), coroutineContext = ui.asCoroutineDispatcher()) {
                        RuruTheme(dark = true) { RuruScreen(model, "0.0.0") }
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
    fun `the bar is on every computer page with the song and the three buttons`() {
        val fake = FakeNowPlaying(song(PlayStatus.PLAYING))
        withScreen(1100, fake) { model, scene ->
            scene ?: return@withScreen
            for (page in listOf(DeskPage.Sound, DeskPage.Equaliser, DeskPage.Devices, DeskPage.Settings)) {
                model.page.value = page
                scene.frames()
                val shown = read(scene)
                assertTrue("player-bar" in shown.tags, "$page: the bar")
                assertTrue("Test Song" in shown.texts, "$page: the title: ${shown.texts}")
                assertTrue("Pause" in shown.byLabel && "Next track" in shown.byLabel && "Previous track" in shown.byLabel, "$page: buttons ${shown.byLabel.keys}")
            }
        }
    }

    @Test
    fun `the Sound page no longer repeats the song in a card`() {
        val fake = FakeNowPlaying(song(PlayStatus.PLAYING))
        withScreen(1100, fake) { model, scene ->
            scene ?: return@withScreen
            model.page.value = DeskPage.Sound
            scene.frames()
            val shown = read(scene)
            assertTrue("now-playing-card" !in shown.tags, "no card: ${shown.tags}")
            assertEquals(1, shown.texts.count { it == "Test Song" }, "the title once")
        }
    }

    @Test
    fun `the bar's buttons go to the playing app first`() {
        val fake = FakeNowPlaying(song(PlayStatus.PLAYING))
        withScreen(1100, fake) { model, scene ->
            scene ?: return@withScreen
            model.page.value = DeskPage.Equaliser
            scene.frames()
            click(assertNotNull(read(scene).byLabel["Pause"]))
            scene.frames()
            assertEquals(listOf(MediaAction.PAUSE), fake.actions)
            assertTrue("Play" in read(scene).byLabel, "shows paused straight away")
            click(assertNotNull(read(scene).byLabel["Next track"]))
            click(assertNotNull(read(scene).byLabel["Previous track"]))
            assertEquals(listOf(MediaAction.PAUSE, MediaAction.NEXT, MediaAction.PREVIOUS), fake.actions)
        }
    }

    @Test
    fun `a refused button falls back to the headphones' own transport`() {
        val fake = FakeNowPlaying(song(PlayStatus.PLAYING)).also { it.accepts = false }
        withScreen(1100, fake) { model, scene ->
            scene ?: return@withScreen
            model.page.value = DeskPage.Equaliser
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
    fun `with nothing playing the bar says so and keeps the headphones' buttons`() {
        val fake = FakeNowPlaying(null)
        withScreen(1100, fake) { model, scene ->
            scene ?: return@withScreen
            model.page.value = DeskPage.Equaliser
            scene.frames()
            val shown = read(scene)
            assertTrue("player-bar" in shown.tags)
            assertTrue("Nothing playing" in shown.texts, "the words: ${shown.texts}")
            assertTrue("Next track" in shown.byLabel || "Play" in shown.byLabel || "Pause" in shown.byLabel, "buttons: ${shown.byLabel.keys}")
        }
    }

    @Test
    fun `a phone has the slim bar on the other tabs and the full card on Headphones`() {
        val fake = FakeNowPlaying(song(PlayStatus.PAUSED))
        withScreen(400, fake) { model, scene ->
            scene ?: return@withScreen
            model.tab.value = PhoneTab.Headphones
            scene.frames()
            assertTrue("player-bar" !in read(scene).tags, "the Headphones tab has the card, not the bar")
            model.tab.value = PhoneTab.More
            scene.frames()
            val more = read(scene)
            assertTrue("player-bar" in more.tags, "the More tab has the bar")
            assertTrue("Play" in more.byLabel, "its play button: ${more.byLabel.keys}")
        }
    }
}
