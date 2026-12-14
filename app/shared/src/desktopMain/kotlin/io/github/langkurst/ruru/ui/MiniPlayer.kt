package io.github.langkurst.ruru.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import io.github.langkurst.ruru.app.AppModel
import io.github.langkurst.ruru.app.Phase

/** How wide the mini player is: the phone player (cover, song, previous, play or pause, next) and nothing else. */
val MiniPlayerWidth = 340.dp

/** The small player that floats by the corner of the screen while the main window is minimised. Nothing is drawn until the headphones are connected. */
@Composable
fun MiniPlayer(model: AppModel) {
    val controller by model.controller.collectAsState()
    val state by controller.state.collectAsState()
    val c = Ruru.colors
    if (state.phase != Phase.Connected) return
    CompositionLocalProvider(LocalPanelStyle provides PanelStyle.Section, LocalDesk provides true, LocalOwlReactions provides remember { OwlReactions() }) {
        Box(Modifier.width(MiniPlayerWidth).clip(Shapes.Panel).background(c.bough).border(1.dp, c.line, Shapes.Panel).testTag("mini-player")) {
            PlayerBar(state.headset, controller)
        }
    }
}
