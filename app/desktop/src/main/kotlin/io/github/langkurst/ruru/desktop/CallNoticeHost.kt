package io.github.langkurst.ruru.desktop

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import io.github.langkurst.ruru.app.CallNotice
import io.github.langkurst.ruru.app.CallVoices
import io.github.langkurst.ruru.platform.windows.WinSystem
import io.github.langkurst.ruru.ui.CallNoticeCard
import io.github.langkurst.ruru.ui.CallNoticeWidth
import io.github.langkurst.ruru.ui.RuruTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.awt.GraphicsEnvironment
import java.awt.Rectangle
import java.awt.Toolkit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Says in the corner of the main screen that a call changed the headphones, and that they changed back, whether or not Ruru's window is open. The
 * window exists only while there is something to say, never takes the keyboard focus, and goes by itself.
 */
internal class CallNoticeHost(private val rules: CallVoices, private val scope: CoroutineScope) {
    private val showing = AtomicBoolean(false)

    fun start() {
        scope.launch { rules.notice.collect { if (it != null && showing.compareAndSet(false, true)) Thread(::run, "ruru-call-notice").apply { isDaemon = true }.start() } }
    }

    private fun run() {
        try {
            while (rules.notice.value != null) show()
        } catch (t: Throwable) {
            // The headphones have changed all the same; only the words are missing.
            System.err.println("Ruru: the call notice could not open: $t")
        } finally {
            showing.set(false)
        }
    }

    private fun show() {
        val area = workArea()
        val reduceMotion = os.startsWith("Windows") && !WinSystem.animationsEnabled()
        application(exitProcessOnExit = false) {
            val notice by rules.notice.collectAsState()
            val now = notice
            if (now == null) {
                LaunchedEffect(Unit) { exitApplication() }
                return@application
            }
            val dark = themeOverride() ?: isSystemInDarkTheme()
            Window(
                create = {
                    ComposeWindow().apply {
                        title = "Ruru"
                        // A utility window has no button on the taskbar, which would otherwise come and go with every call.
                        type = java.awt.Window.Type.UTILITY
                        isUndecorated = true
                        isTransparent = true
                        isResizable = false
                        isAlwaysOnTop = true
                        focusableWindowState = false
                        setBounds(OFFSCREEN, OFFSCREEN, CallNoticeWidth.value.roundToInt(), FIRST_HEIGHT)
                    }
                },
                dispose = { it.dispose() },
            ) {
                LaunchedEffect(now) {
                    delay(if (now is CallNotice.Started) STARTED_MS else OVER_MS)
                    rules.dismiss()
                }
                RuruTheme(dark = dark, reduceMotion = reduceMotion) {
                    val density = LocalDensity.current
                    // The height is the words'; the window takes that height and goes to the corner once it is known.
                    Box(Modifier.wrapContentHeight(Alignment.Top, unbounded = true).onSizeChanged { px ->
                        val (w, h) = with(density) { ceil(px.width.toDp().value).toInt() to ceil(px.height.toDp().value).toInt() }
                        val (x, y) = corner(area, w, h, MiniPlayerPlace.height)
                        window.setBounds(x, y, w, h)
                    }) {
                        CallNoticeCard(now, onBack = { scope.launch { rules.putBack() } })
                    }
                }
            }
        }
    }

    private fun workArea(): Rectangle {
        val gc = GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.defaultConfiguration
        val i = Toolkit.getDefaultToolkit().getScreenInsets(gc)
        return gc.bounds.let { Rectangle(it.x + i.left, it.y + i.top, it.width - i.left - i.right, it.height - i.top - i.bottom) }
    }

    internal companion object {
        /** Long enough to read and press the button, short enough to be gone before a screen is shared. */
        const val STARTED_MS = 8_000L
        const val OVER_MS = 4_000L
        private const val MARGIN = 16
        private const val OFFSCREEN = -10_000
        private const val FIRST_HEIGHT = 100

        /** The bottom right corner of [area], above the mini player when it is there ([taken] is its height). */
        fun corner(area: Rectangle, width: Int, height: Int, taken: Int): Pair<Int, Int> =
            Pair(area.x + area.width - width - MARGIN, area.y + area.height - height - MARGIN - if (taken > 0) taken + MARGIN / 2 else 0)
    }
}

/** How much of the corner the mini player has: its height while it shows, otherwise 0. */
internal object MiniPlayerPlace {
    @Volatile var height = 0
}
