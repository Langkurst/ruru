package io.github.langkurst.ruru.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.selection.selectable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.layout
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.floor

/** What a list row's status glyph says: nothing chosen, chosen, a change on its way, or done. */
enum class Glyph { Idle, Active, Pending, Done }

/**
 * The 14dp glyph at the start of a list row (docs/DESIGN.md, "Status glyphs and rows"). Idle is an empty ring, Active a filled
 * eye-yellow dot with a soft halo (it scales from 0.6 to 1 in 200 ms when it becomes active), Pending the [Spinner], Done a ring with a tick.
 * Everything that moves is read in the draw step only.
 */
@Composable
fun StatusGlyph(glyph: Glyph, modifier: Modifier = Modifier) {
    val c = Ruru.colors
    val reduce = LocalReduceMotion.current
    // 1 = full size. A glyph that turns Active (it was something else a moment ago) grows from 0.6; one that starts Active just is.
    // The change is noticed during composition, so the very first Active frame is already drawn at 0.6 (no one-frame pop at full size).
    val scale = remember { mutableFloatStateOf(1f) }
    val seen = remember { arrayOf(glyph) }
    if (glyph == Glyph.Active && seen[0] != Glyph.Active && !reduce) scale.floatValue = 0.6f
    seen[0] = glyph
    LaunchedEffect(glyph) {
        if (glyph == Glyph.Active && scale.floatValue < 1f) {
            animate(scale.floatValue, 1f, animationSpec = tween(Motion.BASE_MS, easing = Motion.EaseOut)) { v, _ -> scale.floatValue = v }
        }
    }
    Box(modifier.size(14.dp), contentAlignment = Alignment.Center) {
        when (glyph) {
            Glyph.Idle -> {
                val ring = c.ink4
                Canvas(Modifier.size(14.dp)) {
                    val w = 1.5.dp.toPx()
                    drawCircle(ring, radius = (size.minDimension - w) / 2f, style = Stroke(w))
                }
            }
            Glyph.Active -> ActiveDot(scale)
            Glyph.Pending -> Spinner()
            Glyph.Done -> {
                val ring = c.ink3
                val tick = c.ink2
                Canvas(Modifier.size(14.dp)) {
                    val w = 1.5.dp.toPx()
                    drawCircle(ring, radius = (size.minDimension - w) / 2f, style = Stroke(w))
                    val p = Path().apply {
                        moveTo(size.width * 0.29f, size.height * 0.52f)
                        lineTo(size.width * 0.44f, size.height * 0.67f)
                        lineTo(size.width * 0.72f, size.height * 0.36f)
                    }
                    drawPath(p, tick, style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round))
                }
            }
        }
    }
}

/** The active dot at [scale] of its size, read only while drawing. */
@Composable
private fun ActiveDot(scale: State<Float>) {
    val dot = Ruru.colors.eye
    Canvas(Modifier.size(14.dp)) {
        val s = scale.value
        val centre = Offset(size.width / 2f, size.height / 2f)
        drawCircle(dot.copy(alpha = 0.22f), radius = (5.dp.toPx() + 3.dp.toPx()) * s, center = centre)
        drawCircle(dot, radius = 5.dp.toPx() * s, center = centre)
    }
}
/**
 * Eight 2 x 4dp bars round the centre, from 15% to 100% opacity, one full turn a second in eight steps. The turn is read only in the draw lambda.
 * With reduced motion the same bars stand still.
 */
@Composable
fun Spinner(modifier: Modifier = Modifier, size: Dp = 14.dp, colour: Color = Ruru.colors.ink) {
    val reduce = LocalReduceMotion.current
    val turn = if (reduce) null else rememberInfiniteTransition(label = "spinner").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1000, easing = LinearEasing), RepeatMode.Restart),
        label = "turn",
    )
    Canvas(modifier.size(size)) {
        val head = if (turn == null) 0 else floor(turn.value * BARS).toInt().coerceIn(0, BARS - 1)
        val k = this.size.minDimension / 14.dp.toPx()
        val w = 2.dp.toPx() * k
        val h = 4.dp.toPx() * k
        val centre = Offset(this.size.width / 2f, this.size.height / 2f)
        val outer = this.size.minDimension / 2f
        for (i in 0 until BARS) {
            val behind = (head - i + BARS) % BARS
            val alpha = 1f - 0.85f * behind / (BARS - 1)
            rotate(degrees = 360f / BARS * i, pivot = centre) {
                drawRoundRect(colour.copy(alpha = colour.alpha * alpha), Offset(centre.x - w / 2f, centre.y - outer), Size(w, h), CornerRadius(w / 2f))
            }
        }
    }
}

private const val BARS = 8

/**
 * Waiting text: a soft band of ink, 40% of the width and fading at both edges, sweeps left to right over the content once every 1.6 s
 * (docs/DESIGN.md, "Shimmer"). The band is drawn in the draw step over the content only ([BlendMode.SrcAtop] in an offscreen layer), so the caller draws
 * the text in ink-3. Not active, or with reduced motion: nothing changes.
 */
fun Modifier.shimmer(active: Boolean): Modifier = if (!active) this else composed {
    if (LocalReduceMotion.current) return@composed Modifier
    val ink = Ruru.colors.ink
    val sweep = rememberInfiniteTransition(label = "shimmer").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(SHIMMER_MS, easing = LinearEasing), RepeatMode.Restart),
        label = "sweep",
    )
    Modifier
        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            val band = size.width * 0.4f
            val x = -band + (size.width + band) * sweep.value
            drawRect(
                Brush.horizontalGradient(listOf(ink.copy(alpha = 0f), ink, ink.copy(alpha = 0f)), startX = x, endX = x + band),
                blendMode = BlendMode.SrcAtop,
            )
        }
}

private const val SHIMMER_MS = 1600

/** A small uppercase label above a group of rows, with an optional count in mono: "CONNECTED 2". */
@Composable
fun GroupLabel(text: String, count: Int? = null, modifier: Modifier = Modifier) {
    val c = Ruru.colors
    Row(modifier.semantics(mergeDescendants = true) { heading() }) {
        Txt(text.uppercase(), Ruru.type.group, c.ink3, Modifier.alignByBaseline())
        if (count != null) {
            Spacer(Modifier.width(6.dp))
            Txt(count.toString(), Ruru.type.monoSmall, c.ink3, Modifier.alignByBaseline())
        }
    }
}

/**
 * The one list row of the app (listening modes, devices, shared profiles, sleep sounds): a [glyph], the [title] in ink, an optional [subtitle] in ink-3
 * (shimmering while [waiting]), and an [end] slot. The selected row sits on bark; hover and press use the hover tint. With [onClick] the row is a button, or
 * a radio button / tab when [role] says so; without it, it is only text. Title, subtitle and state are read as one item.
 */
@Composable
fun ListRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    glyph: Glyph? = null,
    selected: Boolean = false,
    waiting: Boolean = false,
    role: Role = Role.Button,
    onClick: (() -> Unit)? = null,
    /** The row of a Cursor-style list pane: the glyph and the end slot sit level with the first line, and the title is always Medium. */
    flat: Boolean = false,
    end: (@Composable () -> Unit)? = null,
) {
    val c = Ruru.colors
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val pressed by interaction.collectIsPressedAsState()
    val live = onClick != null
    val fill = animateColorAsState(
        if (selected) c.bark else if (live && (hovered || pressed)) c.hover else Color.Transparent,
        hoverSpec(),
    )
    val choice = role == Role.RadioButton || role == Role.Tab
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = if (subtitle != null || (flat && end != null)) 48.dp else 40.dp)
            .pressSpring(interaction, live, ROW_PRESS_SCALE)
            .focusRing(interaction, Shapes.Row)
            .clip(Shapes.Row)
            .fillBehind(fill)
            .then(
                when {
                    onClick == null -> Modifier
                    choice -> Modifier.selectable(selected, role = role, interactionSource = interaction, indication = null, onClick = onClick)
                    else -> Modifier.clickable(role = role, interactionSource = interaction, indication = null, onClick = onClick)
                },
            )
            .hoverable(interaction)
            .semantics(mergeDescendants = true) { if (selected) this.selected = true }
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = if (flat) Alignment.Top else Alignment.CenterVertically,
    ) {
        // The glyph and the words are centred in the row (a tall end slot, the 48dp star of a phone, makes the row taller than the words: the extra
        // room is split above and below, so the highlight of a selected row has the same room round its text).
        Row(Modifier.weight(1f).align(Alignment.CenterVertically), verticalAlignment = if (flat) Alignment.Top else Alignment.CenterVertically) {
            if (glyph != null) {
                // 20dp is the first line's height: the 14dp glyph is centred on it.
                StatusGlyph(glyph, if (flat) Modifier.padding(top = 3.dp) else Modifier)
                Spacer(Modifier.width(10.dp))
            }
            Column(Modifier.weight(1f)) {
                Txt(title, if (selected || flat) Ruru.type.bodyMedium else Ruru.type.body, c.ink, maxLines = 1)
                if (subtitle != null) Txt(subtitle, Ruru.type.small, c.ink3, Modifier.shimmer(waiting), maxLines = 1)
            }
        }
        if (end != null) {
            Spacer(Modifier.width(8.dp))
            // Flat: the slot keeps its own size, so a 32dp star is a real 32dp target (a parent that is 20dp tall would cut the hit area to 20dp).
            // It is lifted 6dp to sit level with the first line; the row is at least 48dp, so the star always fits inside it.
            if (flat) Box(Modifier.offset(y = (-6).dp)) { end() } else end()
        }
    }
}

/**
 * Lets a row reach [by] past each side of the space it is given, so its fill (the hover and selected tint) is wider than its text column: the text lines
 * up with the section's heading and the tint reaches into the section's side padding.
 */
fun Modifier.bleed(by: Dp): Modifier = layout { measurable, constraints ->
    val extra = by.roundToPx()
    val wide = if (constraints.hasBoundedWidth) constraints.copy(minWidth = constraints.maxWidth + 2 * extra, maxWidth = constraints.maxWidth + 2 * extra) else constraints
    val placeable = measurable.measure(wide)
    val width = if (constraints.hasBoundedWidth) constraints.maxWidth else placeable.width
    layout(width, placeable.height) { placeable.place(-extra, 0) }
}

/**
 * A page's panels rise 6dp and fade in, [index] * 40 ms apart, 250 ms each, once, when they first appear (docs/DESIGN.md, "Lists stream in").
 * Moves in a graphics layer only. With reduced motion, or a negative [index] (a value update, not a page change): unchanged.
 */
fun Modifier.streamIn(index: Int): Modifier = if (index < 0) this else composed {
    if (LocalReduceMotion.current) return@composed Modifier
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(index * 40L)
        progress.animateTo(1f, tween(250, easing = Motion.EaseOut))
    }
    Modifier.graphicsLayer {
        val p = progress.value
        alpha = p
        translationY = (1f - p) * 6.dp.toPx()
    }
}

/** The mono line under a list: what happened and the figure at the end ("Quiet confirmed by the headphones", "0.4 s"), over a hairline. */
@Composable
fun ActivityLine(text: String, figure: String?, modifier: Modifier = Modifier) {
    val c = Ruru.colors
    Column(modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.lineSoft))
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            // Two lines, so a long word ("bestätigt") on a narrow phone wraps instead of being cut.
            Txt(text, Ruru.type.mono, c.ink3, Modifier.weight(1f), maxLines = 2)
            if (figure != null) {
                Spacer(Modifier.width(8.dp))
                Txt(figure, Ruru.type.mono, c.ink3, maxLines = 1)
            }
        }
    }
}
