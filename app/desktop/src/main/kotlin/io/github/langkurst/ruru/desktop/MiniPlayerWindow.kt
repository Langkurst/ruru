package io.github.langkurst.ruru.desktop

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.rememberWindowState
import io.github.langkurst.ruru.app.AppModel
import io.github.langkurst.ruru.platform.windows.WinSystem
import io.github.langkurst.ruru.ui.MiniPlayer
import io.github.langkurst.ruru.ui.MiniPlayerWidth
import io.github.langkurst.ruru.ui.RuruTheme
import java.awt.GraphicsConfiguration
import java.awt.GraphicsEnvironment
import java.awt.Rectangle
import java.awt.Toolkit

/**
 * The mini player: a small window in the bottom right of the work area of the screen the app was on, on top of other windows, shown only while the main window is
 * minimised (and only if the person has not turned it off). It never takes the keyboard focus, so a game or a document keeps it. Restoring Ruru
 * from the taskbar or the tray closes it.
 */
@Composable
internal fun MiniPlayerWindow(model: AppModel, mainWindow: Rectangle?) {
    val gc = screenOf(mainWindow)
    val i = Toolkit.getDefaultToolkit().getScreenInsets(gc)
    val area = gc.bounds
    val width = MiniPlayerWidth.value
    val height = 70f
    val margin = 16f
    // AWT already gives the screen in the units a window is placed in, at any display scale.
    val x = (area.x + area.width - i.right) - width - margin
    val y = (area.y + area.height - i.bottom) - height - margin
    val state = rememberWindowState(size = DpSize(MiniPlayerWidth + 2.dp, height.dp), position = WindowPosition(x.dp, y.dp))
    val dark = themeOverride() ?: isSystemInDarkTheme()
    val reduceMotion = os.startsWith("Windows") && !WinSystem.animationsEnabled()
    Window(
        onCloseRequest = {},
        state = state,
        title = "Ruru",
        undecorated = true,
        resizable = false,
        alwaysOnTop = true,
        focusable = false,
    ) {
        DisposableEffect(Unit) {
            MiniPlayerPlace.height = height.toInt()
            onDispose { MiniPlayerPlace.height = 0 }
        }
        RuruTheme(dark = dark, reduceMotion = reduceMotion) { MiniPlayer(model) }
    }
}

/** The screen that held the middle of [window] before it was minimised, or the main screen when that one is gone. */
private fun screenOf(window: Rectangle?): GraphicsConfiguration {
    val env = GraphicsEnvironment.getLocalGraphicsEnvironment()
    val screens = env.screenDevices.map { it.defaultConfiguration }
    return screens[screenIndex(window, screens.map { it.bounds }) ?: return env.defaultScreenDevice.defaultConfiguration]
}

internal fun screenIndex(window: Rectangle?, screens: List<Rectangle>): Int? =
    window?.let { w -> screens.indexOfFirst { it.contains(w.centerX, w.centerY) }.takeIf { it >= 0 } }
