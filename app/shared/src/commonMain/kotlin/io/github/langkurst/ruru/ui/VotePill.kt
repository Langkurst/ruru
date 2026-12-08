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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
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
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

private val PillShape = RoundedCornerShape(50)

/**
 * The vote control: a small ruru owl in a pill with the count. Not voted it is an outline owl and a quiet border; voted it is the
 * filled accent with a dark owl. Tapping it votes, tapping it again takes the vote back ([onClick] is the same either way).
 * On a vote the owl blinks and lifts its wings once and the number rolls to its new value; taking the vote back does the same
 * more gently the other way (a slow blink, the wings tucking in). All of it is drawn in the draw step from animated values read
 * inside the canvas and graphics layers, so no frame is composed or measured, nothing runs while it is idle, and with reduced
 * motion it just changes. The label a screen reader gets stays plain: "Upvote, 12 people" or "Remove your upvote".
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
        VoteOwl(voted, Modifier.size(18.dp))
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
 * The owl for the vote pill: a one-colour glyph (ear tufts, a rounded body, two eyes, a beak and two wings) that turns from an
 * outline into a filled owl when [voted]. Blinks and wing lifts run when [voted] changes, never when the owl first appears.
 */
@Composable
fun VoteOwl(voted: Boolean, modifier: Modifier = Modifier) {
    val c = Ruru.colors
    val reduce = LocalReduceMotion.current
    val blink = remember { Animatable(0f) }
    val wings = remember { Animatable(0f) }
    val first = remember { voted }
    LaunchedEffect(voted) {
        if (voted == first || reduce) return@LaunchedEffect
        if (voted) coroutineScope {
            launch {
                blink.animateTo(1f, tween(95))
                blink.animateTo(0f, tween(110))
            }
            launch {
                wings.animateTo(1f, tween(170, easing = FastOutSlowInEasing))
                wings.animateTo(0f, spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMediumLow))
            }
        } else coroutineScope {
            launch {
                blink.animateTo(1f, tween(170))
                blink.animateTo(0f, tween(190))
            }
            launch {
                wings.animateTo(-0.3f, tween(220))
                wings.animateTo(0f, tween(300))
            }
        }
    }
    val body = if (voted) c.onEye else c.ink
    val detail = if (voted) c.eye else c.ink
    Canvas(modifier) { drawVoteOwl(voted, body, detail, blink.value, wings.value) }
}

/** Everything is drawn on a 24 by 24 grid and scaled, so the shapes are built once. */
private const val GRID = 24f
private const val STROKE = 1.6f

private val bodyPath: Path by lazy {
    Path().apply {
        moveTo(5.0f, 2.8f)
        lineTo(9.3f, 5.0f)
        quadraticTo(12.0f, 4.1f, 14.7f, 5.0f)
        lineTo(19.0f, 2.8f)
        cubicTo(19.9f, 6.2f, 19.7f, 8.8f, 19.3f, 10.6f)
        cubicTo(20.6f, 15.6f, 17.2f, 21.2f, 12.0f, 21.2f)
        cubicTo(6.8f, 21.2f, 3.4f, 15.6f, 4.7f, 10.6f)
        cubicTo(4.3f, 8.8f, 4.1f, 6.2f, 5.0f, 2.8f)
        close()
    }
}

/** The left wing, hanging from the shoulder at (5.6, 11.6). The right one is this one mirrored. */
private val wingPath: Path by lazy {
    Path().apply {
        moveTo(5.6f, 11.6f)
        cubicTo(2.9f, 13.2f, 3.1f, 18.0f, 7.0f, 19.4f)
        cubicTo(7.6f, 16.8f, 7.4f, 13.6f, 5.6f, 11.6f)
        close()
    }
}

private val beakPath: Path by lazy {
    Path().apply {
        moveTo(10.9f, 12.4f)
        lineTo(13.1f, 12.4f)
        lineTo(12.0f, 14.5f)
        close()
    }
}

private val SHOULDER = Offset(5.6f, 11.6f)

/**
 * The owl glyph. [blink] (0 open, 1 shut) squashes the eyes, [lift] swings the wings out (1) or tucks them in (negative).
 * An outline owl when not [filled]; when filled the body is [body], the eyes, beak and wings are [detail] (the pill's own colour).
 */
internal fun DrawScope.drawVoteOwl(filled: Boolean, body: Color, detail: Color, blink: Float, lift: Float) {
    val k = size.minDimension / GRID
    val ox = (size.width - size.minDimension) / 2f
    val oy = (size.height - size.minDimension) / 2f
    scale(k, k, pivot = Offset.Zero) {
        // The grid is drawn with its own origin moved to the centred square.
        val dx = ox / k
        val dy = oy / k
        translate(dx, dy) {
            if (filled) drawPath(bodyPath, body) else drawPath(bodyPath, body, style = Stroke(STROKE, cap = StrokeCap.Round, join = StrokeJoin.Round))
            // Wings: filled in the detail colour when voted, a line when not; they swing about the shoulder.
            for (mirror in listOf(false, true)) {
                // Drawn in the left wing's space; the right one is the same picture mirrored, so the same turn swings it outwards too.
                scale(if (mirror) -1f else 1f, 1f, pivot = Offset(GRID / 2f, 0f)) {
                    rotate(62f * lift, pivot = SHOULDER) {
                        if (filled) drawPath(wingPath, detail) else drawPath(wingPath, detail, style = Stroke(STROKE * 0.85f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                    }
                }
            }
            // Eyes: dots when outlined, bright discs with a dark pupil when filled. A blink squashes them from top and bottom.
            val open = (1f - blink).coerceIn(0.12f, 1f)
            val r = if (filled) 2.65f else 1.95f
            for (cx in listOf(9.0f, 15.0f)) {
                val cy = 10.4f
                drawOval(detail, Offset(cx - r, cy - r * open), Size(2 * r, 2 * r * open))
                if (filled && open > 0.4f) {
                    val pr = 1.15f
                    drawOval(body, Offset(cx - pr, cy - pr * open), Size(2 * pr, 2 * pr * open))
                }
            }
            drawPath(beakPath, detail)
        }
    }
}
