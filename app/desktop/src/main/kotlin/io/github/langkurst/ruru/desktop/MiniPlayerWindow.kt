package io.github.langkurst.ruru.desktop

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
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
import java.awt.GraphicsEnvironment
import java.awt.Toolkit

/**
 * The mini player: a small window in the bottom right of the screen's work area, on top of other windows, shown only while the main window is
 * minimised (and only if the person has not turned it off). It never takes the keyboard focus, so a game or a document keeps it. Restoring Ruru
 * from the taskbar or the tray closes it.
 */
@Composable
internal fun MiniPlayerWindow(model: AppModel) {
    val env = GraphicsEnvironment.getLocalGraphicsEnvironment()
    val gc = env.defaultScreenDevice.defaultConfiguration
    val i = Toolkit.getDefaultToolkit().getScreenInsets(gc)
    val area = gc.bounds
    val density = gc.defaultTransform.scaleX.coerceAtLeast(1.0)
    val width = MiniPlayerWidth.value
    val height = 70f
    val margin = 16f
    val x = ((area.x + area.width - i.right) / density).toFloat() - width - margin
    val y = ((area.y + area.height - i.bottom) / density).toFloat() - height - margin
    val state = rememberWindowState(size = DpSize(MiniPlayerWidth + 2.dp, height.dp), position = WindowPosition(x.dp, y.dp))
    val dark = themeOverride() ?: isSystemInDarkTheme()
    val reduceMotion = os.startsWith("Windows") && !WinSystem.animationsEnabled()
    Window(
        onCloseRequest = {},
        state = state,
        title = "Wubwob",
        undecorated = true,
        resizable = false,
        alwaysOnTop = true,
        focusable = false,
    ) {
        RuruTheme(dark = dark, reduceMotion = reduceMotion) { MiniPlayer(model) }
    }
}
