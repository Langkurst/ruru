package io.github.langkurst.ruru.ui.pages

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import io.github.langkurst.ruru.app.DeskPage
import io.github.langkurst.ruru.ui.NamePanel
import io.github.langkurst.ruru.ui.ROW_PRESS_SCALE
import io.github.langkurst.ruru.ui.Ruru
import io.github.langkurst.ruru.ui.Shapes
import io.github.langkurst.ruru.ui.Txt
import io.github.langkurst.ruru.ui.bleed
import io.github.langkurst.ruru.ui.fillBehind
import io.github.langkurst.ruru.ui.focusRing
import io.github.langkurst.ruru.ui.hoverSpec
import io.github.langkurst.ruru.ui.pressSpring
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.langkurst.ruru.app.AppState
import io.github.langkurst.ruru.app.HeadsetController
import io.github.langkurst.ruru.app.Phase
import io.github.langkurst.ruru.core.ControlCategory
import io.github.langkurst.ruru.ui.BrandControlsPanel
import io.github.langkurst.ruru.ui.ExtraSwitches
import io.github.langkurst.ruru.ui.Panel
import io.github.langkurst.ruru.ui.PlatformSwitch
import io.github.langkurst.ruru.ui.SettingsPanel
import io.github.langkurst.ruru.ui.ShortcutPanel
import io.github.langkurst.ruru.ui.hasHeadphoneSettings
import io.github.langkurst.ruru.ui.brandControls
import io.github.langkurst.ruru.ui.hasShortcutChoices
import io.github.langkurst.ruru.ui.res.*
import org.jetbrains.compose.resources.stringResource

/** Settings: what the headphones do (their settings and the shortcut button), then how Ruru runs on this computer. */
@Composable
internal fun SettingsPage(
    state: AppState,
    controller: HeadsetController,
    extras: List<PlatformSwitch>,
    /** The pages that open from here (Night and Tools), and how to open one. */
    rows: List<DeskPage> = emptyList(),
    onOpen: (DeskPage) -> Unit = {},
) {
    PageFrame(stringResource(Res.string.panel_settings), state, controller) {
        val h = state.headset
        val connected = state.phase == Phase.Connected
        val left = connected && (hasHeadphoneSettings(h) || brandControls(h, ControlCategory.GENERAL).isNotEmpty())
        val right = (connected && (hasShortcutChoices(h) || brandControls(h, ControlCategory.CONTROLS).isNotEmpty())) || extras.isNotEmpty()
        // One flat section after another: the headphones' settings, then the app's own.
        NamePanel(state)
        if (left) SettingsPanel(h, controller, title = stringResource(Res.string.panel_headphones))
        if (right && connected) ShortcutPanel(h, controller)
        if (connected) BrandControlsPanel(h, ControlCategory.CONTROLS, controller)
        if (extras.isNotEmpty()) Panel(stringResource(Res.string.panel_computer)) { ExtraSwitches(extras) }
        if (rows.isNotEmpty()) Panel(null) { rows.forEach { page -> OpenRow(page, state) { onOpen(page) } } }
        BackupPanel()
    }
}

/** A row that opens another page: its icon, its name, what is on it, and a chevron. */
@Composable
private fun OpenRow(page: DeskPage, state: AppState, onClick: () -> Unit) {
    val c = Ruru.colors
    val (title, about) = when (page) {
        DeskPage.Night -> stringResource(Res.string.night_panel_title) to stringResource(Res.string.night_on_hint)
        else -> pageTitle(page) to toolNames(state).joinToString(stringResource(Res.string.list_separator))
    }
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val fill = animateColorAsState(if (hovered) c.hover else Color.Transparent, hoverSpec())
    Row(
        Modifier
            .bleed(10.dp)
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .pressSpring(interaction, pressed = ROW_PRESS_SCALE)
            .focusRing(interaction, Shapes.Row)
            .clip(Shapes.Row)
            .fillBehind(fill)
            .clickable(role = Role.Button, interactionSource = interaction, indication = null, onClick = onClick)
            .hoverable(interaction)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NavIconView(pageIcon(page), c.ink2, 18.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Txt(title, Ruru.type.body, c.ink, maxLines = 1)
            Txt(about, Ruru.type.small, c.ink3, maxLines = 2)
        }
        NavIconView(NavIcon.Next, c.ink3, 16.dp)
    }
}
