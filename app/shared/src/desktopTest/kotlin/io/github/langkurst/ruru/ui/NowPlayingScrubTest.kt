@file:OptIn(androidx.compose.ui.InternalComposeUiApi::class)

package io.github.langkurst.ruru.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import io.github.langkurst.ruru.media.FakeNowPlaying
import io.github.langkurst.ruru.media.NowPlayingInfo
import io.github.langkurst.ruru.media.PlayStatus
import kotlinx.coroutines.Dispatchers
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Scrubbing the Now Playing bar: a press grabs it, the playhead follows the pointer and the times show where it points, letting go
 * seeks the source, a tap seeks, and a source that cannot seek leaves the bar alone. (Needs the native Skia library; skipped without it.)
 */
class NowPlayingScrubTest {
    private var clock = 2_000_000_000L

    private fun song(canSeek: Boolean) = NowPlayingInfo(
        title = "Test Song", artist = "Test Artist", status = PlayStatus.PAUSED, positionMs = 60_000, durationMs = 200_000, app = "test", canSeek = canSeek,
    )

    private class Shown(val texts: List<String>, val bar: SemanticsNode?)

    private fun read(scene: ImageComposeScene): Shown {
        val texts = ArrayList<String>()
        var bar: SemanticsNode? = null
        fun walk(n: SemanticsNode) {
            n.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }?.let { texts += it }
            if (n.config.getOrNull(SemanticsProperties.ProgressBarRangeInfo) != null && n.config.getOrNull(SemanticsProperties.ContentDescription) != null) bar = n
            n.children.forEach(::walk)
        }
        scene.semanticsOwners.forEach { walk(it.rootSemanticsNode) }
        return Shown(texts, bar)
    }

    private fun <T> withCard(fake: FakeNowPlaying, block: (ImageComposeScene) -> T): T? {
        val scene = try {
            ImageComposeScene(width = 360, height = 220, density = Density(1f), coroutineContext = Dispatchers.Unconfined) {
                RuruTheme(dark = true) {
                    Box(Modifier.width(360.dp)) {
                        val info = fake.info.collectAsState().value ?: return@Box
                        NowPlayingCard(info, CardButtons(false, false, false), {}, onSeek = { ms -> fake.seek(ms) })
                    }
                }
            }
        } catch (e: UnsatisfiedLinkError) {
            println("skipped: no native Skia here (${e.message})")
            return null
        }
        try {
            repeat(4) { scene.render(clock).close(); clock += 4_166_667L }
            return block(scene)
        } finally {
            scene.close()
        }
    }

    private fun ImageComposeScene.frames(n: Int = 6) = repeat(n) { render(clock); clock += 4_166_667L }

    /** The time a pointer at [x] points at on a bar spanning [left]..[right] with the 6 px thumb inset at each end, of a 200 s song. */
    private fun msAt(x: Float, left: Float, right: Float): Long {
        val f = ((x - left - 6f) / (right - left - 12f)).coerceIn(0f, 1f)
        return (f * 200_000).toLong()
    }

    @Test
    fun `dragging the bar shows the time it points at and letting go seeks there`() {
        val fake = FakeNowPlaying(song(canSeek = true))
        withCard(fake) { scene ->
            val bar = assertNotNull(read(scene).bar, "the bar")
            assertNotNull(bar.config.getOrNull(SemanticsActions.SetProgress), "a seekable bar can be set from the keyboard and by assistive tools")
            val b = bar.boundsInRoot
            val y = (b.top + b.bottom) / 2f
            val x0 = b.left + b.width * 0.25f
            scene.sendPointerEvent(PointerEventType.Press, Offset(x0, y))
            scene.frames(2)
            assertTrue(read(scene).texts.contains(io.github.langkurst.ruru.media.NowPlayingMath.format(msAt(x0, b.left, b.right))), "the press shows the time under it: ${read(scene).texts}")
            assertTrue(fake.seeks.isEmpty(), "nothing is sent while the pointer is down")
            var x = x0
            while (x < b.left + b.width * 0.75f) {
                x += 3f
                scene.sendPointerEvent(PointerEventType.Move, Offset(x, y))
                scene.frames(1)
            }
            val shown = read(scene).texts
            assertTrue(shown.contains(io.github.langkurst.ruru.media.NowPlayingMath.format(msAt(x, b.left, b.right))), "the time follows the pointer: $shown")
            assertTrue(fake.seeks.isEmpty(), "still nothing sent")
            scene.sendPointerEvent(PointerEventType.Release, Offset(x, y))
            scene.frames(4)
            assertEquals(1, fake.seeks.size, "one seek, on release: ${fake.seeks}")
            assertTrue(abs(fake.seeks.single() - msAt(x, b.left, b.right)) <= 1_500, "to where it was dropped: ${fake.seeks} vs ${msAt(x, b.left, b.right)}")
            assertEquals(fake.seeks.single(), fake.info.value?.positionMs, "the source shows it at once")
        }
    }

    @Test
    fun `a tap on the bar seeks too`() {
        val fake = FakeNowPlaying(song(canSeek = true))
        withCard(fake) { scene ->
            val b = assertNotNull(read(scene).bar).boundsInRoot
            val y = (b.top + b.bottom) / 2f
            val x = b.left + b.width * 0.9f
            scene.sendPointerEvent(PointerEventType.Press, Offset(x, y))
            scene.sendPointerEvent(PointerEventType.Release, Offset(x, y))
            scene.frames(3)
            assertEquals(1, fake.seeks.size)
            assertTrue(abs(fake.seeks.single() - msAt(x, b.left, b.right)) <= 1_500, "${fake.seeks}")
        }
    }

    @Test
    fun `the bar can be set by assistive tools`() {
        val fake = FakeNowPlaying(song(canSeek = true))
        withCard(fake) { scene ->
            val set = assertNotNull(read(scene).bar?.config?.getOrNull(SemanticsActions.SetProgress)?.action)
            set(0.5f)
            scene.frames(2)
            assertEquals(listOf(100_000L), fake.seeks)
        }
    }

    @Test
    fun `a source that cannot seek leaves the bar a plain line that does nothing`() {
        val fake = FakeNowPlaying(song(canSeek = false))
        withCard(fake) { scene ->
            val bar = assertNotNull(read(scene).bar)
            assertNull(bar.config.getOrNull(SemanticsActions.SetProgress), "no seek action")
            val b = bar.boundsInRoot
            val y = (b.top + b.bottom) / 2f
            scene.sendPointerEvent(PointerEventType.Press, Offset(b.left + 40f, y))
            scene.sendPointerEvent(PointerEventType.Move, Offset(b.left + 200f, y))
            scene.sendPointerEvent(PointerEventType.Release, Offset(b.left + 200f, y))
            scene.frames(3)
            assertTrue(fake.seeks.isEmpty())
            assertFalse(read(scene).texts.isEmpty())
            assertEquals(4f, b.height, 0.5f, "the plain bar keeps its 4 dp height")
        }
    }

    @Test
    fun `a source that refuses the seek lets the bar fall back to where the song is`() {
        val fake = FakeNowPlaying(song(canSeek = true)).also { it.accepts = false }
        withCard(fake) { scene ->
            val b = assertNotNull(read(scene).bar).boundsInRoot
            val y = (b.top + b.bottom) / 2f
            scene.sendPointerEvent(PointerEventType.Press, Offset(b.left + b.width * 0.8f, y))
            scene.sendPointerEvent(PointerEventType.Release, Offset(b.left + b.width * 0.8f, y))
            scene.frames(3)
            assertTrue(fake.seeks.isEmpty())
            assertTrue(read(scene).texts.contains("1:00"), "the real position is shown again: ${read(scene).texts}")
        }
    }
}
