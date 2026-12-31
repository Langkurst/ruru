package io.github.langkurst.ruru.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import io.github.langkurst.ruru.app.AppModel
import io.github.langkurst.ruru.app.Phase
import io.github.langkurst.ruru.app.quickModes
import io.github.langkurst.ruru.ui.res.*
import org.jetbrains.compose.resources.stringResource

/** How wide the tray menu is. */
val TrayPopupWidth = 340.dp

/**
 * The menu that opens from the tray icon, drawn in the app's own look instead of the system's menu (which Windows does not let an app
 * restyle): the headphones' name and battery, the player (the same slim player as on a phone: cover, song, previous, play or pause, next),
 * the quick listening modes, then Open Ruru and Quit. The caller puts it in a small window by the tray icon and closes it when [onClose]
 * says so (after any choice that is not a listening mode). "Say battery level" is there when [onSayBattery] is given and a level is known.
 */
@Composable
fun TrayPopup(model: AppModel, onOpen: () -> Unit, onQuit: () -> Unit, onClose: () -> Unit, onSayBattery: (() -> Unit)? = null) {
    val controller by model.controller.collectAsState()
    val state by controller.state.collectAsState()
    val c = Ruru.colors
    val h = state.headset
    val connected = state.phase == Phase.Connected
    CompositionLocalProvider(LocalPanelStyle provides PanelStyle.Section, LocalDesk provides true, LocalOwlReactions provides remember { OwlReactions() }) {
        Column(Modifier.width(TrayPopupWidth).clip(Shapes.Panel).background(c.bough).border(1.dp, c.line, Shapes.Panel).testTag("tray-popup")) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                DeviceMark(30.dp, state)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Txt(headphoneShortName(state), Ruru.type.bodyMedium, c.ink, maxLines = 1)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val dot = if (connected) c.calm else c.ink4
                        Box(Modifier.size(6.dp).clip(CircleShape).background(dot))
                        Spacer(Modifier.width(6.dp))
                        Txt(statusLine(state, stringResource(Res.string.header_connected)), Ruru.type.small, c.ink3, maxLines = 1)
                    }
                }
                if (connected) h.batteryPercent?.let { Txt("$it%", Ruru.type.mono, c.ink2, maxLines = 1) }
            }
            if (connected) {
                PlayerBar(h, controller)
                val modes = quickModes(h)
                if (modes.isNotEmpty()) {
                    Hairline()
                    Txt(stringResource(Res.string.panel_modes).uppercase(), Ruru.type.group, c.ink3, Modifier.padding(start = 14.dp, top = 10.dp, bottom = 4.dp), maxLines = 1)
                    for (mode in modes) {
                        val active = mode.index == h.currentModeIndex
                        TrayRow(modeName(mode), active, onClick = { controller.setMode(mode.index) }, glyph = true)
                    }
                    Spacer(Modifier.height(4.dp))
                }
            }
            Hairline()
            if (connected && h.batteryPercent != null && onSayBattery != null) {
                TrayRow(stringResource(Res.string.tray_say_battery), false, onClick = { onSayBattery(); onClose() })
            }
            TrayRow(stringResource(Res.string.tray_open), false, onClick = { onOpen(); onClose() })
            TrayRow(stringResource(Res.string.tray_quit), false, onClick = { onClose(); onQuit() })
            Spacer(Modifier.height(4.dp))
        }
    }
}

@Composable
private fun Hairline() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(Ruru.colors.lineSoft))
}

/** One row of the menu: an optional glyph (the active mode's eye-yellow dot, or an empty ring), the label, a hover tint. */
@Composable
private fun TrayRow(label: String, active: Boolean, onClick: () -> Unit, glyph: Boolean = false) {
    val c = Ruru.colors
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val fill = animateColorAsState(if (hovered) c.hover else Color.Transparent, hoverSpec())
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp)
            .height(32.dp)
            .clip(Shapes.Row)
            .fillBehind(fill)
            .clickable(role = Role.Button, interactionSource = interaction, indication = null, onClick = onClick)
            .hoverable(interaction)
            .semantics { contentDescription = label }
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Start,
    ) {
        if (glyph) {
            Box(
                Modifier.size(10.dp).clip(CircleShape).then(
                    if (active) Modifier.background(c.eye) else Modifier.border(1.5.dp, c.ink4, CircleShape),
                ),
            )
            Spacer(Modifier.width(10.dp))
        }
        Txt(label, Ruru.type.body, if (active || !glyph) c.ink else c.ink2, maxLines = 1)
    }
}
