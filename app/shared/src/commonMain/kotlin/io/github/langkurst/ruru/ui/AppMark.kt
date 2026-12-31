package io.github.langkurst.ruru.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.unit.Dp
import io.github.langkurst.ruru.app.AppState
import io.github.langkurst.ruru.app.Phase
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/*
 * The app's mark: the noise dial from the Sound page, seen from the front. `art/mark/icons.py` draws the same shapes for the icons, in the same 400 x 400 cell.
 */

private const val CELL = 400f
private const val RING = 112f
private const val RING_WIDTH = 54f
private const val BEAD = 42f
private const val RING_Y = 216f

/** How far round the dial stands on the icon. */
private const val ICON_LEVEL = 0.7f

private inline fun DrawScope.inCell(crossinline draw: DrawScope.() -> Unit) {
    val side = size.minDimension
    withTransform({
        translate((size.width - side) / 2f, (size.height - side) / 2f)
        scale(side / CELL, side / CELL, Offset.Zero)
    }) { draw() }
}

/** The ring from its start to [level] (0 to 1) over the unlit [track], with the bead at the end. The middle is at [y], and the ring is [grown] times its size on the icon. */
private fun DrawScope.drawDial(y: Float, grown: Float, level: Float, turned: Float, lit: Brush, litAlpha: Float, track: Color, bead: Color) {
    val r = RING * grown
    val box = Size(2 * r, 2 * r)
    val from = Offset(CELL / 2 - r, y - r)
    val stroke = Stroke(RING_WIDTH * grown, cap = StrokeCap.Round)
    drawArc(track, DIAL_START, DIAL_SWEEP, false, from, box, style = stroke)
    if (litAlpha > 0f && level > 0f) drawArc(lit, DIAL_START + turned, DIAL_SWEEP * level, false, from, box, alpha = litAlpha, style = stroke)
    if (bead.alpha > 0f) {
        val a = (DIAL_START + turned + DIAL_SWEEP * level) * PI.toFloat() / 180f
        drawCircle(bead, BEAD * grown, Offset(CELL / 2 + r * cos(a), y + r * sin(a)))
    }
}

private fun DrawScope.drawIcon() = inCell {
    drawRoundRect(
        Brush.radialGradient(0f to Color(0xFF4A1D10), 1f to Color(0xFF120D0B), center = Offset(CELL / 2, CELL), radius = 330f),
        size = Size(CELL, CELL), cornerRadius = CornerRadius(88f),
    )
    val ember = Brush.linearGradient(0f to Color(0xFFFF7A4A), 1f to Color(0xFFF03A12), start = Offset(60f, 60f), end = Offset(300f, 340f))
    drawDial(RING_Y, 1f, ICON_LEVEL, 0f, ember, 1f, Color(0xFF5A4239), Color.White)
}

/** The app's icon at [size]. */
@Composable
fun AppMark(size: Dp, modifier: Modifier = Modifier) = Canvas(modifier.size(size)) { drawIcon() }

/** The app's icon as a [Painter], for the window. */
class AppMarkPainter : Painter() {
    override val intrinsicSize: Size = Size(64f, 64f)
    override fun DrawScope.onDraw() = drawIcon()
}

/** What the small dial by the headphones' name shows. */
internal sealed interface DialMark {
    /** No headphones: the dial is dark. */
    data object Dark : DialMark

    /** Looking for them: a light goes round. */
    data object Looking : DialMark

    /** Connected, with the noise level from 0 to 1, or null when these headphones don't report one. */
    data class Lit(val level: Float?) : DialMark
}

internal fun dialMarkFor(state: AppState): DialMark = when (state.phase) {
    Phase.Starting, is Phase.Connecting -> DialMark.Looking
    Phase.Unsupported, is Phase.NoHeadset, is Phase.Failed -> DialMark.Dark
    Phase.Connected -> {
        val noise = state.headset.noise
        when {
            noise == null -> DialMark.Lit(null)
            state.headset.capabilities.ancToggle && !noise.ancEnabled -> DialMark.Lit(0f)
            else -> DialMark.Lit(noise.cancellingLevel.coerceIn(0, 10) / 10f)
        }
    }
}

/** The dial by the headphones' name: it stands where the noise cancelling stands. The words beside it say the same, so it has none of its own. */
@Composable
internal fun DeviceMark(size: Dp, state: AppState, modifier: Modifier = Modifier) {
    val c = Ruru.colors
    val mark = dialMarkFor(state)
    val level = animateFloatAsState((mark as? DialMark.Lit)?.level ?: if (mark is DialMark.Lit) 1f else 0f, moveSpec())
    val turned = if (mark == DialMark.Looking && !LocalReduceMotion.current) {
        rememberInfiniteTransition().animateFloat(0f, 360f, infiniteRepeatable(tween(1_600, easing = LinearEasing)))
    } else null
    Canvas(modifier.size(size)) {
        inCell {
            val grown = min(1.42f, CELL / 2 / (RING + BEAD))
            // The gap is at the bottom, so the middle of the ring sits a little low in its square.
            val y = CELL / 2 + 14f
            when (mark) {
                DialMark.Dark -> drawDial(y, grown, 0f, 0f, SolidColor(c.eye), 0f, c.line, c.ink4)
                DialMark.Looking -> drawDial(y, grown, 0.2f, turned?.value ?: 0f, SolidColor(c.amber), 1f, c.line, Color.Transparent)
                is DialMark.Lit -> drawDial(y, grown, level.value, 0f, SolidColor(c.eye), 1f, c.line, if (mark.level == null) Color.Transparent else c.ink)
            }
        }
    }
}
