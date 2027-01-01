package io.github.langkurst.ruru.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.langkurst.ruru.app.HeadsetController
import io.github.langkurst.ruru.core.HeadphoneEq
import io.github.langkurst.ruru.core.HeadphoneState
import io.github.langkurst.ruru.core.ListeningMode
import io.github.langkurst.ruru.core.NoiseSettings
import io.github.langkurst.ruru.core.SpatialAudio
import io.github.langkurst.ruru.ui.pages.DeviceProfileRow
import io.github.langkurst.ruru.ui.pages.EqNotPossibleNote
import io.github.langkurst.ruru.ui.pages.LocalProEq
import io.github.langkurst.ruru.ui.pages.NavIcon
import io.github.langkurst.ruru.ui.pages.NavIconView
import io.github.langkurst.ruru.ui.pages.profileIdentity
import io.github.langkurst.ruru.ui.res.*
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/*
 * The cards of the wide Sound page (docs/DESIGN.md, "The Sound page"): the listening modes as tiles, the equaliser you drag on an ember plot, and what
 * goes with the noise level. Ruru on the dial is in NightDial.kt. They draw only what the headphones report and call the same controller functions as
 * the single column's panels.
 */

/** The gap between the cards of a computer page. */
internal val CardGap = 12.dp

/** The room between a computer page's cards and the window's edges. */
internal val DeskMargin = 20.dp

private val CardPad = 20.dp

/** A card of the computer layout: 24dp corners on bough, with a thin edge that catches the light at the top left. */
internal fun Modifier.deskCard(c: RuruColors): Modifier = this
    .clip(Shapes.Panel)
    .background(c.bough)
    .border(1.dp, Brush.linearGradient(0f to c.ink.copy(alpha = if (c.isDark) 0.30f else 0.14f), 0.4f to c.line, 1f to c.line), Shapes.Panel)

/** Thin slanted lines: the texture of the add tile, the equaliser's plot and the played part of the time track. */
internal fun DrawScope.drawHatch(colour: Color, pitch: Dp = 7.dp, width: Dp = 1.6.dp) {
    val step = pitch.toPx() * 1.41f
    val h = size.height
    var x = -h * 1.5f
    while (x < size.width) {
        drawLine(colour, Offset(x, 0f), Offset(x + h * 1.5f, h), width.toPx())
        x += step
    }
}

@Composable
private fun CardLabel(text: String, modifier: Modifier = Modifier) = Txt(text, Ruru.type.group, Ruru.colors.ink3, modifier.semantics { heading() }, maxLines = 1)

/** A round 36dp button with an icon, at the top right of a card. */
@Composable
internal fun RoundIconButton(icon: NavIcon, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val c = Ruru.colors
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val fill = animateColorAsState(if (hovered) c.bark else c.hover, hoverSpec())
    Box(
        modifier
            .size(36.dp)
            .pressSpring(interaction)
            .focusRing(interaction, Shapes.Pill)
            .clip(Shapes.Pill)
            .fillBehind(fill)
            .border(1.dp, c.line, Shapes.Pill)
            .clickable(role = Role.Button, interactionSource = interaction, indication = null, onClick = onClick)
            .hoverable(interaction)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { NavIconView(icon, c.ink, 16.dp) }
}

// ---------------------------------------------------------------- a level that is dragged

/**
 * A figure of the headphones that is dragged on something other than a [LevelSlider]: the same feel and the same rules (the value is sent on every
 * change of step, stays where it was let go while a write is on its way, and then follows the headphones' own figure).
 */
internal class LevelDrag(val scrub: Scrub) {
    var dragging by mutableStateOf<Int?>(null)
    var held by mutableStateOf<Int?>(null)

    fun shown(value: Int) = dragging ?: held ?: value
}

@Composable
internal fun rememberLevelDrag(
    value: Int,
    holdWhile: Boolean,
    enabled: Boolean,
    stepAt: (Float) -> Int,
    fractionOf: (Int) -> Float,
    onCommit: (Int) -> Unit,
): LevelDrag {
    val scope = rememberCoroutineScope()
    val instant = LocalReduceMotion.current
    val drag = remember { LevelDrag(Scrub(fractionOf(value))) }
    val scrub = drag.scrub
    LaunchedEffect(drag.held, holdWhile) {
        if (drag.held != null) {
            delay(if (holdWhile) 3_000L else 150L)
            drag.held = null
        }
    }
    val goal = drag.held ?: value
    LaunchedEffect(goal, instant, enabled) { scrub.glide(scope, fractionOf(goal), instant, Scrub.GLIDE_STIFFNESS) }
    fun to(step: Int) {
        if (step == scrub.mark) return
        scrub.mark = step
        drag.dragging = step
        onCommit(step)
    }
    scrub.onGrab = { f ->
        scrub.startMark = drag.held ?: value
        scrub.mark = scrub.startMark
        drag.dragging = scrub.startMark
        UserInput.dragging = true
        to(stepAt(f))
    }
    scrub.onMove = { f -> to(stepAt(f)) }
    fun done(step: Int) {
        drag.dragging = null
        drag.held = step
        UserInput.dragging = false
        scrub.glide(scope, fractionOf(step), instant)
    }
    scrub.onRelease = { f -> to(stepAt(f)); done(stepAt(f)) }
    scrub.onAbort = { if (scrub.startMark != Int.MIN_VALUE) { to(scrub.startMark); done(scrub.startMark) } }
    return drag
}

/** What a screen reader and the keyboard get from a dragged level: its name, its figure, and the arrow keys (as a [LevelSlider]). */
internal fun Modifier.levelSemantics(label: String, shown: Int, words: String, range: IntRange, enabled: Boolean, interaction: MutableInteractionSource, commit: (Int) -> Unit): Modifier = this
    .semantics {
        contentDescription = label
        stateDescription = words
        progressBarRangeInfo = ProgressBarRangeInfo(shown.toFloat(), range.first.toFloat()..range.last.toFloat(), range.last - range.first - 1)
        if (enabled) setProgress { commit(it.roundToInt().coerceIn(range)); true } else disabled()
    }
    .onKeyEvent { e ->
        if (!enabled || e.type != KeyEventType.KeyDown) return@onKeyEvent false
        val to = when (e.key) {
            Key.DirectionLeft, Key.DirectionDown -> shown - 1
            Key.DirectionRight, Key.DirectionUp -> shown + 1
            Key.MoveHome -> range.first
            Key.MoveEnd -> range.last
            else -> return@onKeyEvent false
        }
        UserInput.pressed()
        commit(to.coerceIn(range))
        true
    }
    .focusable(enabled, interaction)

// ---------------------------------------------------------------- equaliser

/**
 * The headphones' three bands on an ember plot. Each band has a point that is dragged up and down (or moved with the arrow keys); the white line is the
 * sound, the amber line is flat. The card's title is the band that is furthest from flat.
 */
@Composable
internal fun EqCard(h: HeadphoneState, eq: HeadphoneEq, range: IntRange, controller: HeadsetController, onOpenEqualiser: (() -> Unit)?, modifier: Modifier = Modifier) {
    val c = Ruru.colors
    val names = listOf(stringResource(Res.string.eq_bass), stringResource(Res.string.eq_mid), stringResource(Res.string.eq_treble))
    val values = listOf(eq.bass, eq.mid, eq.treble)
    val writing by controller.writes.collectAsState()
    var asking by remember { mutableStateOf(false) }
    val changed = eq != HeadphoneEq()
    val back = rememberFocusBack(asking && changed)
    val span = (range.last - range.first).coerceAtLeast(1)
    val drags = values.mapIndexed { i, v ->
        rememberLevelDrag(
            v, writing > 0, true,
            stepAt = { f -> range.first + (f * span).roundToInt() },
            fractionOf = { (it - range.first).toFloat() / span },
        ) { to -> controller.setEq(when (i) { 0 -> eq.copy(bass = to); 1 -> eq.copy(mid = to); else -> eq.copy(treble = to) }, live = true) }
    }
    val shown = drags.mapIndexed { i, d -> d.shown(values[i]) }
    val top = shown.indices.maxBy { abs(shown[it]) }
    Column(modifier.deskCard(c).padding(8.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, top = 12.dp, end = 12.dp), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f).padding(top = 2.dp)) {
                CardLabel(stringResource(Res.string.sound_own_eq))
                Txt("${names[top]} ${signed(shown[top])}", Ruru.type.big, c.ink, Modifier.padding(top = 2.dp), maxLines = 1)
            }
            if (onOpenEqualiser != null) RoundIconButton(NavIcon.Sliders, stringResource(Res.string.sound_open_eq), onClick = onOpenEqualiser)
        }
        Box(Modifier.fillMaxWidth().heightIn(min = 30.dp).padding(start = 10.dp, end = 12.dp, bottom = 8.dp), contentAlignment = Alignment.CenterStart) {
            if (changed && asking) {
                ConfirmAsk(stringResource(Res.string.eq_reset_ask), stringResource(Res.string.eq_reset_yes), { controller.setEq(HeadphoneEq()); asking = false }, { asking = false })
            } else if (changed) {
                LinkText(stringResource(Res.string.eq_reset), onHold = { controller.setEq(HeadphoneEq()); asking = false }, modifier = Modifier.focusRequester(back)) { asking = true }
            }
        }
        Column(Modifier.fillMaxWidth().weight(1f).heightIn(min = 220.dp).clip(RoundedCornerShape(16.dp)).background(c.eye)) {
            EqPlot(names, shown, drags, range, Modifier.fillMaxWidth().weight(1f)) { i, to ->
                controller.setEq(when (i) { 0 -> eq.copy(bass = to); 1 -> eq.copy(mid = to); else -> eq.copy(treble = to) }, live = true)
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(c.onEye.copy(alpha = 0.25f)))
            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
                names.forEach { Txt(it, Ruru.type.section, c.onEye, Modifier.weight(1f).padding(horizontal = 4.dp).clearAndSetSemantics { }, maxLines = 1, align = TextAlign.Center) }
            }
        }
        if (h.eq != null) {
            Column(Modifier.padding(horizontal = 12.dp)) {
                EqNotPossibleNote()
                if (LocalProEq.current == null) DeviceProfileRow(eq, range, controller, profileIdentity(h))
            }
        }
    }
}

/** The room above the highest and under the lowest place of a point, for its figure. */
private val PlotInset = 46.dp

@Composable
private fun EqPlot(names: List<String>, shown: List<Int>, drags: List<LevelDrag>, range: IntRange, modifier: Modifier, commit: (Int, Int) -> Unit) {
    val c = Ruru.colors
    val scope = rememberCoroutineScope()
    val measurer = rememberTextMeasurer()
    val chip = Ruru.type.mono.copy(color = Color.White)
    val inset = with(LocalDensity.current) { PlotInset.toPx() }
    val sources = remember { List(3) { MutableInteractionSource() } }
    val focused = sources.map { it.collectIsFocusedAsState().value }
    val hovered = sources.map { it.collectIsHoveredAsState().value }
    Box(
        modifier.drawBehind {
            val reach = (size.height - 2 * inset).coerceAtLeast(1f)
            fun yOf(f: Float) = inset + (1f - f) * reach
            // The only reads of the points' places: this draw step, so a drag redraws the plot and composes nothing but the figure.
            val xs = FloatArray(3) { size.width * (it * 2 + 1) / 6f }
            val ys = FloatArray(3) { yOf(drags[it].scrub.fraction.floatValue) }
            val zero = yOf((0 - range.first).toFloat() / (range.last - range.first).coerceAtLeast(1))
            val line = curve(xs, ys, size.width)
            val under = Path().apply { addPath(line); lineTo(size.width, size.height); lineTo(0f, size.height); close() }
            clipPath(under) { drawHatch(Color.White.copy(alpha = 0.42f)) }
            drawLine(c.amber, Offset(0f, zero), Offset(size.width, zero), 2.dp.toPx())
            for (i in 0..2) drawLine(Color.White.copy(alpha = 0.55f), Offset(xs[i], ys[i]), Offset(xs[i], size.height), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())))
            drawPath(line, Color.White, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            for (i in 0..2) {
                val at = Offset(xs[i], ys[i])
                val r = (if (hovered[i] || drags[i].scrub.grabbed.value) 9.dp else 8.dp).toPx()
                drawCircle(c.eye, r, at)
                drawCircle(Color.White, r, at, style = Stroke(2.5.dp.toPx()))
                if (focused[i]) drawCircle(c.onEye, r + 5.dp.toPx(), at, style = Stroke(2.dp.toPx()))
                val text = measurer.measure(signed(shown[i]), chip, maxLines = 1)
                val w = max(text.size.width + 20.dp.toPx(), 38.dp.toPx())
                val hh = 24.dp.toPx()
                val y = at.y - r - 7.dp.toPx() - hh
                drawRoundRect(Color(0xFF131112), Offset(at.x - w / 2, y), Size(w, hh), CornerRadius(hh / 2))
                drawText(text, topLeft = Offset(at.x - text.size.width / 2f, y + (hh - text.size.height) / 2f))
            }
        },
    ) {
        Row(Modifier.fillMaxSize()) {
            names.forEachIndexed { i, name ->
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .levelSemantics(name, shown[i], signed(shown[i]), range, true, sources[i]) { commit(i, it) }
                        .hoverable(sources[i])
                        .scrubInput(drags[i].scrub, scope, enabled = true, vertical = true, inset = inset, label = name),
                )
            }
        }
    }
}

/** A smooth line through the three points that never swings past them, level before the first and after the last. */
private fun curve(xs: FloatArray, ys: FloatArray, width: Float) = Path().apply {
    moveTo(0f, ys[0])
    lineTo(xs[0], ys[0])
    for (i in 1..2) {
        val mid = (xs[i - 1] + xs[i]) / 2f
        cubicTo(mid, ys[i - 1], mid, ys[i], xs[i], ys[i])
    }
    lineTo(width, ys[2])
}

internal fun signed(v: Int) = when {
    v > 0 -> "+$v"
    v < 0 -> "−${-v}"
    else -> "0"
}

// ---------------------------------------------------------------- listening modes

/** The listening modes as tiles, two or three to a row; the one the headphones are in is lit. The line under the name says what can be done with it. */
@Composable
internal fun ModesCard(
    modes: List<ListeningMode>,
    current: ListeningMode?,
    change: ModeChange,
    controller: HeadsetController,
    stars: Boolean,
    /** Whether these headphones keep modes the person makes. */
    ownModes: Boolean,
    canAdd: Boolean,
    canRemove: Boolean,
    adding: Boolean,
    onAdd: () -> Unit,
    onSaveNew: (String) -> Unit,
    onCancelAdd: () -> Unit,
    onRemove: () -> Unit,
    onRemoveNow: () -> Unit,
    editor: Modifier,
    modifier: Modifier = Modifier,
    /** Whether the card has a height to fill; the tiles then share it. */
    fill: Boolean = false,
    columns: Int = 3,
    confirm: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val c = Ruru.colors
    Column(modifier.deskCard(c).padding(start = 14.dp, end = 14.dp, top = CardPad, bottom = 10.dp)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp)) {
            CardLabel(stringResource(Res.string.panel_modes))
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Txt(current?.let { modeName(it) } ?: stringResource(Res.string.page_sound), Ruru.type.big, c.ink, Modifier.weight(1f).semantics { heading() }, maxLines = 1)
                if (canRemove) QuietButton(stringResource(Res.string.action_remove), onRemove, small = true, onHold = onRemoveNow)
            }
            // Only headphones that can also keep the person's own modes are told that this one is fixed: on the others it is nothing they could act on.
            if (ownModes || current?.isPreset == false) Row(Modifier.fillMaxWidth().heightIn(min = 22.dp), verticalAlignment = Alignment.CenterVertically) {
                if (current?.isPreset == true) {
                    Txt(stringResource(Res.string.sound_cant_change), Ruru.type.small, c.ink3, Modifier.weight(1f, fill = false), maxLines = 1)
                    if (canAdd) {
                        Spacer(Modifier.width(6.dp))
                        AccentLink(stringResource(Res.string.sound_make_own), onAdd)
                    }
                } else if (current != null) {
                    Txt(modeSummary(current), Ruru.type.small, c.ink3, maxLines = 1)
                }
            }
        }
        if (confirm != null) confirm()
        Spacer(Modifier.height(12.dp))
        val add = canAdd && !adding
        val cells = modes.size + if (add) 1 else 0
        Column(Modifier.fillMaxWidth().then(if (fill) Modifier.weight(1f, fill = false) else Modifier).selectableGroup(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (start in 0 until cells step columns) {
                Row(Modifier.fillMaxWidth().then(if (fill) Modifier.weight(1f, fill = false).heightIn(min = 68.dp, max = 104.dp) else Modifier.height(72.dp)), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (i in start until start + columns) {
                        val cell = Modifier.weight(1f).fillMaxHeight()
                        when {
                            i < modes.size -> key(modes[i].index) { ModeTile(modes[i], current?.index, change, controller, stars, ownModes, cell) }
                            i < cells -> AddTile(onAdd, cell)
                            else -> Spacer(cell)
                        }
                    }
                }
            }
        }
        if (adding) Column(editor.padding(start = 6.dp, end = 6.dp, top = 12.dp)) { NewModeEditor(onSave = onSaveNew, onCancel = onCancelAdd) }
        // The line keeps its place, so nothing moves when the headphones confirm a change.
        Box(Modifier.fillMaxWidth().heightIn(min = 26.dp).padding(horizontal = 6.dp), contentAlignment = Alignment.CenterStart) { change.confirmed?.let { ConfirmedLine(it) } }
    }
}

@Composable
private fun ModeTile(mode: ListeningMode, current: Int?, change: ModeChange, controller: HeadsetController, stars: Boolean, ownModes: Boolean, modifier: Modifier) {
    val c = Ruru.colors
    val selected = mode.index == current
    val waiting = change.pending == mode.index && !selected
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val fill = animateColorAsState(if (selected) c.lamp else if (hovered) c.frame else c.bark, hoverSpec())
    val name = modeName(mode)
    // The words go by the fill as it is now, not as it will be, so they can be read all through the change.
    val onLamp by remember(fill, c) { derivedStateOf { c.isLamp(fill.value) } }
    val ink = if (onLamp) c.onLamp else c.ink
    val quiet = if (onLamp) c.onLamp.copy(alpha = 0.72f) else c.ink3
    Box(
        modifier
            .pressSpring(interaction, pressed = ROW_PRESS_SCALE)
            .focusRing(interaction, Shapes.Tile, colour = if (selected) c.eye else null)
            .clip(Shapes.Tile)
            .fillBehind(fill)
            .selectable(selected, role = Role.RadioButton, interactionSource = interaction, indication = null) { change.choose(mode.index, current); controller.setMode(mode.index) }
            .hoverable(interaction),
    ) {
        Column(Modifier.fillMaxSize().padding(start = 14.dp, end = 12.dp, top = 10.dp, bottom = 9.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Txt(name, Ruru.type.tile, ink, Modifier.padding(end = if (stars) 20.dp else 0.dp), maxLines = 1)
            Row(verticalAlignment = Alignment.CenterVertically) {
                val under = if (waiting) stringResource(Res.string.status_switching) else if (!mode.isPreset) modeSummary(mode) else if (ownModes) stringResource(Res.string.sound_group_built_in) else ""
                Txt(under, Ruru.type.small, quiet, Modifier.weight(1f, fill = false).shimmer(waiting), maxLines = 1)
                // Only the headphones' own answer draws the tick (ModeChange.confirmed), never the press.
                change.tickFor(mode.index, selected)?.let { said -> key(said) { DrawnTick(c.onLamp, Modifier.padding(start = 6.dp)) } }
            }
        }
        if (stars) Box(Modifier.align(Alignment.TopEnd).padding(top = 4.dp, end = 4.dp)) { FavouriteStar(name, mode.isFavorite, if (selected) c.eye else c.amber, quiet) { controller.setFavorite(mode.index, it) } }
    }
}

@Composable
private fun AddTile(onClick: () -> Unit, modifier: Modifier) {
    val c = Ruru.colors
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val ink = if (hovered) c.ink else c.ink2
    Row(
        modifier
            .pressSpring(interaction, pressed = ROW_PRESS_SCALE)
            .focusRing(interaction, Shapes.Tile)
            .clip(Shapes.Tile)
            .drawBehind { drawRect(c.hover); drawHatch(c.line) }
            .clickable(role = Role.Button, interactionSource = interaction, indication = null, onClick = onClick)
            .hoverable(interaction)
            .padding(start = 14.dp, end = 14.dp, top = 10.dp),
    ) {
        Txt(stringResource(Res.string.sound_add_mode_short), Ruru.type.tile, ink, Modifier.weight(1f), maxLines = 2)
        Canvas(Modifier.padding(start = 6.dp, top = 4.dp).size(12.dp)) {
            val m = size.width / 2
            drawLine(ink, Offset(m, 0f), Offset(m, size.height), 1.5.dp.toPx(), StrokeCap.Round)
            drawLine(ink, Offset(0f, m), Offset(size.width, m), 1.5.dp.toPx(), StrokeCap.Round)
        }
    }
}

// ---------------------------------------------------------------- noise

/** Whether [NoiseCard] has anything to show. */
internal fun hasNoiseExtras(h: HeadphoneState, headerSaysIt: Boolean): Boolean =
    h.capabilities.let { it.ancToggle || it.windBlock || it.spatialAudio || (!noiseEditable(h) && !headerSaysIt) }

/** Whether the noise settings can be changed now: always with live control, otherwise only in one of the person's own modes. */
internal fun noiseEditable(h: HeadphoneState): Boolean =
    h.capabilities.liveNoiseControl || h.modes.firstOrNull { it.index == h.currentModeIndex }.let { it != null && !it.isPreset && it.isEditable }

/** What goes with the noise level on the dial: noise cancelling on or off, Wind Block and Immersive Audio, each with its one line. */
@Composable
internal fun NoiseCard(h: HeadphoneState, noise: NoiseSettings, controller: HeadsetController, headerSaysIt: Boolean, modifier: Modifier = Modifier) {
    val c = Ruru.colors
    val caps = h.capabilities
    val editable = noiseEditable(h)
    val wind = stringResource(Res.string.noise_wind_block)
    val immersive = stringResource(Res.string.noise_immersive)
    Column(modifier.deskCard(c).padding(CardPad), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        CardLabel(stringResource(Res.string.panel_noise))
        if (caps.ancToggle) stringResource(Res.string.noise_cancelling_on).let { on ->
            Setting(on, null) { Toggle(noise.ancEnabled, { controller.setNoise(noise.copy(ancEnabled = it)) }, on, editable) }
        }
        if (caps.windBlock) Setting(wind, stringResource(Res.string.noise_wind_explain)) {
            Toggle(noise.windBlock, { controller.setNoise(noise.copy(windBlock = it)) }, wind, editable)
        }
        if (caps.spatialAudio) Column {
            Txt(immersive, Ruru.type.bodyMedium, c.ink, maxLines = 1)
            Txt(stringResource(Res.string.noise_immersive_explain), Ruru.type.small, c.ink3, maxLines = 2)
            Spacer(Modifier.height(10.dp))
            Segmented(SpatialAudio.entries.map { it to stringResource(it.resource()) }, noise.spatialAudio, { controller.setNoise(noise.copy(spatialAudio = it)) }, immersive, editable)
        }
        if (!editable && !headerSaysIt) {
            val named = h.modes.firstOrNull { it.index == h.currentModeIndex }?.name?.ifBlank { null }
            Txt(if (named != null) stringResource(Res.string.noise_built_in_named, named) else stringResource(Res.string.noise_built_in_unnamed), Ruru.type.small, c.ink3)
        }
    }
}

@Composable
private fun Setting(name: String, explain: String?, control: @Composable () -> Unit) {
    val c = Ruru.colors
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 14.dp)) {
            Txt(name, Ruru.type.bodyMedium, c.ink, maxLines = 1)
            if (explain != null) Txt(explain, Ruru.type.small, c.ink3, maxLines = 2)
        }
        control()
    }
}

/** The played part of a time track: an ember bar with slanted light lines, on a bark track. */
internal fun DrawScope.drawPlayed(c: RuruColors, left: Float, right: Float, at: Float, height: Float) {
    val y = size.height / 2f - height / 2f
    val r = CornerRadius(height / 2f)
    drawRoundRect(c.bark, Offset(left, y), Size(right - left, height), r)
    if (at <= left) return
    val played = Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(left, y, at, y + height, r)) }
    clipPath(played) {
        drawRect(c.eye)
        clipRect(right = at) { drawHatch(Color.White.copy(alpha = 0.38f), pitch = 5.dp, width = 1.5.dp) }
    }
}
