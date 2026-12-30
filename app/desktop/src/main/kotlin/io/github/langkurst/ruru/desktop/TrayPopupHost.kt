package io.github.langkurst.ruru.desktop

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import io.github.langkurst.ruru.app.AppModel
import io.github.langkurst.ruru.platform.windows.WinSystem
import io.github.langkurst.ruru.ui.RuruTheme
import io.github.langkurst.ruru.ui.TrayPopup
import io.github.langkurst.ruru.ui.TrayPopupPlacement
import io.github.langkurst.ruru.ui.TrayPopupWidth
import java.awt.GraphicsEnvironment
import java.awt.Toolkit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Opens the tray menu as a small window in the app's own look, in place of the system's menu. The window exists only while the menu is on screen:
 * it opens on a right click, closes when it loses focus, on Escape, or after a choice, and gives everything it used back. If it cannot be opened,
 * [onFailure] is called once and the tray goes back to the system's menu.
 */
internal class TrayPopupHost(
    private val model: AppModel,
    private val onOpen: () -> Unit,
    private val onQuit: () -> Unit,
    private val voice: BatteryVoice,
    private val onFailure: () -> Unit,
) {
    private val showing = AtomicBoolean(false)

    private companion object {
        /** Where the window waits for the one frame it takes to learn its height; it is moved to its place before anyone sees it. */
        val OFFSCREEN = (-10_000).dp
    }

    /** Opens the menu next to ([clickX], [clickY]) (screen pixels, the pointer's place); does nothing if it is already open. */
    fun show(clickX: Int, clickY: Int) {
        if (!showing.compareAndSet(false, true)) return
        Thread({
            try {
                run(clickX, clickY)
            } catch (t: Throwable) {
                System.err.println("Ruru: the tray menu could not open: $t")
                onFailure()
            } finally {
                showing.set(false)
            }
        }, "ruru-tray-popup").start()
    }

    private fun run(clickX: Int, clickY: Int) {
        val area = workAreaAt(clickX, clickY)
        val reduceMotion = os.startsWith("Windows") && !WinSystem.animationsEnabled()
        application(exitProcessOnExit = false) {
            val close = ::exitApplication
            val dark = themeOverride() ?: isSystemInDarkTheme()
            // The height is the content's; the window is put where it belongs once that is known.
            val state = rememberWindowState(size = DpSize(TrayPopupWidth, Dp.Unspecified), position = WindowPosition(OFFSCREEN, OFFSCREEN))
            Window(
                onCloseRequest = close,
                state = state,
                title = "Wubwob",
                undecorated = true,
                transparent = true,
                resizable = false,
                alwaysOnTop = true,
                onKeyEvent = { e -> (e.type == KeyEventType.KeyDown && e.key == Key.Escape).also { if (it) close() } },
            ) {
                var placed by remember { mutableStateOf(false) }
                val info = LocalWindowInfo.current
                // Clicking anywhere else takes the focus away, and that closes the menu.
                LaunchedEffect(Unit) {
                    var focused = false
                    snapshotFlow { info.isWindowFocused }.collect { now ->
                        if (now) focused = true else if (focused) close()
                    }
                }
                RuruTheme(dark = dark, reduceMotion = reduceMotion) {
                    Box(
                        Modifier.onSizeChanged {
                            if (placed) return@onSizeChanged
                            placed = true
                            val (x, y) = TrayPopupPlacement.place(clickX, clickY, window.width, window.height, area)
                            window.setLocation(x, y)
                            window.toFront()
                            window.requestFocus()
                        },
                    ) {
                        val speaks by voice.enabled.collectAsState()
                        TrayPopup(model, onOpen = onOpen, onQuit = onQuit, onClose = close, onSayBattery = if (speaks) voice::sayNow else null)
                    }
                }
            }
        }
    }

    private fun workAreaAt(x: Int, y: Int): TrayPopupPlacement.Area {
        val env = GraphicsEnvironment.getLocalGraphicsEnvironment()
        val gc = env.screenDevices.map { it.defaultConfiguration }.firstOrNull { it.bounds.contains(x, y) } ?: env.defaultScreenDevice.defaultConfiguration
        val b = gc.bounds
        val i = Toolkit.getDefaultToolkit().getScreenInsets(gc)
        return TrayPopupPlacement.Area(b.x + i.left, b.y + i.top, b.x + b.width - i.right, b.y + b.height - i.bottom)
    }
}
