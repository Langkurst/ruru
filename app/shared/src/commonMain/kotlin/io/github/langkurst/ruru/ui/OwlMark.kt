package io.github.langkurst.ruru.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.min

/**
 * Gorbert's portrait: his white face, black neck and headphones in front of a dark disc, in a 400 x 400 cell that is scaled to the canvas. `art/goose/icons.py` draws the same
 * shapes for the icons. [OwlPose] says what it is doing (the names are from when it was an owl); [RuruOwl] moves it, and [OwlMark] and [OwlPainter] draw
 * it still. The face never changes: it does not blink, smile or frown, and it sleeps with its eyes open. It only turns, sinks and hops.
 */
internal object GooseColours {
    val Disc = Color(0xFF17110E)
    val DiscLight = Color(0xFF5A2414)
    val Feather = Color(0xFF2C2624)
    val FeatherLit = Color(0xFF3D3532)
    val FeatherMid = Color(0xFF241F1D)
    val FeatherShade = Color(0xFF151110)
    val FeatherDark = Color(0xFF0C0908)
    val Lit = Color(0xFFFDF8EC)
    val Clay = Color(0xFFE9E2D6)
    val Shade = Color(0xFFB98A70)
    val Dark = Color(0xFF6B4434)
    val BillLit = Color(0xFFF6A765)
    val Bill = Color(0xFFF29550)
    val BillDark = Color(0xFFC4622C)
    val Phones = Color(0xFFFD4A22)
    val PhonesDark = Color(0xFFB52A0E)
    val Bead = Color(0xFF0E0B0A)
    val Sleep = Color(0xFFFFC51F)
}

/** The side of the design cell. */
internal const val OWL_CELL = 400f

/** At this size in dp or less the small goose is drawn: a larger face, and no fine highlights. */
internal val SMALL_OWL_AT_MOST = 40.dp

private const val CX = 200f

/** The outline of the white face, as x and y in turn. `art/goose/icons.py` has the same points. */
private val FACE = floatArrayOf(
    100f, 104f, 135f, 100f, 150f, 108f, 170f, 101f, 186f, 110f, 200f, 103f, 214f, 110f, 230f, 101f, 250f, 108f, 265f, 100f, 300f, 104f, 300f, 278f,
    282f, 292f, 262f, 276f, 244f, 296f, 222f, 280f, 200f, 300f, 178f, 280f, 156f, 296f, 138f, 276f, 118f, 292f, 100f, 278f,
)

/** Draws the goose in [pose], centred in the canvas and as big as fits. With [small] the head is larger, so the eyes hold up at 40 dp and less. */
fun DrawScope.drawOwl(pose: OwlPose, small: Boolean) {
    val side = size.minDimension
    val k = side / OWL_CELL
    withTransform({
        translate((size.width - side) / 2f, (size.height - side) / 2f)
        scale(k, k, Offset.Zero)
    }) {
        val disc = Path().apply { addOval(Rect(4f, 4f, 396f, 396f)) }
        drawPath(disc, Brush.radialGradient(0f to GooseColours.DiscLight, 1f to GooseColours.Disc, center = Offset(CX, 330f), radius = 300f))
        clipPath(disc) {
            withTransform({
                // The eyes can't shut, so the head goes down instead: a hair for a blink, more when it is pleased, and it stays down asleep.
                translate(0f, pose.bodyY * OWL_CELL + 26f * pose.eyesClosed + 7f * pose.blink * pose.eyesOpen + 18f * pose.eyesHappy)
                rotate(pose.tilt, Offset(CX, 420f))
                scale(pose.squashX, pose.squashY, Offset(CX, 400f))
                if (small) scale(1.16f, 1.16f, Offset(CX, 210f))
            }) { drawHead(pose, small) }
        }
        for (age in pose.zAges) drawZ(age, small)
    }
}

private fun Color.w(weight: Float): Color = copy(alpha = alpha * weight.coerceIn(0f, 1f))

private inline fun path(build: Path.() -> Unit): Path = Path().apply(build)

private fun DrawScope.drawHead(p: OwlPose, small: Boolean) {
    val g = GooseColours
    val on = p.headphones
    // The band goes behind the head.
    if (on > 0.01f) drawArc(g.Phones.w(on), 180f, 180f, false, Offset(CX - 101f, 58f), Size(202f, 214f), style = Stroke(20f, cap = StrokeCap.Butt))
    // One plain tube, a little wider at the foot, in black feathers. The light comes from the left.
    val tube = path {
        moveTo(CX - 82f, 170f)
        cubicTo(CX - 82f, 108f, CX - 48f, 76f, CX, 76f)
        cubicTo(CX + 48f, 76f, CX + 82f, 108f, CX + 82f, 170f)
        cubicTo(CX + 82f, 250f, CX + 84f, 300f, CX + 112f, 420f)
        lineTo(CX - 112f, 420f)
        cubicTo(CX - 84f, 300f, CX - 82f, 250f, CX - 82f, 170f)
        close()
    }
    val from = Offset(CX - 92f, 0f); val to = Offset(CX + 96f, 26f)
    drawPath(tube, Brush.linearGradient(0f to g.Feather, .22f to g.FeatherLit, .55f to g.FeatherMid, .84f to g.FeatherShade, 1f to g.FeatherDark, start = from, end = to))
    // His white face: a ragged edge under the black cap, and feather tips below the bill.
    clipPath(tube) {
        drawPath(
            path {
                moveTo(FACE[0], FACE[1])
                for (i in 2 until FACE.size step 2) lineTo(FACE[i], FACE[i + 1])
                close()
            },
            Brush.linearGradient(0f to g.Clay, .22f to g.Lit, .55f to g.Clay, .84f to g.Shade, 1f to g.Dark, start = from, end = to),
        )
    }
    if (on > 0.01f) for (s in listOf(-1f, 1f)) {
        drawRoundRect(
            Brush.linearGradient(0f to g.Phones.w(on), 1f to g.PhonesDark.w(on), start = Offset(0f, 130f), end = Offset(0f, 226f)),
            Offset(CX + s * 101f - 20f, 126f), Size(40f, 100f), CornerRadius(18f),
        )
    }
    // Looking to a side is the whole face sliding round the tube.
    val turn = 20f * p.gazeX
    for (s in listOf(-1f, 1f)) {
        val r = if (small) 15.5f else 13f
        val at = Offset(CX + s * 26f + turn, 140f)
        drawCircle(g.Bead, r, at)
        drawCircle(Color.White, r * .3f, at + Offset(-r * .32f, -r * .36f))
    }
    val x = CX + 1.5f * turn
    drawPath(
        path {
            moveTo(x, 156f)
            cubicTo(x + 27f, 156f, x + 45f, 176f, x + 43f, 200f)
            cubicTo(x + 41f, 228f, x + 20f, 270f, x, 270f)
            cubicTo(x - 20f, 270f, x - 41f, 228f, x - 43f, 200f)
            cubicTo(x - 45f, 176f, x - 27f, 156f, x, 156f)
            close()
        },
        Brush.linearGradient(0f to g.BillLit, .5f to g.Bill, 1f to g.BillDark, start = Offset(x - 30f, 170f), end = Offset(x + 38f, 250f)),
    )
    if (!small) drawOval(Color(0x55FFFFFF), Offset(x - 24f, 174f), Size(18f, 24f))
}

/** One "z" rising from the head: [age] 0 (just born) to 1 (gone). It climbs, grows a little and fades in and out. */
private fun DrawScope.drawZ(age: Float, small: Boolean) {
    val a = age.coerceIn(0f, 1f)
    val alpha = min(1f, a / 0.12f) * (1f - a)
    if (alpha <= 0.01f) return
    val x = 318f + 14f * a
    val y = 88f - 34f * a
    val r = 12f + 5f * a
    drawPath(
        path { moveTo(x - r, y - r); lineTo(x + r, y - r); lineTo(x - r, y + r); lineTo(x + r, y + r) },
        GooseColours.Sleep.w(alpha), style = Stroke(if (small) 10f else 7f, cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
}

/** The still goose at [size]; it is the small one at 40 dp or less. The one that moves is [RuruOwl]. */
@Composable
fun OwlMark(size: Dp, modifier: Modifier = Modifier) {
    val small = size <= SMALL_OWL_AT_MOST
    Canvas(modifier.size(size)) { drawOwl(stillPose(OwlMood.Awake), small) }
}

/** The mark as a [Painter], for window and tray icons. Icons are small, so the small one is drawn at 40 px and less. */
class OwlPainter : Painter() {
    override val intrinsicSize: Size = Size(64f, 64f)
    override fun DrawScope.onDraw() = drawOwl(stillPose(OwlMood.Awake), size.minDimension <= 40f)
}
