package io.github.langkurst.ruru.ui.dance

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import io.github.langkurst.ruru.app.eq.LibraryTags
import io.github.langkurst.ruru.app.settings.SettingsStore
import io.github.langkurst.ruru.app.settings.createSettingsStore
import io.github.langkurst.ruru.ui.LocalDesk
import io.github.langkurst.ruru.ui.Panel
import io.github.langkurst.ruru.ui.Ruru
import io.github.langkurst.ruru.ui.Segmented
import io.github.langkurst.ruru.ui.Txt
import io.github.langkurst.ruru.ui.focusRing
import io.github.langkurst.ruru.ui.hoverSpec
import io.github.langkurst.ruru.ui.pages.FilterChip
import io.github.langkurst.ruru.ui.res.Res
import io.github.langkurst.ruru.ui.res.goose
import io.github.langkurst.ruru.ui.res.goose_about
import io.github.langkurst.ruru.ui.res.goose_auto
import io.github.langkurst.ruru.ui.res.goose_auto_hint
import io.github.langkurst.ruru.ui.res.goose_chill
import io.github.langkurst.ruru.ui.res.goose_chill_hint
import io.github.langkurst.ruru.ui.res.goose_full
import io.github.langkurst.ruru.ui.res.goose_full_hint
import io.github.langkurst.ruru.ui.res.goose_music
import io.github.langkurst.ruru.ui.res.goose_off
import io.github.langkurst.ruru.ui.res.goose_off_hint
import io.github.langkurst.ruru.ui.res.low_auto_hint
import io.github.langkurst.ruru.ui.res.low_auto_now
import io.github.langkurst.ruru.ui.res.low_off_hint
import io.github.langkurst.ruru.ui.res.low_on
import io.github.langkurst.ruru.ui.res.low_on_hint
import io.github.langkurst.ruru.ui.res.low_title
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** How much the goose does. [Off] takes it off the dial altogether, and then it costs nothing. */
internal enum class GooseMode(val title: StringResource, val hint: StringResource) {
    Auto(Res.string.goose_auto, Res.string.goose_auto_hint),
    Full(Res.string.goose_full, Res.string.goose_full_hint),
    Chill(Res.string.goose_chill, Res.string.goose_chill_hint),
    Off(Res.string.goose_off, Res.string.goose_off_hint),
}

/** Low hardware mode: fewer frames for a computer or phone that can't keep up. [Auto] turns it on when that is measured, see [PaceKeeper]. */
internal enum class LowHardware(val title: StringResource, val hint: StringResource) {
    Auto(Res.string.goose_auto, Res.string.low_auto_hint),
    On(Res.string.low_on, Res.string.low_on_hint),
    Off(Res.string.goose_off, Res.string.low_off_hint),
}

/** The chosen [GooseMode], remembered between runs. */
internal class GooseChoice(private val store: SettingsStore) {
    private var state by mutableStateOf(GooseMode.entries.firstOrNull { it.name == store.getString(KEY) } ?: GooseMode.Auto)
    var mode: GooseMode
        get() = state
        set(to) { state = to; store.putString(KEY, to.name) }

    private var kind by mutableStateOf(store.getString(MUSIC_KEY)?.takeIf { it in DANCES })

    /** The dance for a song whose player does not say the genre (a web browser never does), or null to only listen. */
    var music: String?
        get() = kind
        set(to) { kind = to; store.putString(MUSIC_KEY, to.orEmpty()) }

    private var spare by mutableStateOf(LowHardware.entries.firstOrNull { it.name == store.getString(LOW_KEY) } ?: LowHardware.Auto)
    var low: LowHardware
        get() = spare
        set(to) { spare = to; store.putString(LOW_KEY, to.name) }

    companion object {
        const val KEY = "goose.mode"
        const val LOW_KEY = "goose.low"
        const val MUSIC_KEY = "goose.music"
        val shared by lazy { GooseChoice(createSettingsStore()) }
    }
}

/** The four choices, on the Settings page of a computer and the More tab of a phone. */
@Composable
internal fun GoosePanel(choice: GooseChoice = GooseChoice.shared) {
    val title = stringResource(Res.string.goose)
    Panel(title) {
        val c = Ruru.colors
        Segmented(GooseMode.entries.map { it to stringResource(it.title) }, choice.mode, { choice.mode = it }, title)
        Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Txt(stringResource(choice.mode.hint), Ruru.type.small, c.ink2)
            Txt(stringResource(Res.string.goose_about), Ruru.type.small, c.ink3)
        }
        GooseMusic(choice, Modifier.padding(top = 12.dp))
        if (choice.mode != GooseMode.Off) LowHardwareChoice(choice, Modifier.padding(top = 16.dp))
    }
}

@Composable
private fun LowHardwareChoice(choice: GooseChoice, modifier: Modifier) {
    val title = stringResource(Res.string.low_title)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Txt(title, Ruru.type.small, Ruru.colors.ink2)
        Segmented(LowHardware.entries.map { it to stringResource(it.title) }, choice.low, { choice.low = it }, title)
        Txt(stringResource(if (choice.low == LowHardware.Auto && gooseSlowed) Res.string.low_auto_now else choice.low.hint), Ruru.type.small, Ruru.colors.ink2)
    }
}

/** What someone mostly plays, for a player that keeps the genre to itself. Pressing the chosen one again clears it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GooseMusic(choice: GooseChoice, modifier: Modifier) {
    if (choice.mode != GooseMode.Auto && choice.mode != GooseMode.Full) return
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Txt(stringResource(Res.string.goose_music), Ruru.type.small, Ruru.colors.ink2)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for ((id, name) in LibraryTags.MUSIC) FilterChip(name, choice.music == id, { choice.music = id.takeIf { it != choice.music } })
        }
    }
}

/** The small button in the corner of the dial: what the goose is set to, and the way to change it. It stays when the goose is off, to get it back. */
@Composable
internal fun GooseButton(modifier: Modifier = Modifier, choice: GooseChoice = GooseChoice.shared) {
    val c = Ruru.colors
    var open by remember { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val fill = animateColorAsState(if (hovered || open) c.bark else Color.Transparent, hoverSpec())
    val shape = RoundedCornerShape(8.dp)
    val tall = if (LocalDesk.current) 32.dp else 48.dp
    Box(modifier) {
        Row(
            Modifier
                .focusRing(interaction, shape)
                .clip(shape)
                .background(fill.value)
                .clickable(role = Role.Button, interactionSource = interaction, indication = null) { open = !open }
                .hoverable(interaction)
                .heightIn(min = tall)
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Txt(stringResource(Res.string.goose), Ruru.type.small, c.ink2, maxLines = 1)
            Txt(stringResource(choice.mode.title), Ruru.type.small, c.ink, maxLines = 1)
        }
        if (open) {
            val focus = remember { FocusRequester() }
            Popup(popupPositionProvider = Above, onDismissRequest = { open = false }, properties = PopupProperties(focusable = true)) {
                LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
                val box = RoundedCornerShape(10.dp)
                Column(Modifier.widthIn(max = 280.dp).clip(box).background(c.bough).border(1.dp, c.line, box).focusRequester(focus).focusable().padding(6.dp).selectableGroup()) {
                    for (mode in GooseMode.entries) GooseItem(mode, mode == choice.mode) { choice.mode = mode; open = false }
                    GooseMusic(choice, Modifier.padding(horizontal = 10.dp, vertical = 8.dp))
                }
            }
        }
    }
}

@Composable
private fun GooseItem(mode: GooseMode, chosen: Boolean, onClick: () -> Unit) {
    val c = Ruru.colors
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val fill = animateColorAsState(if (hovered) c.bark else Color.Transparent, hoverSpec())
    val shape = RoundedCornerShape(6.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .focusRing(interaction, shape)
            .clip(shape)
            .background(fill.value)
            .selectable(chosen, role = Role.RadioButton, interactionSource = interaction, indication = null, onClick = onClick)
            .hoverable(interaction)
            .padding(horizontal = 10.dp, vertical = 7.dp),
    ) {
        Txt(stringResource(mode.title), Ruru.type.body, if (chosen) c.eye else c.ink)
        Txt(stringResource(mode.hint), Ruru.type.small, c.ink3)
    }
}

/** Over the button, right edges together, or under it when there is no room. */
private object Above : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val x = (anchorBounds.right - popupContentSize.width).coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0))
        val y = (anchorBounds.top - popupContentSize.height - 6).let { if (it < 0) anchorBounds.bottom + 6 else it }
        return IntOffset(x, y.coerceIn(0, (windowSize.height - popupContentSize.height).coerceAtLeast(0)))
    }
}
