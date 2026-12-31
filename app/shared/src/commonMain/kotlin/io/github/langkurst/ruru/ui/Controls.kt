package io.github.langkurst.ruru.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import kotlinx.coroutines.launch
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.text.drawText
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import kotlin.concurrent.Volatile
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.runtime.State
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.layout
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.langkurst.ruru.ui.res.Res
import io.github.langkurst.ruru.ui.res.choice_not_set
import org.jetbrains.compose.resources.stringResource
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

@Composable
fun Txt(
    text: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    maxLines: Int = Int.MAX_VALUE,
    align: TextAlign? = null,
) {
    BasicText(
        text = text,
        modifier = modifier,
        style = if (align == null) style.copy(color = color) else style.copy(color = color, textAlign = align),
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

/**
 * A visible ring while the control has keyboard focus, in [colour] (ink-2 unless given). With
 * [outside] it is drawn 3 dp outside a pill-shaped control, for controls whose own fill is ink,
 * where a ring on top would vanish (a switch that is on).
 */
fun Modifier.focusRing(
    interaction: MutableInteractionSource,
    shape: Shape,
    colour: Color? = null,
    outside: Boolean = false,
): Modifier = composed {
    val focused by interaction.collectIsFocusedAsState()
    val ring = colour ?: Ruru.colors.ink2
    when {
        !focused -> this
        outside -> drawBehind {
            val width = 2.dp.toPx()
            val inset = 3.dp.toPx() + width / 2
            drawRoundRect(
                ring,
                topLeft = Offset(-inset, -inset),
                size = Size(size.width + 2 * inset, size.height + 2 * inset),
                cornerRadius = CornerRadius(size.height / 2 + inset),
                style = Stroke(width),
            )
        }
        else -> border(2.dp, ring, shape)
    }
}

/** How small a pressed button gets: 0.96 of its size. A row, which is wide, uses [ROW_PRESS_SCALE] so the dip stays a few pixels. */
const val PRESS_SCALE = 0.96f
const val ROW_PRESS_SCALE = 0.985f

/**
 * Press feedback for buttons and rows: while [interaction] is pressed the control dips to [pressed] of its size, and it springs back
 * (with a little overshoot, settled in about 150 ms) when let go. One modifier for every control, so it feels the same everywhere.
 * Put it before the clip and the fill, so the whole control scales. The scale is read only while drawing (a graphics layer), so a press
 * recomposes the control twice (down, up) and nothing per frame. With reduced motion, and while disabled, nothing moves.
 */
fun Modifier.pressSpring(interaction: InteractionSource, enabled: Boolean = true, pressed: Float = PRESS_SCALE): Modifier = composed {
    val reduce = LocalReduceMotion.current
    val down by interaction.collectIsPressedAsState()
    // Going down takes the fast duration on the ease-out curve; coming back is the snap spring (almost no overshoot).
    val goingDown = down && enabled && !reduce
    LaunchedEffect(goingDown) { if (goingDown) UserInput.pressed() }
    val scale = animateFloatAsState(if (goingDown) pressed else 1f, if (goingDown) tween(Motion.FAST_MS, easing = Motion.EaseOut) else Motion.snap(), label = "press")
    if (RecomposeProbe.enabled) SideEffect { RecomposeProbe.note("pressSpring") }
    graphicsLayer {
        val s = scale.value
        scaleX = s
        scaleY = s
    }
}

@Composable
fun Panel(
    title: String?,
    modifier: Modifier = Modifier,
    /** Drawn at the end of the title row (a count, a small button). Needs a [title]. */
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = Ruru.colors
    val desk = LocalDesk.current
    if (LocalPanelStyle.current == PanelStyle.Section) {
        // A flat section of a pane: no box, a hairline above it, the title as a small label (docs/DESIGN.md, "The Sound page").
        Column(
            modifier
                .fillMaxWidth()
                .drawBehind { drawRect(c.lineSoft, Offset.Zero, Size(size.width, 1.dp.toPx())) }
                .padding(horizontal = sectionSide(), vertical = 16.dp),
        ) {
            // The hairline above runs the full width; what is drawn in the section stops at 720dp so a slider is not stretched across a wide window.
            Column(Modifier.widthIn(max = SectionContentMaxWidth)) {
                if (title != null) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                        // The label keeps its width (a long word in another language is never broken); the links take what is left, at the right edge.
                        GroupLabel(title)
                        Box(Modifier.weight(1f).padding(start = 12.dp), contentAlignment = Alignment.CenterEnd) { if (trailing != null) trailing() }
                    }
                    Spacer(Modifier.height(12.dp))
                }
                content()
            }
        }
        return
    }
    Column(
        (if (desk) modifier.fillMaxWidth().deskCard(c).padding(20.dp) else modifier
            .fillMaxWidth()
            .clip(Shapes.Panel)
            .background(c.bough)
            .border(1.dp, c.line, Shapes.Panel)
            .padding(horizontal = 16.dp, vertical = 14.dp)),
    ) {
        if (title != null) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Txt(title, Ruru.type.section, c.ink, Modifier.weight(1f).semantics { heading() })
                if (trailing != null) trailing()
            }
            Spacer(Modifier.height(8.dp))
        }
        content()
    }
}

/** The side padding of a flat section: 20dp in a computer's pane, 16dp on a phone. */
@Composable
internal fun sectionSide(): Dp = if (LocalDesk.current) 20.dp else 16.dp

/** How wide the content of a flat pane section gets, whatever the width of the window. */
internal val SectionContentMaxWidth = 720.dp

/** The gap between stacked panels: 16dp between cards, none between flat sections (their hairlines are the separation). */
@Composable
internal fun panelGap(): Dp = if (LocalPanelStyle.current == PanelStyle.Section) 0.dp else 16.dp

/** A cap on the width of a card. The cards of a computer page are all as wide as the page, and a flat section is as wide as its pane (its content stops at [SectionContentMaxWidth] by itself). */
internal fun Modifier.cardMaxWidth(max: Dp): Modifier = composed { if (LocalPanelStyle.current == PanelStyle.Section || LocalDesk.current) this else widthIn(max = max) }

/** A hint is a sentence to read, so its lines stop at a comfortable length however wide the panel is. */
internal val HintMaxWidth = 460.dp

@Composable
fun SettingRow(label: String, hint: String? = null, enabled: Boolean = true, trailing: @Composable () -> Unit) {
    val c = Ruru.colors
    // In a flat pane section a row is as a [ControlRow]: the label in ink-2 and, when there is one, the hint on a second line in small ink-3.
    val flat = LocalPanelStyle.current == PanelStyle.Section
    Row(Modifier.fillMaxWidth().heightIn(min = if (flat) (if (LocalDesk.current) 34.dp else 48.dp) else 40.dp).padding(vertical = if (flat) 3.dp else 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Txt(label, Ruru.type.body, if (!enabled) c.ink3 else if (flat) c.ink2 else c.ink)
            if (hint != null) Txt(hint, Ruru.type.small, c.ink3, Modifier.widthIn(max = HintMaxWidth))
        }
        trailing()
    }
}

/**
 * A fill drawn in the draw step from a [State], so an animated colour (a hover tint) repaints the box without composing it
 * again on every frame. Use it after the box's own clip; [shape] only matters when there is no clip.
 */
fun Modifier.fillBehind(colour: State<Color>, shape: Shape = RectangleShape): Modifier = drawBehind {
    val fill = colour.value
    if (fill.alpha > 0f) {
        if (shape === RectangleShape) drawRect(fill) else drawOutline(shape.createOutline(size, layoutDirection, this), fill)
    }
}

@Composable
fun Toggle(checked: Boolean, onChange: (Boolean) -> Unit, label: String, enabled: Boolean = true, touchTarget: Boolean = false) {
    val c = Ruru.colors
    val interaction = remember { MutableInteractionSource() }
    // Both are read while drawing (the thumb through a graphics layer), so a flip repaints the switch and composes nothing.
    val slide = animateFloatAsState(if (checked) 1f else 0f, moveSpec())
    val track = animateColorAsState(if (checked) c.eye else c.bark, hoverSpec())
    val edge = animateColorAsState(if (checked) Color.Transparent else c.line, hoverSpec())
    val thumb = animateColorAsState(if (checked) c.onEye else c.ink3, hoverSpec())
    // While pressed the thumb widens by a fifth, towards the middle of the track, and settles as it travels (the snap spring does not pass full size).
    val pressedNow by interaction.collectIsPressedAsState()
    val stretch = animateFloatAsState(if (pressedNow && enabled && !LocalReduceMotion.current) 1.2f else 1f, Motion.snap())
    val switch = Modifier
        .toggleable(value = checked, enabled = enabled, role = Role.Switch, interactionSource = interaction, indication = null, onValueChange = onChange)
        .semantics { contentDescription = label }
    // One switch everywhere: the compact 28 x 16 one. On a phone its tappable area is 48dp each way.
    val touch = touchTarget || !LocalDesk.current
    val inset = 2.dp
    val thumbSize = 12.dp
    Box(
        // [touchTarget] (a phone): the tappable area is at least 48 dp each way, the switch is drawn as before.
        Modifier
            .then(if (touch) switch.minTouch() else Modifier)
            .size(width = 28.dp, height = 16.dp)
            .focusRing(interaction, CircleShape, outside = true)
            .clip(CircleShape)
            .drawBehind {
                val t = track.value
                val fade = if (enabled) 1f else 0.5f
                drawRect(t.copy(alpha = t.alpha * fade))
                val e = edge.value
                val w = 1.dp.toPx()
                drawRoundRect(e.copy(alpha = e.alpha * fade), Offset(w / 2, w / 2), Size(size.width - w, size.height - w), CornerRadius((size.height - w) / 2), Stroke(w))
            }
            .then(if (touch) Modifier else switch)
            .padding(inset),
    ) {
        Box(
            Modifier
                .size(thumbSize)
                .graphicsLayer {
                    translationX = thumbSize.toPx() * slide.value
                    scaleX = stretch.value
                    transformOrigin = TransformOrigin(slide.value, 0.5f)
                }
                .drawBehind { drawCircle(thumb.value) },
        )
    }
    if (RecomposeProbe.enabled) SideEffect { RecomposeProbe.note("Toggle") }
}

/**
 * A level from [range]. The thumb goes under the finger the moment it is pressed and follows the pointer's exact
 * position while it drags (see [Scrub]); the step it is nearest to is what is shown through [onPreview] and sent.
 * Without [live] the step is sent once, on release, through [onCommit]; arrow keys step it. With [live] the value is passed to
 * [onCommit] on every change of step while dragging (the caller sends the latest and skips the rest, see LatestWinsSender),
 * the thumb stays on the dragged step after release while [holdWhile] says a write is still on its way, and then glides to
 * [value], the headphones' own figure. Ranges that cross zero fill from zero.
 *
 * The thumb's place is read only while drawing, so a drag moves it every frame without composing this again.
 */
@Composable
fun LevelSlider(
    value: Int,
    range: IntRange,
    onCommit: (Int) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onPreview: (Int) -> Unit = {},
    live: Boolean = false,
    holdWhile: Boolean = false,
    /** Show a small chip with the figure above the thumb while it is pressed (Volume, Noise cancelling). */
    chip: Boolean = false,
) {
    val c = Ruru.colors
    val reduceMotion = LocalReduceMotion.current
    val scope = rememberCoroutineScope()
    val steps = (range.last - range.first).coerceAtLeast(1)
    fun fractionOf(v: Int) = ((v - range.first).toFloat() / steps).coerceIn(0f, 1f)
    fun stepAt(f: Float) = range.first + (f * steps).roundToInt()
    val scrub = remember { Scrub(fractionOf(value)) }
    // Read only by the semantics, not by composition: the step under the finger while dragging.
    val dragging = remember { mutableStateOf<Int?>(null) }
    // The number chip: faded in fast while a finger or the pointer holds the thumb, out over 160 ms; it keeps the last step while it fades.
    val chipAlpha = remember { Animatable(0f) }
    val chipStep = remember { mutableIntStateOf(value) }
    // Started from the gesture, not from a state read: a new press or a let go takes over from wherever the fade is.
    fun showChip(on: Boolean) {
        if (!chip) return
        scope.launch {
            val spec = if (reduceMotion) tween<Float>(Motion.REDUCED_FADE_MS) else tween(if (on) Motion.FAST_MS else CHIP_OUT_MS, easing = Motion.EaseOut)
            chipAlpha.animateTo(if (on) 1f else 0f, spec)
        }
    }
    val chipMeasurer = rememberTextMeasurer()
    val chipStyle = Ruru.type.mono
    var held by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(held, holdWhile) {
        if (held != null) {
            // Writes done: one beat for the headphones' own figure to reach the screen, then show it. A write that never ends is not waited for.
            delay(if (holdWhile) HOLD_LIMIT_MS else HOLD_SETTLE_MS)
            held = null
        }
    }
    // Whatever is not the person's own hand moving the thumb (the headphones' figure, a key, the held step settling) glides it there.
    val goal = held ?: value
    LaunchedEffect(goal, range, reduceMotion, enabled) { scrub.glide(scope, fractionOf(goal), reduceMotion, Scrub.GLIDE_STIFFNESS) }
    // The callbacks the gesture uses are the newest ones, whenever the drag began.
    scrub.onGrab = { f ->
        val s = stepAt(f)
        scrub.startMark = held ?: value
        scrub.mark = s
        dragging.value = s
        chipStep.intValue = s
        UserInput.dragging = true
        showChip(true)
        onPreview(s)
        if (live) onCommit(s)
    }
    scrub.onMove = { f ->
        val s = stepAt(f)
        if (s != scrub.mark) {
            scrub.mark = s
            dragging.value = s
            chipStep.intValue = s
            onPreview(s)
            if (live) onCommit(s)
        }
    }
    scrub.onRelease = { f ->
        val s = stepAt(f)
        if (s != scrub.mark) onPreview(s)
        if (!live || s != scrub.mark) onCommit(s)
        scrub.mark = s
        dragging.value = null
        UserInput.dragging = false
        showChip(false)
        held = s
        scrub.glide(scope, fractionOf(s), reduceMotion)
    }
    scrub.onAbort = {
        // Let go without choosing (a page scroll took the touch): back to where it was.
        val s = scrub.startMark
        if (s != Int.MIN_VALUE) {
            if (s != scrub.mark) { onPreview(s); if (live) onCommit(s) }
            held = s
            scrub.glide(scope, fractionOf(s), reduceMotion)
        }
        dragging.value = null
        UserInput.dragging = false
        showChip(false)
    }
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    // In a flat pane section the thumb is a plain 12dp disc on a hairline track, with no ring and no tick at zero.
    val flat = LocalPanelStyle.current == PanelStyle.Section
    val thumbRadius = with(LocalDensity.current) { (if (flat) 6.dp else 7.dp).toPx() }
    val active = if (enabled) c.ink else if (flat) c.ink3 else c.ink4
    val inactive = if (flat) c.line else c.ink4.copy(alpha = c.ink4.alpha * 0.6f)
    val ring = c.bough
    val focusColour = c.ink2
    val tick = c.ink3
    fun step(delta: Int) { UserInput.pressed(); onCommit((value + delta).coerceIn(range)) }
    // A plain Box, not BoxWithConstraints: the wide layout asks panels for their intrinsic height to
    // make neighbours equally tall, which a sub-composing layout can't answer. The drag reads its own width.
    Box(
        modifier
            .fillMaxWidth()
            .height(28.dp)
            .semantics {
                contentDescription = label
                val shown = dragging.value ?: held ?: value
                stateDescription = shown.toString() // read out as the number shown, not a percentage
                progressBarRangeInfo = ProgressBarRangeInfo(shown.toFloat(), range.first.toFloat()..range.last.toFloat(), steps - 1)
                if (enabled) setProgress { target -> onCommit(target.roundToInt().coerceIn(range)); true } else disabled()
            }
            .focusable(enabled, interaction)
            .onKeyEvent { e ->
                if (!enabled || e.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (e.key) {
                    Key.DirectionLeft, Key.DirectionDown -> { step(-1); true }
                    Key.DirectionRight, Key.DirectionUp -> { step(1); true }
                    else -> false
                }
            },
    ) {
        Canvas(
            Modifier
                .fillMaxSize()
                .scrubInput(scrub, scope, enabled, vertical = false, inset = thumbRadius, label = label),
        ) {
            val y = size.height / 2f
            val start = thumbRadius
            val end = size.width - thumbRadius
            val track = 2.dp.toPx()
            // The only read of the thumb's place: this draw lambda, so a drag redraws and nothing else.
            val x = start + (end - start) * scrub.fraction.floatValue
            val bipolar = range.first < 0 && range.last > 0
            val zero = if (bipolar) start + (end - start) * (0 - range.first) / steps else start
            drawRoundRect(inactive, Offset(start, y - track / 2), Size(end - start, track), CornerRadius(track / 2))
            drawRoundRect(active, Offset(min(zero, x), y - track / 2), Size(abs(x - zero), track), CornerRadius(track / 2))
            if (bipolar && !flat) drawRect(tick, Offset(zero - 0.5.dp.toPx(), y - 5.dp.toPx()), Size(1.dp.toPx(), 10.dp.toPx()))
            if (!flat) drawCircle(ring, thumbRadius + 2.dp.toPx(), Offset(x, y))
            drawCircle(active, thumbRadius, Offset(x, y))
            if (focused) drawCircle(focusColour, thumbRadius + 4.dp.toPx(), Offset(x, y), style = Stroke(1.5.dp.toPx()))
            val a = chipAlpha.value
            if (chip && a > 0.01f) {
                // The chip: the live figure in mono on an ink block, above the thumb, kept inside the track's width.
                val layout = chipMeasurer.measure(chipStep.intValue.toString(), chipStyle)
                val padX = 7.dp.toPx()
                val w = layout.size.width + 2 * padX
                val h = 20.dp.toPx()
                val left = (x - w / 2f).coerceIn(0f, (size.width - w).coerceAtLeast(0f))
                val top = y - thumbRadius - 6.dp.toPx() - h
                drawRoundRect(c.ink.copy(alpha = a), Offset(left, top), Size(w, h), CornerRadius(6.dp.toPx()))
                drawText(layout, c.night.copy(alpha = a), Offset(left + padX, top + (h - layout.size.height) / 2f))
            }
        }
    }
    if (RecomposeProbe.enabled) SideEffect { RecomposeProbe.count++; RecomposeProbe.note("LevelSlider") }
}

/**
 * Counts how often [LevelSlider] (in [count]) and the other animated controls (by name, in [named]) are composed again, for the tests that a drag, a flip
 * or a press does not do it on every frame (the smoothness rule: animated values are read while drawing, not while composing). Off in the app.
 */
internal object RecomposeProbe {
    @Volatile
    var enabled = false

    @Volatile
    var count = 0

    val named = HashMap<String, Int>()

    /** Called from a `SideEffect` in the control, so it runs once for every composition of it. */
    fun note(name: String) {
        named[name] = (named[name] ?: 0) + 1
    }
}

/** How long the number chip takes to fade out after the thumb is let go. */
internal const val CHIP_OUT_MS = 160

private const val HOLD_SETTLE_MS = 150L
private const val HOLD_LIMIT_MS = 3_000L

/** How long the selected block of a [Segmented] takes to glide to its new place, with the labels cross-fading as it goes. */
internal const val SEGMENT_GLIDE_MS = 240

/** Two to five choices side by side; the selected one sits on a raised block that glides. */
@Composable
fun <T> Segmented(options: List<Pair<T, String>>, selected: T?, onSelect: (T) -> Unit, label: String, enabled: Boolean = true) {
    val c = Ruru.colors
    val index = options.indexOfFirst { it.first == selected }
    // In a flat pane section the control is only as wide as its words, with small corners, as in the Cursor-style mock-up.
    val flat = LocalPanelStyle.current == PanelStyle.Section
    val outer = if (flat) RoundedCornerShape(6.dp) else if (LocalDesk.current) RoundedCornerShape(11.dp) else Shapes.Pill
    val inner = if (flat) RoundedCornerShape(4.dp) else if (LocalDesk.current) Shapes.Button else Shapes.Pill
    Box(
        Modifier
            .then(if (flat) Modifier.width(IntrinsicSize.Max) else Modifier.fillMaxWidth())
            .height(if (flat) 28.dp else 32.dp)
            .clip(outer)
            .background(c.night)
            .border(1.dp, c.line, outer)
            .padding(if (flat) 2.dp else 3.dp)
            .selectableGroup()
            .semantics { contentDescription = label },
    ) {
        // Each place is as wide as its word needs (with the same room on both sides), so a long word in another language has room and a short one does not
        // waste it. The raised block is drawn in the draw step between those places, so nothing is composed or measured while it glides.
        val reduce = LocalReduceMotion.current
        val measurer = rememberTextMeasurer()
        val textStyle = (if (flat) Ruru.type.small else Ruru.type.body).copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Medium)
        val room = with(LocalDensity.current) { (if (flat) 12.dp else 8.dp).toPx() * 2 }
        val widths = options.map { (_, text) -> measurer.measure(text, textStyle).size.width + room }
        val total = widths.sum().coerceAtLeast(1f)
        val starts = FloatArray(options.size).also { var at = 0f; widths.forEachIndexed { i, w -> it[i] = at / total; at += w } }
        val ends = FloatArray(options.size) { starts[it] + widths[it] / total }
        val slot = animateFloatAsState(index.coerceAtLeast(0).toFloat(), tween(SEGMENT_GLIDE_MS, easing = Motion.EaseOut))
        // Reduced motion: the block does not travel. The new place fades in while the old one fades out (at most Motion.REDUCED_FADE_MS).
        val swap = remember { BlockSwap(index) }
        val swapFade = remember { Animatable(1f) }
        if (reduce) {
            LaunchedEffect(index) {
                if (swap.to != index) {
                    swap.from = swap.to
                    swap.to = index
                    swapFade.snapTo(0f)
                    swapFade.animateTo(1f, tween(Motion.REDUCED_FADE_MS))
                }
            }
        }
        val fill = c.bark
        val edge = c.line
        val desk = LocalDesk.current
        Box(
            Modifier.fillMaxSize().drawBehind {
                val corner = CornerRadius(if (flat) 4.dp.toPx() else if (desk) 8.dp.toPx() else size.height / 2f)
                fun block(left: Float, right: Float, alpha: Float) {
                    if (alpha <= 0f) return
                    drawRoundRect(fill.copy(alpha = fill.alpha * alpha), Offset(left, 0f), Size(right - left, size.height), corner)
                    if (!flat) drawRoundRect(edge.copy(alpha = edge.alpha * alpha), Offset(left + 0.5f, 0.5f), Size(right - left - 1f, size.height - 1f), corner, Stroke(1.dp.toPx()))
                }
                val n = options.size
                if (reduce) {
                    val a = swapFade.value
                    if (swap.from != swap.to && swap.from in 0 until n) block(starts[swap.from] * size.width, ends[swap.from] * size.width, 1f - a)
                    if (swap.to in 0 until n) block(starts[swap.to] * size.width, ends[swap.to] * size.width, a)
                } else if (index >= 0) {
                    val at = slot.value.coerceIn(0f, (n - 1).toFloat())
                    val i0 = at.toInt().coerceAtMost(n - 1)
                    val i1 = (i0 + 1).coerceAtMost(n - 1)
                    val f = at - i0
                    val left = (starts[i0] + (starts[i1] - starts[i0]) * f) * size.width
                    val right = (ends[i0] + (ends[i1] - ends[i0]) * f) * size.width
                    block(left, right, 1f)
                }
            },
        )
        Row(Modifier.fillMaxSize()) {
            options.forEachIndexed { i, (value, text) ->
                val isSelected = i == index
                val interaction = remember { MutableInteractionSource() }
                Box(
                    Modifier
                        .weight(widths[i])
                        .fillMaxHeight()
                        .focusRing(interaction, inner)
                        .selectable(isSelected, enabled = enabled, role = Role.RadioButton, interactionSource = interaction, indication = null) { onSelect(value) },
                    contentAlignment = Alignment.Center,
                ) {
                    val style = if (flat) Ruru.type.small else Ruru.type.body
                    // The label's colour cross-fades with the block gliding under it; it is read while drawing, so the fade composes nothing.
                    val target = if (!enabled) c.ink4 else if (isSelected) c.ink else if (flat) c.ink3 else c.ink2
                    val shade = animateColorAsState(target, if (reduce) tween(Motion.REDUCED_FADE_MS) else tween(SEGMENT_GLIDE_MS, easing = Motion.EaseOut))
                    BasicText(
                        text,
                        modifier = if (flat) Modifier.shrinkingPadding(12.dp) else Modifier,
                        style = if (isSelected) style.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Medium) else style,
                        maxLines = 1,
                        color = { shade.value },
                    )
                }
            }
        }
    }
    if (RecomposeProbe.enabled) SideEffect { RecomposeProbe.note("Segmented") }
}

/** Which option the raised block was on and is on now, for the reduced-motion cross-fade of a [Segmented]. */
private class BlockSwap(var to: Int) { var from: Int = to }

/**
 * Horizontal padding of up to [max] on both sides that gives way, down to nothing, when the slot is too narrow for the text and its padding,
 * so a word in another language is not cut while there is padding left to give up. It answers the intrinsic sizes with the full padding.
 */
internal fun Modifier.shrinkingPadding(max: Dp): Modifier = layout { measurable, constraints ->
    val maxPad = max.roundToPx()
    val natural = measurable.maxIntrinsicWidth(Int.MAX_VALUE)
    val pad = if (constraints.hasBoundedWidth) ((constraints.maxWidth - natural) / 2).coerceIn(0, maxPad) else maxPad
    val room = if (constraints.hasBoundedWidth) (constraints.maxWidth - 2 * pad).coerceAtLeast(0) else constraints.maxWidth
    val placeable = measurable.measure(constraints.copy(minWidth = 0, maxWidth = room))
    layout(placeable.width + 2 * pad, placeable.height) { placeable.place(pad, 0) }
}

/** A setting with several choices: shows the current one, opens a list in place. */
@Composable
fun <T> ChoiceRow(
    label: String,
    options: List<Pair<T, String>>,
    selected: T?,
    onSelect: (T) -> Unit,
    hint: String? = null,
    enabled: Boolean = true,
) {
    val c = Ruru.colors
    var open by remember { mutableStateOf(false) }
    val turn = animateFloatAsState(if (open) 180f else 0f, moveSpec())
    val interaction = remember { MutableInteractionSource() }
    val current = options.firstOrNull { it.first == selected }?.second ?: stringResource(Res.string.choice_not_set)
    Column(Modifier.fillMaxWidth().animateContentSize(moveSpec())) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = if (LocalDesk.current) 40.dp else 48.dp)
                .focusRing(interaction, Shapes.Row)
                .clip(Shapes.Row)
                .clickable(enabled = enabled, role = Role.Button, interactionSource = interaction, indication = null) { open = !open }
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Txt(label, Ruru.type.body, if (!enabled) c.ink3 else if (LocalPanelStyle.current == PanelStyle.Section) c.ink2 else c.ink)
                if (hint != null) Txt(hint, Ruru.type.small, c.ink3, Modifier.widthIn(max = HintMaxWidth))
            }
            Txt(current, Ruru.type.body, c.ink2, maxLines = 1)
            Spacer(Modifier.width(8.dp))
            val chevron = c.ink3
            Canvas(Modifier.size(12.dp).graphicsLayer { rotationZ = turn.value }) {
                val p = Path().apply {
                    moveTo(size.width * 0.2f, size.height * 0.38f)
                    lineTo(size.width * 0.5f, size.height * 0.66f)
                    lineTo(size.width * 0.8f, size.height * 0.38f)
                }
                drawPath(p, chevron, style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round))
            }
        }
        if (open) {
            Column(Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 4.dp).selectableGroup()) {
                options.forEach { (value, text) ->
                    val isSelected = value == selected
                    val rowInteraction = remember { MutableInteractionSource() }
                    val hovered by rowInteraction.collectIsHoveredAsState()
                    val pressed by rowInteraction.collectIsPressedAsState()
                    val tint = animateColorAsState(if (isSelected || hovered || pressed) c.bark else Color.Transparent, hoverSpec())
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(36.dp)
                            .pressSpring(rowInteraction, enabled, ROW_PRESS_SCALE)
                            .focusRing(rowInteraction, Shapes.Row)
                            .clip(Shapes.Row)
                            .fillBehind(tint)
                            .selectable(isSelected, enabled = enabled, role = Role.RadioButton, interactionSource = rowInteraction, indication = null) {
                                onSelect(value)
                                open = false
                            }
                            .hoverable(rowInteraction)
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Txt(text, if (isSelected) Ruru.type.bodyMedium else Ruru.type.body, if (isSelected) c.ink else c.ink2, Modifier.weight(1f), maxLines = 1)
                        if (isSelected) {
                            val tickColour = c.ink
                            Canvas(Modifier.size(12.dp)) {
                                val p = Path().apply {
                                    moveTo(size.width * 0.15f, size.height * 0.52f)
                                    lineTo(size.width * 0.42f, size.height * 0.78f)
                                    lineTo(size.width * 0.88f, size.height * 0.25f)
                                }
                                drawPath(p, tickColour, style = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun QuietButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    danger: Boolean = false,
    /** A small icon before the text, drawn in the text's colour. */
    leading: (@Composable (Color) -> Unit)? = null,
    /** The 26dp pill for tight places (a panel's title row, a list row's end). */
    small: Boolean = false,
    /** Holding the button for 0.6 s runs this directly, with a ring filling round the button; the click still does what [onClick] says (keyboard and screen readers too). */
    onHold: (() -> Unit)? = null,
) {
    val c = Ruru.colors
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val pressed by interaction.collectIsPressedAsState()
    val hold = rememberHold()
    // In a flat pane section the button is the outlined one of the Sound page: no fill, a 1px line, 6dp corners, small ink-3 text that turns ink on hover.
    val flat = LocalPanelStyle.current == PanelStyle.Section
    val shape = if (flat) RoundedCornerShape(6.dp) else if (LocalDesk.current) Shapes.Button else Shapes.Pill
    val tinted = c.ink.copy(alpha = 0.06f).compositeOver(c.bark)
    val bg = animateColorAsState(
        if (flat) (if ((hovered || pressed) && enabled) c.hover else Color.Transparent) else if ((hovered || pressed) && enabled) tinted else c.bark,
        hoverSpec(),
    )
    val click = Modifier.clickable(enabled = enabled, role = Role.Button, interactionSource = interaction, indication = null, onClick = onClick)
    // On a phone the tappable area is at least 48 dp each way (as PrimaryButton's touchTarget), while the pill is drawn at its own size.
    val touchTarget = !LocalDesk.current
    Box(
        modifier
            .holdGesture(hold, enabled = enabled && onHold != null) { onHold?.invoke() }
            .then(if (touchTarget) click.minTouch() else Modifier)
            .pressSpring(interaction, enabled)
            .heightIn(min = if (flat) (if (small) 24.dp else 28.dp) else if (small) 26.dp else 32.dp)
            .focusRing(interaction, shape)
            .clip(shape)
            .fillBehind(bg)
            .border(1.dp, if (danger) c.alarm.copy(alpha = 0.6f) else c.line, shape)
            .holdRing(hold, if (danger) c.alarm else c.ink, if (flat) 6.dp else 16.dp)
            .then(if (touchTarget) Modifier else click)
            .hoverable(interaction)
            .padding(horizontal = if (flat) (if (small) 8.dp else 12.dp) else if (small) 10.dp else 14.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        val ink = if (!enabled) (if (flat && LocalDesk.current) c.ink4 else c.ink3) else if (danger) c.alarm else if (flat) (if (hovered) c.ink else if (small) c.ink3 else c.ink2) else c.ink
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (leading != null) {
                leading(ink)
                Spacer(Modifier.width(6.dp))
            }
            val style = when {
                flat -> Ruru.type.small
                small -> Ruru.type.bodyMedium.copy(fontSize = 12.sp, lineHeight = 16.sp)
                else -> Ruru.type.bodyMedium
            }
            Txt(text, style, ink, maxLines = 1)
        }
    }
    if (RecomposeProbe.enabled) SideEffect { RecomposeProbe.note("QuietButton") }
}

/** The one button on a card that the person is expected to press: ink fill, night text. */
@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, touchTarget: Boolean = false, small: Boolean = false) {
    val c = Ruru.colors
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val pressed by interaction.collectIsPressedAsState()
    val shape = if (LocalPanelStyle.current == PanelStyle.Section) RoundedCornerShape(6.dp) else if (LocalDesk.current) Shapes.Button else Shapes.Pill
    val fill = animateColorAsState(
        if (!enabled) c.ink4 else if (pressed) c.ink.copy(alpha = 0.78f) else if (hovered) c.ink.copy(alpha = 0.88f) else c.ink,
        hoverSpec(),
    )
    val click = Modifier.clickable(enabled = enabled, role = Role.Button, interactionSource = interaction, indication = null, onClick = onClick)
    Box(
        // [touchTarget] (a phone): the tappable area is at least 48 dp each way, while the button is drawn as before.
        modifier
            .then(if (touchTarget) click.minTouch() else Modifier)
            .pressSpring(interaction, enabled)
            .heightIn(min = if (small) 26.dp else 32.dp)
            .focusRing(interaction, shape)
            .clip(shape)
            .fillBehind(fill)
            .then(if (touchTarget) Modifier else click)
            .hoverable(interaction)
            .padding(horizontal = if (small) 10.dp else 16.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Txt(text, if (small) Ruru.type.bodyMedium.copy(fontSize = 12.sp, lineHeight = 16.sp) else Ruru.type.bodyMedium, c.night, maxLines = 1)
    }
}

@Composable
fun ButtonRow(content: @Composable () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { content() }
}

/** The label column of a [ControlRow] in a narrow pane. */
internal val ControlLabelWidth = 150.dp

/** The label column of a [ControlRow] once its pane is wider than [WidePaneFrom]. */
internal val ControlLabelWidthWide = 180.dp

/** A pane wider than this gives the label column [ControlLabelWidthWide]. */
internal val WidePaneFrom = 640.dp

/** The width of the label column of a [ControlRow] in a pane that is [paneWidth] wide (zero when the pane did not say). */
internal fun controlLabelWidth(paneWidth: Dp): Dp = when {
    paneWidth > WidePaneFrom -> ControlLabelWidthWide
    paneWidth > 0.dp && paneWidth < NarrowPaneUnder -> ControlLabelWidthNarrow
    else -> ControlLabelWidth
}

/** A pane narrower than this (a phone) gives the label column [ControlLabelWidthNarrow], so the slider keeps its room. */
internal val NarrowPaneUnder = 480.dp

internal val ControlLabelWidthNarrow = 104.dp

/** The width of the pane the rows are in, so a [ControlRow] knows how much room its label column gets. A page's frame provides it. */
internal val LocalPaneWidth = compositionLocalOf { 0.dp }

/** The figure slot of a [ControlRow]: wide enough for "22 of 31" in mono, so every slider ends at the same place (it grows for a wider wording). */
internal val ControlFigureWidth = 64.dp

/** Where a [ControlRow] puts its label: in a column of this width beside the control, or on a line of its own above it. */
internal sealed interface LabelLayout {
    data class Beside(val width: Dp) : LabelLayout
    data object Above : LabelLayout
}

/** The room a slider must keep beside a label. */
internal val ControlMinWidth = 120.dp

/** The end padding of the label column. */
private val LabelGap = 8.dp

/**
 * Decides where a label goes so that no word is ever cut in the middle. The column is the one [controlLabelWidth] gives; if the label's [longestWord]
 * does not fit it, the column grows to the word as long as the control keeps [ControlMinWidth] (and the figure's room, if there is one) in a [pane]
 * with [side] padding on both sides; if it would not, the label takes a line above the control. A pane that did not say its width leaves the column alone.
 */
internal fun labelLayout(longestWord: Dp, pane: Dp, side: Dp, hasFigure: Boolean): LabelLayout {
    val base = controlLabelWidth(pane)
    val need = longestWord + LabelGap
    if (need <= base || pane <= 0.dp) return LabelLayout.Beside(base)
    val figure = if (hasFigure) 66.dp else 0.dp
    val room = pane - side * 2 - figure - ControlMinWidth
    return if (need <= room) LabelLayout.Beside(need) else LabelLayout.Above
}

/**
 * One row of a flat pane section (the wide Sound page): the [label] in ink-2 in a 150dp column (180dp in a pane wider than 640dp, 104dp under 480dp), then the control, at least 34dp high.
 * The label may take two lines before it is cut, and the row grows with it; a word is never broken (see [labelLayout]).
 * With a [figure] the control fills the middle (a slider) and the figure sits in a 56dp slot at the end, in mono, end-aligned.
 * Without one (a switch, a segmented control) the control sits at the end and takes the figure's room too.
 */
@Composable
internal fun ControlRow(
    label: String,
    modifier: Modifier = Modifier,
    figure: (@Composable () -> Unit)? = null,
    control: @Composable () -> Unit,
) {
    val c = Ruru.colors
    val desk = LocalDesk.current
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val style = Ruru.type.body
    val pane = LocalPaneWidth.current
    val layout = remember(label, style, pane, figure == null, desk, density) {
        val longest = label.split(' ', '\u00A0', '\n').maxOfOrNull { measurer.measure(it, style, maxLines = 1, softWrap = false).size.width } ?: 0
        labelLayout(with(density) { longest.toDp() }, pane, if (desk) 20.dp else 16.dp, figure != null)
    }
    val rowMin = if (desk) 34.dp else 48.dp
    val figureSlot: @Composable () -> Unit = {
        if (figure != null) {
            Box(Modifier.padding(start = if (desk) 14.dp else 10.dp).widthIn(min = if (desk) ControlFigureWidth else 56.dp), contentAlignment = Alignment.CenterEnd) { figure() }
        }
    }
    when (layout) {
        is LabelLayout.Beside -> Row(modifier.fillMaxWidth().heightIn(min = rowMin), verticalAlignment = Alignment.CenterVertically) {
            Txt(label, style, c.ink2, Modifier.width(layout.width).padding(end = LabelGap, top = 3.dp, bottom = 3.dp), maxLines = 2)
            Box(Modifier.weight(1f), contentAlignment = if (figure == null) Alignment.CenterEnd else Alignment.CenterStart) { control() }
            figureSlot()
        }
        LabelLayout.Above -> Column(modifier.fillMaxWidth().padding(top = 6.dp)) {
            Txt(label, style, c.ink2, Modifier.fillMaxWidth(), maxLines = 2)
            Row(Modifier.fillMaxWidth().heightIn(min = rowMin - 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f), contentAlignment = if (figure == null) Alignment.CenterEnd else Alignment.CenterStart) { control() }
                figureSlot()
            }
        }
    }
}

/** A figure for a [ControlRow]: mono 12.5sp in ink-2, end-aligned. */
@Composable
internal fun ControlFigure(text: String) {
    RollingFigure(text, Ruru.type.mono, Ruru.colors.ink2)
}
