package io.github.langkurst.ruru.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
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
 * below, over [Motion.BASE_MS] on the ease-out curve. While dragging, and for a figure the headphones pushed, it changes at once. The roll is drawn from one
 * progress value read only while drawing, so a roll composes nothing per frame; a second change while it runs starts from the figure on show.
 */
@Composable
internal fun RollingFigure(text: String, style: TextStyle, colour: Color, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val reduce = LocalReduceMotion.current
    val holder = remember { RollHolder(text) }
    var roll = false
    if (holder.cur != text) {
        roll = !reduce && UserInput.rolls()
        // The figure on show (the old one, or the old one half rolled) is what the new roll leaves.
        holder.prev = holder.cur
        holder.cur = text
        holder.rollPending = roll
        holder.changed = true
    }
    val progress = remember { mutableFloatStateOf(1f) }
    var generation by remember { mutableIntStateOf(0) }
    SideEffect {
        if (holder.changed) {
            holder.changed = false
            progress.floatValue = if (holder.rollPending) 0f else 1f
            if (holder.rollPending) generation++
        }
    }
    LaunchedEffect(generation) {
        if (generation > 0) Animatable(progress.floatValue).animateTo(1f, Motion.out(Motion.BASE_MS)) { progress.floatValue = value }
    }
    val charWidth = measurer.measure("0", style).size.width
    val lineHeight = measurer.measure("0", style).size.height
    val width = charWidth * text.length
    Box(
        modifier
            .size(with(density) { width.toDp() }, with(density) { lineHeight.toDp() })
            .semantics { this.text = AnnotatedString(text) }
            .drawBehind {
                val p = progress.floatValue
                val cur = holder.cur
                val prev = holder.prev
                clipRect {
                    cur.forEachIndexed { k, ch ->
                        val old = prev.getOrNull(prev.length - cur.length + k)
                        val x = (k * charWidth).toFloat()
                        if (p >= 1f || old == null || old == ch) {
                            drawText(measurer.measure(ch.toString(), style), colour, Offset(x, 0f))
                        } else {
                            drawText(measurer.measure(old.toString(), style), colour.copy(alpha = colour.alpha * (1f - p)), Offset(x, -p * lineHeight))
                            drawText(measurer.measure(ch.toString(), style), colour.copy(alpha = colour.alpha * p), Offset(x, (1f - p) * lineHeight))
                        }
                    }
                }
            },
    )
}

private class RollHolder(var cur: String) {
    var prev: String = cur
    var rollPending = false
    var changed = false
}
