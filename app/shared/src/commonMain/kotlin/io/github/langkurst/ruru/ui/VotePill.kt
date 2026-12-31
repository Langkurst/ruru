package io.github.langkurst.ruru.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalDensity
import io.github.langkurst.ruru.ui.res.Res
import io.github.langkurst.ruru.ui.res.library_vote_label
import io.github.langkurst.ruru.ui.res.library_vote_remove
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

private val PillShape = RoundedCornerShape(50)

/**
 * The vote control: an up arrow in a pill with the count. Not voted it is an outline arrow and a quiet border; voted it is the filled
 * accent with a dark, solid arrow. Tapping it votes, tapping it again takes the vote back ([onClick] is the same either way).
 * On a vote the arrow rises and lands once and the number rolls to its new value; taking the vote back does the same more gently the
 * other way. All of it is drawn in the draw step from animated values read inside the canvas and graphics layers, so no frame is composed
 * or measured, nothing runs while it is idle, and with reduced motion it just changes. The label a screen reader gets stays plain:
 * "Upvote, 12 people" or "Remove your upvote".
 */
@Composable
fun VotePill(votes: Int, voted: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, touchTarget: Boolean = false) {
    val c = Ruru.colors
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    // In a flat pane section it is an outlined 6dp pill with no fill, as the other small buttons there.
    val flat = LocalPanelStyle.current == PanelStyle.Section
    val shape = if (flat) RoundedCornerShape(6.dp) else PillShape
    val fill = animateColorAsState(
        when {
            voted -> c.eye
            flat -> if (hovered) c.hover else Color.Transparent
            hovered -> c.ink.copy(alpha = 0.06f).compositeOver(c.bark)
            else -> c.bark
        },
        hoverSpec(),
    )
    val label = if (voted) stringResource(Res.string.library_vote_remove) else pluralStringResource(Res.plurals.library_vote_label, votes, votes)
    val ink = if (voted) c.onEye else c.ink
    val act = Modifier
        .clickable(role = Role.Button, interactionSource = interaction, indication = null, onClick = onClick)
        .hoverable(interaction)
        .clearAndSetSemantics {
            contentDescription = label
            role = Role.Button
            onClick { onClick(); true }
        }
    Row(
        // The pill is drawn 26 dp tall (a small pill); the tappable area is at least 32 dp on a computer and 48 dp each way on a phone ([touchTarget]).
        modifier
            .then(act.minTouch(if (touchTarget) 48.dp else 32.dp))
            .pressSpring(interaction)
            // 26 sp, so the drawn pill grows with the text size (26 dp at normal size) and the count is never clipped.
            .heightIn(min = with(LocalDensity.current) { 26.sp.toDp() })
            .focusRing(interaction, shape)
            .clip(shape)
            .background(fill.value)
            .border(1.dp, if (voted) c.eye else c.line, shape)
            .padding(start = 8.dp, end = 10.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        VoteArrow(voted, ink, Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        RollingCount(votes, ink)
    }
}

/** The count, which rolls up (or down) to a new value in a clipped slot: both numbers move in graphics layers, so only the draw step runs. */
@Composable
private fun RollingCount(votes: Int, colour: Color) {
    val reduce = LocalReduceMotion.current
    var shown by remember { mutableIntStateOf(votes) }
    var previous by remember { mutableStateOf<Int?>(null) }
    var up by remember { mutableStateOf(true) }
    val roll = remember { Animatable(1f) }
    LaunchedEffect(votes) {
        if (votes == shown) return@LaunchedEffect
        if (reduce) {
            shown = votes
            previous = null
            return@LaunchedEffect
        }
        up = votes > shown
        previous = shown
        shown = votes
        roll.snapTo(0f)
        roll.animateTo(1f, tween(260, easing = FastOutSlowInEasing))
        previous = null
    }
    Box(Modifier.clipToBounds()) {
        Txt(
            compactCount(shown), Ruru.type.figure, colour, maxLines = 1,
            modifier = Modifier.graphicsLayer {
                val p = roll.value
                translationY = (if (up) 1f else -1f) * (1f - p) * size.height * 0.8f
                alpha = p
            },
        )
        previous?.let { old ->
            Txt(
                compactCount(old), Ruru.type.figure, colour, maxLines = 1,
                modifier = Modifier.graphicsLayer {
                    val p = roll.value
                    translationY = (if (up) -1f else 1f) * p * size.height * 0.8f
                    alpha = 1f - p
                },
            )
        }
    }
}

/** 12 and 999 as they are; 1,234 -> "1.2k", 12,345 -> "12k", 1,250,000 -> "1.2m": a long count never pushes the row. */
internal fun compactCount(n: Int): String {
    fun short(whole: Int, tenth: Int, unit: String) = if (whole < 10 && tenth > 0) "$whole.$tenth$unit" else "$whole$unit"
    return when {
        n < 1_000 -> n.toString()
        n < 1_000_000 -> short(n / 1_000, (n % 1_000) / 100, "k")
        else -> short(n / 1_000_000, (n % 1_000_000) / 100_000, "m")
    }
}

/**
 * The arrow for the vote pill: an outline that fills in when [voted]. It rises and lands when [voted] turns on, and dips a little when it
 * turns off; it stands still when it first appears.
 */
@Composable
private fun VoteArrow(voted: Boolean, colour: Color, modifier: Modifier = Modifier) {
    val reduce = LocalReduceMotion.current
    val rise = remember { Animatable(0f) }
    var last by remember { mutableStateOf(voted) }
    LaunchedEffect(voted) {
        if (voted == last) return@LaunchedEffect
        last = voted
        if (reduce) return@LaunchedEffect
        if (voted) {
            rise.animateTo(1f, tween(150, easing = FastOutSlowInEasing))
            rise.animateTo(0f, spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMedium))
        } else {
            rise.animateTo(-0.5f, tween(140))
            rise.animateTo(0f, tween(220, easing = FastOutSlowInEasing))
        }
    }
    Canvas(modifier) { drawVoteArrow(voted, colour, rise.value) }
}

/** The arrow is drawn on a 24 by 24 grid and scaled, so its shape is built once. */
private const val GRID = 24f
private const val STROKE = 1.8f
private const val RISE = 2.6f

private val arrowPath: Path by lazy {
    Path().apply {
        moveTo(12f, 4.2f)
        lineTo(19.6f, 12.4f)
        lineTo(15.2f, 12.4f)
        lineTo(15.2f, 19.8f)
        lineTo(8.8f, 19.8f)
        lineTo(8.8f, 12.4f)
        lineTo(4.4f, 12.4f)
        close()
    }
}

/** The arrow: an outline, or solid when [filled]. [rise] moves it up (1) or down (negative). */
private fun DrawScope.drawVoteArrow(filled: Boolean, colour: Color, rise: Float) {
    val k = size.minDimension / GRID
    scale(k, k, pivot = Offset.Zero) {
        translate((size.width / k - GRID) / 2f, (size.height / k - GRID) / 2f - RISE * rise) {
            if (filled) drawPath(arrowPath, colour)
            // The outline is drawn on the solid arrow too, so both have the same rounded corners and size.
            drawPath(arrowPath, colour, style = Stroke(STROKE, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}
