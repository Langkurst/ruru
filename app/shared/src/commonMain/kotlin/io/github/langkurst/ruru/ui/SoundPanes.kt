package io.github.langkurst.ruru.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.langkurst.ruru.app.AppState
import io.github.langkurst.ruru.app.HeadsetController
import io.github.langkurst.ruru.core.ControlCategory
import io.github.langkurst.ruru.core.ListeningMode
import io.github.langkurst.ruru.core.NoiseSettings
import io.github.langkurst.ruru.ui.pages.profileIdentity
import io.github.langkurst.ruru.ui.res.*
import org.jetbrains.compose.resources.stringResource

/*
 * The wide Sound page (docs/DESIGN.md, "The Sound page"): two flat panes side by side. A list pane (300dp, on bough) holds the listening
 * modes; the detail pane fills the rest and holds what the headphones are doing now: the song, the volume, the noise settings, the
 * equaliser and the maker's own sound controls, as flat sections with a hairline between them. Nothing here sends anything itself:
 * it calls the same controller functions the single column's panels call, and it keeps [ModeChange] working as it does there.
 */

/** The width of the list pane, hairline included. */
private val ListPaneWidth = 300.dp

/** The height of both panes' headers, hairline included. */
internal val PaneHeaderHeight = 42.dp

/** The header of a phone's page: 48dp, the title in 17sp. */
internal val PhoneHeaderHeight = 48.dp

@Composable
internal fun SoundPanes(state: AppState, controller: HeadsetController, onOpenEqualiser: (() -> Unit)?, modifier: Modifier = Modifier) {
    val h = state.headset
    val caps = h.capabilities
    val hasModes = caps.listeningModes && h.modes.isNotEmpty()
    val shown = h.modes.filter { !it.isEmptySlot() || it.index == h.currentModeIndex }
    val freeSlot = h.modes.firstOrNull { it.isEditable && it.isEmptySlot() }
    val current = h.modes.firstOrNull { it.index == h.currentModeIndex }
    val change = remember { ModeChange() }
    // Both panes use these: the list pane shows the editor and the confirm, the detail header opens them.
    var adding by remember { mutableStateOf(false) }
    var confirmRemove by remember(h.currentModeIndex) { mutableStateOf(false) }
    val pendingMode = change.pending?.let { i -> h.modes.firstOrNull { it.index == i } }
    change.Watch(h.currentModeIndex, pendingMode?.let { modeName(it) })
    val canAdd = caps.editableModes && freeSlot != null
    val canRemove = caps.editableModes && current != null && !current.isPreset && current.isEditable
    Row(modifier.fillMaxSize()) {
        if (hasModes) {
            ModesPane(
                shown,
                h.currentModeIndex,
                change,
                controller,
                stars = caps.favoriteModes,
                canAdd = canAdd,
                adding = adding && freeSlot != null,
                onAdd = { adding = true; confirmRemove = false },
                onSaveNew = { name ->
                    if (freeSlot != null) controller.saveMode(freeSlot.index, name, h.noise ?: NoiseSettings())
                    adding = false
                },
                onCancelAdd = { adding = false },
            )
        }
        DetailPane(
            state,
            controller,
            Modifier.weight(1f),
            title = if (hasModes && current != null) modeName(current) else stringResource(Res.string.page_sound),
            preset = hasModes && current?.isPreset == true,
            canMake = hasModes && canAdd,
            canRemove = hasModes && canRemove,
            onMake = { adding = true; confirmRemove = false },
            onRemove = { confirmRemove = true; adding = false },
            onRemoveNow = { current?.let { controller.removeMode(it.index); confirmRemove = false } },
            confirmRemove = if (confirmRemove && current != null) current else null,
            onConfirmRemove = { m -> controller.removeMode(m.index); confirmRemove = false },
            onCancelRemove = { confirmRemove = false },
            confirmed = change.confirmed,
            switchingTo = pendingMode?.let { modeName(it) },
            onOpenEqualiser = onOpenEqualiser,
        )
    }
}

// ---------------------------------------------------------------- list pane

@Composable
private fun ModesPane(
    modes: List<ListeningMode>,
    currentIndex: Int?,
    change: ModeChange,
    controller: HeadsetController,
    stars: Boolean,
    canAdd: Boolean,
    adding: Boolean,
    onAdd: () -> Unit,
    onSaveNew: (String) -> Unit,
    onCancelAdd: () -> Unit,
) {
    val c = Ruru.colors
    // The editor opens below the list; when the list is taller than the pane, it is scrolled into view.
    val editorInView = remember { BringIntoViewRequester() }
    LaunchedEffect(adding) {
        if (adding) {
            withFrameNanos { }
            editorInView.bringIntoView()
        }
    }
    Column(
        Modifier
            .width(ListPaneWidth)
            .fillMaxHeight()
            .background(c.bough)
            .drawBehind { drawRect(c.line, Offset(size.width - 1.dp.toPx(), 0f), Size(1.dp.toPx(), size.height)) },
    ) {
        PaneHeader(stringResource(Res.string.page_sound), startPad = 14.dp) {
            if (canAdd && !adding) OutlinePill("+ " + stringResource(Res.string.sound_add_mode_short), onAdd)
        }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 12.dp)) {
            val builtIn = modes.filter { it.isPreset }
            val yours = modes.filter { !it.isPreset }
            if (builtIn.isNotEmpty()) {
                GroupLabel(stringResource(Res.string.sound_group_built_in), builtIn.size, Modifier.padding(start = 16.dp, top = 12.dp, bottom = 6.dp))
                ModeRows(builtIn, currentIndex, change, controller, stars)
            }
            if (yours.isNotEmpty()) {
                GroupLabel(stringResource(Res.string.sound_group_yours), yours.size, Modifier.padding(start = 16.dp, top = 12.dp, bottom = 6.dp))
                ModeRows(yours, currentIndex, change, controller, stars)
            }
            if (adding) {
                Column(Modifier.bringIntoViewRequester(editorInView).padding(start = 16.dp, end = 16.dp, top = 12.dp)) {
                    NewModeEditor(onSave = onSaveNew, onCancel = onCancelAdd)
                }
            }
        }
    }
}

/**
 * The modes as two-line rows ([ListRow]'s look): the glyph (the active dot for the headphones' current mode, a ring for the others, the spinner for the
 * one being switched to), the name, and under it "Built in" or the mode's summary. At the end the favourite star, or "Switching" while the headphones are asked.
 */
@Composable
internal fun ModeRows(
    modes: List<ListeningMode>,
    current: Int?,
    change: ModeChange,
    controller: HeadsetController,
    stars: Boolean,
    /** The side margin of the rows: 6dp in the list pane; none inside a phone's section (the section's own padding is the margin). */
    inset: Dp = 6.dp,
) {
    val c = Ruru.colors
    val builtIn = stringResource(Res.string.sound_group_built_in)
    Column(Modifier.fillMaxWidth().selectableGroup().padding(horizontal = inset), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        modes.forEach { mode ->
            val selected = mode.index == current
            val waiting = change.pending != null && mode.index == change.pending && !selected
            val name = modeName(mode)
            ListRow(
                title = name,
                subtitle = if (mode.isPreset) builtIn else modeSummary(mode).ifBlank { null },
                glyph = if (waiting) Glyph.Pending else if (selected) Glyph.Active else Glyph.Idle,
                selected = selected,
                role = Role.RadioButton,
                onClick = { change.choose(mode.index, current); controller.setMode(mode.index) },
                flat = true,
                end = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (waiting) Txt(stringResource(Res.string.status_switching), Ruru.type.mono, c.ink3, Modifier.shimmer(true), maxLines = 1)
                        // Only the headphones' own answer draws the tick (ModeChange.confirmed), never the press.
                        change.tickFor(mode.index, selected)?.let { said ->
                            androidx.compose.runtime.key(said) { DrawnTick(c.calm, Modifier.padding(horizontal = 4.dp)) }
                        }
                        if (stars) FavouriteStar(name, mode.isFavorite) { controller.setFavorite(mode.index, it) }
                    }
                },
            )
        }
    }
}

// ---------------------------------------------------------------- detail pane

@Composable
private fun DetailPane(
    state: AppState,
    controller: HeadsetController,
    modifier: Modifier,
    title: String,
    preset: Boolean,
    canMake: Boolean,
    canRemove: Boolean,
    onMake: () -> Unit,
    onRemove: () -> Unit,
    /** Holding Remove removes the mode without the question. */
    onRemoveNow: () -> Unit,
    confirmRemove: ListeningMode?,
    onConfirmRemove: (ListeningMode) -> Unit,
    onCancelRemove: () -> Unit,
    confirmed: ConfirmedMode?,
    /** The name of the mode the person chose and the headphones have not said they are in yet, or null. */
    switchingTo: String?,
    onOpenEqualiser: (() -> Unit)?,
) {
    val c = Ruru.colors
    val h = state.headset
    val caps = h.capabilities
    val noise = h.noise?.takeIf { caps.noiseCancelling }
    BoxWithConstraints(modifier.fillMaxHeight().background(c.night)) {
      CompositionLocalProvider(LocalPaneWidth provides maxWidth) {
    Column(Modifier.fillMaxSize()) {
        StatusStrip(state, switchingTo)
        PaneHeader(title, startPad = 20.dp, chip = if (preset) stringResource(Res.string.sound_group_built_in) else null) {
            if (preset) {
                // The sentence gives way first (it is cut short, then gone); the link to make an own mode keeps its width.
                Txt(stringResource(Res.string.sound_cant_change), Ruru.type.small, c.ink3, Modifier.weight(1f, fill = false), maxLines = 1)
                if (canMake) {
                    Spacer(Modifier.width(6.dp))
                    AccentLink(stringResource(Res.string.sound_make_own), onMake)
                }
            } else if (canRemove) {
                OutlinePill(stringResource(Res.string.action_remove), onRemove, onHold = onRemoveNow)
            }
        }
        // Right under the button that asked: one line, then Remove and Cancel.
        if (confirmRemove != null) CompositionLocalProvider(LocalPanelStyle provides PanelStyle.Section) { RemoveConfirm(confirmRemove, onConfirmRemove, onCancelRemove) }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
            state.message?.let {
                Box(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 16.dp)) { MessageBar(it.text(), controller::dismissMessage) }
            }
            CompositionLocalProvider(LocalPanelStyle provides PanelStyle.Section) {
                // Each section draws a hairline above itself; the first one is moved up under the header's own hairline so the two are one line.
                Column(Modifier.fillMaxWidth().offset(y = (-1).dp)) {
                    NowPlayingSection(h, controller, playerBar = true)
                    if (noise != null) NoisePanel(h, noise, controller)
                    h.eq?.let { EqPanel(it, h.eqRange ?: -10..10, controller, identity = profileIdentity(h), onOpenEqualiser = onOpenEqualiser) }
                    BrandControlsPanel(h, ControlCategory.SOUND, controller)
                }
            }
        }
        if (confirmed != null) ConfirmedLine(confirmed)
    }
      }
    }
}

/** The question under the detail header before an own mode is removed; it has its own hairline under it, which the first section's line sits on. */
@Composable
private fun RemoveConfirm(mode: ListeningMode, onRemove: (ListeningMode) -> Unit, onCancel: () -> Unit) {
    val c = Ruru.colors
    Row(
        Modifier
            .fillMaxWidth()
            .drawBehind { drawRect(c.lineSoft, Offset(0f, size.height - 1.dp.toPx()), Size(size.width, 1.dp.toPx())) }
            .padding(horizontal = 20.dp, vertical = 8.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Txt(stringResource(Res.string.modes_remove_confirm, mode.name), Ruru.type.body, c.ink2, Modifier.weight(1f), maxLines = 1)
        Spacer(Modifier.width(12.dp))
        ButtonRow {
            QuietButton(stringResource(Res.string.action_remove), { onRemove(mode) }, small = true, danger = true)
            QuietButton(stringResource(Res.string.action_cancel), onCancel, small = true)
        }
    }
}

/** A question over Yes and Cancel, in the look of [RemoveConfirm]: one line of words, then a danger button and a plain one. Tap, Enter and a screen reader's activate all reach these buttons. */
@Composable
internal fun ConfirmAsk(question: String, yes: String, onYes: () -> Unit, onCancel: () -> Unit, modifier: Modifier = Modifier) {
    // The focus moves to the question when it opens, on Cancel (the safe answer), so Enter does not confirm by accident.
    val cancelFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.runtime.LaunchedEffect(Unit) { runCatching { cancelFocus.requestFocus() } }
    Column(modifier.fillMaxWidth().padding(vertical = 6.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
        Txt(question, Ruru.type.body, Ruru.colors.ink2)
        Spacer(Modifier.height(8.dp))
        ButtonRow {
            QuietButton(yes, onYes, small = true, danger = true)
            QuietButton(stringResource(Res.string.action_cancel), onCancel, Modifier.focusRequester(cancelFocus), small = true)
        }
    }
}

/**
 * For the control that opens a [ConfirmAsk]: put the returned requester on it ([focusRequester]) and the focus comes back to it when the question
 * closes (Cancel). When the question closes because the thing it asked about happened, the control may be gone, and nothing is focused.
 */
@Composable
internal fun rememberFocusBack(asking: Boolean): androidx.compose.ui.focus.FocusRequester {
    val back = remember { androidx.compose.ui.focus.FocusRequester() }
    val was = remember { BooleanArray(1) }
    androidx.compose.runtime.LaunchedEffect(asking) {
        if (was[0] && !asking) runCatching { back.requestFocus() }
        was[0] = asking
    }
    return back
}

/** "Quiet confirmed by the headphones" and how long it took, pinned to the bottom of the detail pane over a hairline. */
@Composable
internal fun ConfirmedLine(confirmed: ConfirmedMode) {
    val c = Ruru.colors
    val text = stringResource(Res.string.mode_confirmed, confirmed.name)
    val figure = stringResource(Res.string.seconds_short, secondsText(confirmed.millis, stringResource(Res.string.transfer_decimal)))
    Column(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.lineSoft))
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(6.dp).clip(CircleShape).background(c.calm))
            Spacer(Modifier.width(8.dp))
            val style = Ruru.type.monoSmall.copy(fontSize = 11.5.sp)
            Txt(text, style, c.ink3, Modifier.weight(1f), maxLines = 1)
            Spacer(Modifier.width(8.dp))
            Txt(figure, style, c.ink3, maxLines = 1)
        }
    }
}

// ---------------------------------------------------------------- pieces

/** A pane's 42dp header: the title (14sp SemiBold) with an optional outlined chip after it, a slot at the end, and a hairline under it. */
@Composable
internal fun PaneHeader(title: String, startPad: Dp = 20.dp, chip: String? = null, big: Boolean = false, end: @Composable RowScope.() -> Unit = {}) {
    val c = Ruru.colors
    Row(
        Modifier
            .fillMaxWidth()
            .height(if (big) PhoneHeaderHeight else PaneHeaderHeight)
            .drawBehind { drawRect(c.lineSoft, Offset(0f, size.height - 1.dp.toPx()), Size(size.width, 1.dp.toPx())) }
            .padding(start = startPad, end = if (big) startPad else if (startPad < 20.dp) 14.dp else 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The title and chip are measured first and keep their width; the end slot takes what is left and gives way (its first item is the one that
        // is cut short, see the header in [DetailPane]), so a long word in another language never squeezes the mode's name.
        Row(Modifier.padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Txt(title, if (big) Ruru.type.section.copy(fontWeight = FontWeight.SemiBold, fontSize = 17.sp, lineHeight = 22.sp) else Ruru.type.section.copy(fontWeight = FontWeight.SemiBold), c.ink, Modifier.weight(1f, fill = false).semantics { heading() }, maxLines = 1)
            if (chip != null) {
                Spacer(Modifier.width(10.dp))
                Box(Modifier.border(1.dp, c.line, RoundedCornerShape(5.dp)).padding(horizontal = 6.dp, vertical = 1.dp)) {
                    Txt(chip, Ruru.type.small.copy(fontSize = 11.sp, lineHeight = 15.sp), c.ink3, maxLines = 1)
                }
            }
        }
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) { end() }
    }
}

/** A small outlined button: a 1px line, 6dp corners, ink-3 text that turns ink on hover. */
@Composable
internal fun OutlinePill(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, onHold: (() -> Unit)? = null) {
    val c = Ruru.colors
    val hold = rememberHold()
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val ink by animateColorAsState(if (hovered) c.ink else c.ink3, hoverSpec())
    val shape = RoundedCornerShape(6.dp)
    Box(
        modifier
            .holdGesture(hold, enabled = onHold != null) { onHold?.invoke() }
            .focusRing(interaction, shape)
            .clip(shape)
            .border(1.dp, c.line, shape)
            .holdRing(hold, c.alarm, 6.dp)
            .clickable(role = Role.Button, interactionSource = interaction, indication = null, onClick = onClick)
            .hoverable(interaction)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center,
    ) {
        Txt(text, Ruru.type.small, ink, maxLines = 1)
    }
}

/** A link in the accent colour with an arrow after the text; the arrow is drawn here, hidden from screen readers, and is not part of the words. */
@Composable
internal fun AccentLink(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = Ruru.colors
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    // Full strength at rest (the light theme's link colour is chosen for 4.5:1 on night and bough); ink on hover.
    val ink by animateColorAsState(if (hovered) c.ink else c.link, hoverSpec())
    val shape = RoundedCornerShape(4.dp)
    Row(
        modifier
            .focusRing(interaction, shape, colour = c.link)
            .clip(shape)
            .clickable(role = Role.Button, interactionSource = interaction, indication = null, onClick = onClick)
            .hoverable(interaction)
            .heightIn(min = 20.dp)
            .padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Txt(text, Ruru.type.small, ink, maxLines = 1)
        // The arrow is drawn but not read out: a screen reader says the words only.
        Txt("→", Ruru.type.small, ink, Modifier.padding(start = 4.dp).clearAndSetSemantics { }, maxLines = 1)
    }
}
