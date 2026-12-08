package io.github.langkurst.ruru.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.LinearEasing
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.getValue
import kotlinx.coroutines.launch
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import kotlin.time.TimeSource

/**
 * What the person is doing with their hands right now, so a figure knows whether to roll. A button, a key or a preset press marks it ([pressed]);
 * a drag holds it off ([dragging]), so a figure follows a drag at once. A figure that changes with neither (the headphones pushed it) does not roll.
 */
internal object UserInput {
    private val origin = TimeSource.Monotonic.markNow()
    private fun nowMs() = origin.elapsedNow().inWholeMilliseconds
    private var lastPressMs = -10_000L

    /** True while a slider is being dragged. */
    @kotlin.concurrent.Volatile
    var dragging = false

    /** A button, key or row was pressed: the figures that change in the next [ROLL_WINDOW_MS] are the person's doing. */
    fun pressed() { lastPressMs = nowMs() }

    /** Whether a change of a figure right now should roll. */
    fun rolls(): Boolean = !dragging && nowMs() - lastPressMs < ROLL_WINDOW_MS

    /** For the tests: forget any press. */
    fun reset() { lastPressMs = -10_000L; dragging = false }

    const val ROLL_WINDOW_MS = 700L
}

/**
 * A figure in mono. When it changes because the person pressed something, each changed digit rolls: the old one leaves upward, the new one comes in from
 * below, over [Motion.BASE_MS] on the ease-out curve. While dragging, and for a figure the headphones pushed, it changes at once. Only a digit that
 * changes rolls; every other character is plain text at its own measured width, so a figure with a wide character in it ("31中22") lays out as text does.
 * The roll is drawn from one position value read only while drawing, so a roll composes nothing per frame. The figures are kept as a short history and the
 * position moves along it, so a second change while a roll runs carries on from the figure on show and never jumps back.
 */
@Composable
internal fun RollingFigure(text: String, style: TextStyle, colour: Color, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val reduce = LocalReduceMotion.current
    val reel = remember { Reel(text) }
    if (reel.latest != text) {
        val roll = !reduce && UserInput.rolls()
        reel.history = if (roll) reel.history + text else listOf(text)
        reel.snap = !roll
        reel.generation++
    }
    SideEffect {
        if (reel.snap) {
            reel.snap = false
            reel.shown.floatValue = 0f
        }
        reel.tick.intValue++
    }
    LaunchedEffect(reel.generation) {
        if (reel.history.size > 1) {
            animate(reel.shown.floatValue, reel.history.lastIndex.toFloat(), 0f, Motion.out(Motion.BASE_MS)) { v, _ -> reel.shown.floatValue = v }
            reel.history = listOf(reel.history.last())
            reel.shown.floatValue = 0f
            reel.tick.intValue++
        }
    }
    // Each character where plain text would put it (a wide one is as wide as it is); the line is as tall as the tallest of them.
    val layouts = remember(text, style) { text.map { measurer.measure(it.toString(), style) } }
    val whole = remember(text, style) { measurer.measure(text, style) }
    val starts = remember(text, style) { text.indices.map { measurer.measure(text.substring(0, it), style).size.width } }
    val lineHeight = maxOf(whole.size.height, layouts.maxOfOrNull { it.size.height } ?: 0)
    val width = whole.size.width
    Box(
        modifier
            .size(with(density) { width.toDp() }, with(density) { lineHeight.toDp() })
            .semantics { this.text = AnnotatedString(text) }
            .drawBehind {
                reel.tick.intValue // a change that needs no roll still draws
                val history = reel.history
                val last = history.lastIndex
                val at = reel.shown.floatValue.coerceIn(0f, last.toFloat())
                val i0 = at.toInt().coerceAtMost(last)
                val frac = at - i0
                val from = history[i0]
                val to = history[(i0 + 1).coerceAtMost(last)]
                val now = history[last]
                clipRect {
                    now.forEachIndexed { k, _ ->
                        val x = (starts.getOrNull(k) ?: 0).toFloat()
                        val before = from.getOrNull(from.length - now.length + k)
                        val after = to.getOrNull(to.length - now.length + k)
                        fun glyph(ch: Char, alpha: Float, dy: Float) {
                            val layout = if (ch == text.getOrNull(k)) layouts[k] else measurer.measure(ch.toString(), style)
                            drawText(layout, colour.copy(alpha = colour.alpha * alpha), Offset(x, dy))
                        }
                        val rolls = frac > 0f && after != null && after.isDigit() && (before == null || before.isDigit()) && before != after
                        when {
                            rolls -> {
                                if (before != null) glyph(before, 1f - frac, -frac * lineHeight)
                                glyph(after!!, frac, (1f - frac) * lineHeight)
                            }
                            frac > 0f -> (after ?: before)?.let { glyph(it, 1f, 0f) }
                            else -> before?.let { glyph(it, 1f, 0f) }
                        }
                    }
                }
            },
    )
    if (RecomposeProbe.enabled) SideEffect { RecomposeProbe.note("RollingFigure") }
}

/** The figures a [RollingFigure] has shown and is going to show (the last is the text now), and where it is along them (a whole number is at rest). */
private class Reel(first: String) {
    var history: List<String> = listOf(first)
    var snap = false
    var generation = 0
    val shown = mutableFloatStateOf(0f)
    val tick = mutableIntStateOf(0)
    val latest: String get() = history.last()
}

/**
 * A tick that draws itself over [Motion.TICK_MS]: the stroke grows along the path from its start. It is drawn from one progress value read only while
 * drawing. With reduced motion it is there at once. The tick is told only by being composed: show it when the headphones confirmed something.
 */
@Composable
internal fun DrawnTick(colour: Color, modifier: Modifier = Modifier, size: androidx.compose.ui.unit.Dp = 14.dp) {
    val reduce = LocalReduceMotion.current
    val progress = remember { Animatable(if (reduce) 1f else 0f) }
    LaunchedEffect(Unit) { if (!reduce) progress.animateTo(1f, Motion.out(Motion.TICK_MS)) }
    Box(
        modifier
            .size(size)
            .clearAndSetSemantics { }
            .drawBehind {
                val w = this.size.width
                val h = this.size.height
                val path = androidx.compose.ui.graphics.Path().apply {
                    moveTo(w * 0.16f, h * 0.54f)
                    lineTo(w * 0.40f, h * 0.76f)
                    lineTo(w * 0.84f, h * 0.26f)
                }
                val measure = androidx.compose.ui.graphics.PathMeasure()
                measure.setPath(path, false)
                val part = androidx.compose.ui.graphics.Path()
                measure.getSegment(0f, measure.length * progress.value, part, true)
                drawPath(
                    part,
                    colour,
                    style = androidx.compose.ui.graphics.drawscope.Stroke(
                        width = 1.75.dp.toPx(),
                        cap = androidx.compose.ui.graphics.StrokeCap.Round,
                        join = androidx.compose.ui.graphics.StrokeJoin.Round,
                    ),
                )
            },
    )
    if (RecomposeProbe.enabled) SideEffect { RecomposeProbe.note("DrawnTick") }
}

/** What a hold-to-confirm button remembers: how far its ring has filled (0 to 1). */
@androidx.compose.runtime.Stable
internal class HoldState {
    val progress = Animatable(0f)
}

@Composable
internal fun rememberHold(): HoldState = remember { HoldState() }

/**
 * Hold to confirm. A press that stays down for [Motion.HOLD_MS] runs [onHeld] while a ring fills round the button (see [holdRing]); if the press ends
 * early the ring drains. The held press does not also click. A press that ends early is an ordinary click. A keyboard press (Enter, Space) and an accessibility click never come through here; they reach the button's own
 * click, which stays the direct route. Put this before the button's `clickable` in the modifier chain so it sees the press first.
 */
@Composable
internal fun Modifier.holdGesture(state: HoldState, enabled: Boolean = true, onHeld: () -> Unit): Modifier {
    if (!enabled) return this
    val reduce = LocalReduceMotion.current
    val latest by androidx.compose.runtime.rememberUpdatedState(onHeld)
    return this.pointerInput(state, reduce) {
        kotlinx.coroutines.coroutineScope {
        val scope = this
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var held = false
            val fill = scope.launch {
                state.progress.snapTo(0f)
                state.progress.animateTo(1f, tween(Motion.HOLD_MS, easing = LinearEasing))
                held = true
                latest()
                state.progress.snapTo(0f)
            }
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull() ?: break
                if (!change.pressed) {
                    if (held) change.consume()
                    break
                }
                // Sliding off the button ends the hold without acting.
                if (change.position.x < 0f || change.position.y < 0f || change.position.x > size.width || change.position.y > size.height) break
            }
            fill.cancel()
            if (!held) scope.launch {
                if (reduce) state.progress.snapTo(0f) else state.progress.animateTo(0f, tween(Motion.HOLD_DRAIN_MS, easing = Motion.Exit))
            }
        }
        }
    }
}

/** The ring of a hold-to-confirm button: a stroke that grows round the button's outline as the hold goes on. Read in the draw step only. */
internal fun Modifier.holdRing(state: HoldState, colour: Color, corner: androidx.compose.ui.unit.Dp): Modifier = this.drawWithContent {
    drawContent()
    val p = state.progress.value
    if (p <= 0f) return@drawWithContent
    val inset = 1.dp.toPx()
    val outline = androidx.compose.ui.graphics.Path().apply {
        addRoundRect(
            androidx.compose.ui.geometry.RoundRect(
                inset, inset, size.width - inset, size.height - inset,
                androidx.compose.ui.geometry.CornerRadius(corner.toPx().coerceAtMost((size.height - 2 * inset) / 2f)),
            ),
        )
    }
    val measure = androidx.compose.ui.graphics.PathMeasure()
    measure.setPath(outline, false)
    val part = androidx.compose.ui.graphics.Path()
    measure.getSegment(0f, measure.length * p, part, true)
    drawPath(part, colour, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round))
}
