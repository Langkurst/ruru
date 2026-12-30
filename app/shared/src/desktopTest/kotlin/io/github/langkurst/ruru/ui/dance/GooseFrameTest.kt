package io.github.langkurst.ruru.ui.dance

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.langkurst.ruru.app.settings.MemorySettingsStore
import io.github.langkurst.ruru.ui.LocalClockRests
import io.github.langkurst.ruru.ui.RuruTheme
import kotlinx.coroutines.asCoroutineDispatcher
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.test.Test
import kotlin.test.assertTrue

/** How often the dancing goose makes the window draw. */
class GooseFrameTest {
    /**
     * A window on a 60 Hz screen beside a 240 Hz one: the clock ticks 240 times a second, and the window draws on each tick something asked for. The goose
     * asks for a tick and then shows a new picture; when those are two different ticks, every step of the dance draws the whole window twice.
     */
    @Test
    fun eachStepOfADanceDrawsTheWindowOnce() {
        val ui = Executors.newSingleThreadExecutor { Thread(it, "ui").apply { isDaemon = true } }
        fun <T> onUi(block: () -> T): T = ui.submit(Callable { block() }).get()
        var scene: ImageComposeScene? = null
        try {
            val choice = GooseChoice(MemorySettingsStore()).apply { mode = GooseMode.Full }
            scene = onUi {
                try {
                    val owner = object : LifecycleOwner {
                        val registry = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
                        override val lifecycle: Lifecycle get() = registry
                    }
                    ImageComposeScene(width = 400, height = 300, density = Density(1f), coroutineContext = ui.asCoroutineDispatcher()) {
                        RuruTheme(dark = true) {
                            CompositionLocalProvider(LocalScreenHz provides 60, LocalClockRests provides true, LocalLifecycleOwner provides owner) {
                                LiveGoose(true, "song", "House", asleep = false, calm = false, aware = false, Modifier.size(400.dp, 300.dp), choice, PaceKeeper())
                            }
                        }
                    }
                } catch (e: UnsatisfiedLinkError) {
                    println("skipped: no native Skia here (${e.message})")
                    null
                }
            }
            val window = scene ?: return
            val tick = 1_000_000_000L / 240
            val began = System.nanoTime()
            var drawn = 0; var n = 0L
            while (n < 240 * 4) {
                n++
                val due = began + n * tick
                while (System.nanoTime() < due) java.util.concurrent.locks.LockSupport.parkNanos(due - System.nanoTime())
                val drew = onUi { window.hasInvalidations().also { if (it) window.render(n * tick).close() } }
                if (drew && n > 240 * 2) drawn++
            }
            println("goose: ${drawn / 2} drawings a second at 60 steps a second")
            assertTrue(drawn > 2 * 10, "the goose hardly moves: ${drawn / 2} drawings a second")
            assertTrue(drawn < 2 * 80, "the window draws ${drawn / 2} times a second for 60 steps")
        } finally {
            scene?.let { s -> onUi { s.close() } }
            ui.shutdown()
        }
    }
}
