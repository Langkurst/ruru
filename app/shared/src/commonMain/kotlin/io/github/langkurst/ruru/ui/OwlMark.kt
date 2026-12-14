package io.github.langkurst.ruru.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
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
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Ruru the owl, drawn from the design source (`art/owl/owl.py`): the same shapes, colours and draw order, in a 400 x 400 cell that is
 * scaled to the canvas. [OwlPose] says what the owl is doing; [RuruOwl] moves it, and [OwlMark] and [OwlPainter] draw the still Awake pose.
 */
object OwlColours {
    val Mask = Color(0xFF62402A)
    val Ink = Color(0xFF24140B)
    val Brow = Color(0xFFF4E4C6)
    val Line = Color(0xFFEDB540)
    val Toes = Color(0xFFE8AE40)
    val Speckle = Color(0xFFD7AE7E)
    val Chevron = Color(0xFFBE8B5A)
    val WingSpot = Color(0xFFD8B588)
    val Pupil = Color(0xFF17100B)
    val Blush = Color(0xFFFF9A8A)
    val Band = Color(0xFF26262A)
    val BandShine = Color(0xFF4A4A52)
    val CupInner = Color(0xFF2F2F35)
    val CupDot = Color(0xFFF2B33D)
}

/** The side of the design cell. */
internal const val OWL_CELL = 400f

/** At this size in dp or less the small owl is drawn (no speckles, chevrons, wing spots, second glint or band highlight; thicker lines). */
internal val SMALL_OWL_AT_MOST = 40.dp

private val FEET = Offset(200f, 354f)
private const val CX = 200f
private const val EYE_X = 46f
private const val EYE_Y = 198f
private const val EYE_R = 40f

/**
 * Draws the owl in [pose], centred in the canvas and as big as fits. With [small] it leaves out the fine detail and thickens the thin lines
 * (1.5 times), so it holds up at 40 dp and less.
 */
fun DrawScope.drawOwl(pose: OwlPose, small: Boolean, look: OwlLook = OwlLook.Default) {
    val side = size.minDimension
    val k = side / OWL_CELL
    withTransform({
        translate((size.width - side) / 2f, (size.height - side) / 2f)
        scale(k, k, Offset.Zero)
    }) {
        // The shadow stays on the ground while the owl moves.
        drawOval(Color(0x4D000000), Offset(CX - 98f, 356f), Size(196f, 20f))
        withTransform({
            translate(0f, pose.bodyY * OWL_CELL)
            rotate(pose.tilt, FEET)
            scale(pose.squashX, pose.squashY, FEET)
        }) {
            drawBody(small, look.fur)
            drawFace(pose, small)
            if (pose.headphones > 0.01f) drawHeadphones(pose, small)
            drawAccessory(look.accessory, small)
            for (age in pose.zAges) drawZ(age, small)
        }
    }
}

private fun Color.w(weight: Float): Color = copy(alpha = alpha * weight.coerceIn(0f, 1f))

private fun DrawScope.ell(cx: Float, cy: Float, w: Float, h: Float, color: Color) = drawOval(color, Offset(cx - w / 2f, cy - h / 2f), Size(w, h))

private fun DrawScope.ell(cx: Float, cy: Float, w: Float, h: Float, brush: Brush) = drawOval(brush, Offset(cx - w / 2f, cy - h / 2f), Size(w, h))

private fun DrawScope.line(path: Path, color: Color, width: Float) =
    drawPath(path, color, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))

private inline fun path(build: Path.() -> Unit): Path = Path().apply(build)

private fun vertical(y0: Float, y1: Float, vararg stops: Pair<Float, Color>, weight: Float = 1f) =
    Brush.linearGradient(*stops.map { (o, c) -> o to c.w(weight) }.toTypedArray(), start = Offset(0f, y0), end = Offset(0f, y1))

private fun DrawScope.drawBody(small: Boolean, fur: OwlFur = OwlFur.Brown) {
    // Body: a radial gradient lit from the top left.
    val bodyBrush = Brush.radialGradient(
        0f to fur.light, 0.55f to fur.mid, 1f to fur.dark,
        center = Offset(176f, 170f), radius = 170f,
    )
    drawPath(
        path {
            moveTo(CX, 94f)
            cubicTo(CX + 88f, 94f, CX + 122f, 156f, CX + 122f, 232f)
            cubicTo(CX + 122f, 306f, CX + 80f, 354f, CX, 354f)
            cubicTo(CX - 80f, 354f, CX - 122f, 306f, CX - 122f, 232f)
            cubicTo(CX - 122f, 156f, CX - 88f, 94f, CX, 94f)
            close()
        },
        bodyBrush,
    )
    if (!small) {
        val speckle = OwlColours.Speckle.copy(alpha = 0.6f)
        for ((dx, dy, r) in SPECKLES) ell(CX + dx, dy, 2 * r, 2 * r, speckle)
    }
    // Chest and its chevrons.
    drawPath(
        path {
            moveTo(CX, 240f)
            cubicTo(CX + 58f, 240f, CX + 82f, 280f, CX + 78f, 312f)
            cubicTo(CX + 72f, 344f, CX + 40f, 350f, CX, 350f)
            cubicTo(CX - 40f, 350f, CX - 72f, 344f, CX - 78f, 312f)
            cubicTo(CX - 82f, 280f, CX - 58f, 240f, CX, 240f)
            close()
        },
        vertical(240f, 350f, 0f to Color(0xFFF5E3C0), 1f to Color(0xFFDDBF90)),
    )
    if (!small) {
        for ((yy, xs) in CHEVRONS) for (dx in xs) {
            val x0 = CX + dx
            line(path { moveTo(x0 - 7f, yy - 3f); lineTo(x0, yy + 3f); lineTo(x0 + 7f, yy - 3f) }, OwlColours.Chevron, 4f)
        }
    }
    // Wings, and their spots.
    for (s in listOf(-1f, 1f)) {
        drawPath(
            path {
                moveTo(CX + s * 116f, 214f)
                cubicTo(CX + s * 140f, 256f, CX + s * 128f, 312f, CX + s * 92f, 336f)
                cubicTo(CX + s * 104f, 296f, CX + s * 106f, 254f, CX + s * 116f, 214f)
                close()
            },
            vertical(214f, 336f, 0f to fur.wingTop, 1f to fur.wingBottom),
        )
        if (!small) for ((dx, dy) in WING_SPOTS) ell(CX + s * dx, dy, 7f, 8f, OwlColours.WingSpot)
    }
    // Toes.
    for (s in listOf(-1f, 1f)) for (t in listOf(-10f, 0f, 10f)) ell(CX + s * 32f + t, 354f, 14f, 13f, OwlColours.Toes)
}

private val SPECKLES = listOf(
    Triple(-56f, 128f, 4f), Triple(-28f, 112f, 3.5f), Triple(0f, 106f, 3.5f), Triple(28f, 112f, 3.5f), Triple(56f, 128f, 4f),
    Triple(-82f, 156f, 3.5f), Triple(82f, 156f, 3.5f),
)
private val CHEVRONS = listOf(280f to listOf(-22f, 22f), 306f to listOf(-42f, 0f, 42f))
private val WING_SPOTS = listOf(120f to 256f, 116f to 286f)

private fun DrawScope.drawFace(p: OwlPose, small: Boolean) {
    val mask = OwlColours.Mask
    for (s in listOf(-1f, 1f)) ell(CX + s * EYE_X, EYE_Y, 108f, 104f, mask)
    val thick = if (small) 1.5f else 1f
    val open = p.eyesOpen
    // The eyes' three shapes, each as strong as its weight.
    val closedWeight = min(1f, p.eyesClosed + p.blink * open)
    for (s in listOf(-1f, 1f)) {
        val x = CX + s * EYE_X
        if (open > 0.01f) {
            val squash = max(0.04f, 1f - p.blink)
            val lid = if (s < 0) p.lidLeft else p.lidRight
            withTransform({ scale(1f, squash, Offset(x, EYE_Y)) }) {
                val gx = 9f * p.gazeX
                ell(
                    x, EYE_Y, 2 * EYE_R, 2 * EYE_R,
                    Brush.radialGradient(
                        0f to Color(0xFFFFE98F).w(open), 0.6f to Color(0xFFF6C03E).w(open), 1f to Color(0xFFDC8E1E).w(open),
                        center = Offset(x - 6f, EYE_Y - 9f), radius = 52f,
                    ),
                )
                ell(x + gx, EYE_Y + 3f, 54f, 54f, OwlColours.Pupil.w(open))
                ell(x + gx - 10f, EYE_Y - 9f, 18f, 18f, Color.White.w(open))
                if (!small) ell(x + gx + 11f, EYE_Y + 12f, 7f, 7f, Color(0xD0FFFFFF).w(open))
                if (lid > 0.001f) drawLid(x, 40f - 16f * lid, open)
            }
        }
        if (closedWeight > 0.01f) {
            line(path { moveTo(x - 26f, EYE_Y + 2f); quadraticTo(x, EYE_Y + 18f, x + 26f, EYE_Y + 2f) }, OwlColours.Line.w(closedWeight), 6f * thick)
        }
        if (p.eyesHappy > 0.01f) {
            val peak = EYE_Y + 9f - 24f * p.happyHeight
            line(path { moveTo(x - 25f, EYE_Y + 9f); quadraticTo(x, peak, x + 25f, EYE_Y + 9f) }, OwlColours.Line.w(p.eyesHappy), 6f * thick)
        }
    }
    // Brows (a little thicker when small) and the bridge between the eyes.
    for ((s, lift) in listOf(-1f to p.browLeft, 1f to p.browRight)) {
        val b = lift
        val brow = path {
            moveTo(CX + s * 100f, b + 158f)
            quadraticTo(CX + s * 60f, b + 124f, CX + s * 10f, b + 150f)
            quadraticTo(CX + s * 58f, b + 136f, CX + s * 100f, b + 158f)
            close()
        }
        drawPath(brow, OwlColours.Brow)
        if (small) drawPath(brow, OwlColours.Brow, style = Stroke(3.2f, join = StrokeJoin.Round))
    }
    drawPath(
        path { moveTo(CX - 7f, 158f); quadraticTo(CX, 153f, CX + 7f, 158f); lineTo(CX + 3f, 206f); lineTo(CX - 3f, 206f); close() },
        OwlColours.Brow,
    )
    // Beak and cheeks.
    drawPath(
        path { moveTo(CX - 9f, 212f); quadraticTo(CX, 207f, CX + 9f, 212f); quadraticTo(CX + 5f, 225f, CX, 232f); quadraticTo(CX - 5f, 225f, CX - 9f, 212f); close() },
        vertical(207f, 232f, 0f to Color(0xFFF4BE52), 1f to Color(0xFFCC852C)),
    )
    for (s in listOf(-1f, 1f)) ell(CX + s * 80f, 250f, 30f, 14f, OwlColours.Blush.copy(alpha = p.blush.coerceIn(0f, 1f)))
}

/** The aware lid: a mask-coloured cover from above down to [lid] units over the eye's centre, with a dark edge. Kept inside the eye mask. */
private fun DrawScope.drawLid(x: Float, lid: Float, weight: Float) {
    val ey = EYE_Y
    val maskShape = Path().apply { addOval(androidx.compose.ui.geometry.Rect(x - 54f, ey - 52f, x + 54f, ey + 52f)) }
    clipPath(maskShape) {
        drawPath(
            path { moveTo(x - 44f, ey - lid); quadraticTo(x, ey - lid + 6f, x + 44f, ey - lid); quadraticTo(x, ey - 84f, x - 44f, ey - lid); close() },
            OwlColours.Mask.w(weight),
        )
        val cw = sqrt(max(0f, EYE_R * EYE_R - lid * lid)) - 1f
        if (cw > 0f) line(path { moveTo(x - cw, ey - lid + 1f); quadraticTo(x, ey - lid + 5f, x + cw, ey - lid + 1f) }, OwlColours.Ink.w(weight), 4f)
    }
}

private fun DrawScope.drawHeadphones(p: OwlPose, small: Boolean) {
    val a = p.headphones
    line(
        path { moveTo(CX - 126f, 214f); cubicTo(CX - 130f, 52f, CX + 130f, 52f, CX + 126f, 214f) },
        OwlColours.Band.w(a), 18f,
    )
    if (!small) {
        line(
            path { moveTo(CX - 112f, 156f); cubicTo(CX - 104f, 74f, CX + 104f, 74f, CX + 112f, 156f) },
            OwlColours.BandShine.w(a), 3f,
        )
    }
    for (s in listOf(-1f, 1f)) {
        val x = CX + s * 128f
        drawRoundRect(
            vertical(168f, 262f, 0f to Color(0xFF3C3C43), 1f to Color(0xFF18181B), weight = a),
            Offset(x - 28f, 168f), Size(56f, 94f), CornerRadius(28f),
        )
        drawRoundRect(OwlColours.CupInner.w(a), Offset(x - 18f + s * 3f, 180f), Size(36f, 70f), CornerRadius(18f))
        ell(x + s * 6f, 215f, 12f, 12f, OwlColours.CupDot.w(a * p.dotAlpha))
    }
}

/** One "z" rising from the head: [age] 0 (just born) to 1 (gone). It climbs 30 units, grows a little and fades in and out. */
private fun DrawScope.drawZ(age: Float, small: Boolean) {
    val a = age.coerceIn(0f, 1f)
    val alpha = min(1f, a / 0.12f) * (1f - a)
    if (alpha <= 0.01f) return
    val x = CX + 92f + 14f * a
    val y = 92f - 30f * a
    val r = 9f + 4f * a
    line(
        path { moveTo(x - r, y - r); lineTo(x + r, y - r); lineTo(x - r, y + r); lineTo(x + r, y + r) },
        OwlColours.Line.w(alpha), if (small) 6.5f else 4.5f,
    )
}

/** The still Awake owl at [size]; it is the small one at 40 dp or less. The owl that moves is [RuruOwl]. */
@Composable
fun OwlMark(size: Dp, modifier: Modifier = Modifier) {
    val small = size <= SMALL_OWL_AT_MOST
    val look = LocalOwlLook.current
    Canvas(modifier.size(size)) { drawOwl(stillPose(OwlMood.Awake), small, look) }
}

/** The mark as a [Painter], for window and tray icons. Icons are small, so the small owl is drawn at 40 px and less. */
class OwlPainter : Painter() {
    override val intrinsicSize: Size = Size(64f, 64f)
    override fun DrawScope.onDraw() = drawOwl(stillPose(OwlMood.Awake), size.minDimension <= 40f)
}
