// Not under the MIT licence. See LICENSE-OWL.md.

package io.github.langkurst.ruru.ui.dance

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/*
 * Ruru as a live model: the same maths as art/live/page/owl.js, which the dances were made with. Every frame it is worked out again as one list of
 * triangles, painted back to front from one small picture, so nothing is stored per frame and any phone that can draw a picture can draw it.
 * x runs to the viewer's right, y away from the viewer, z up. The fur is a stack of thin layers, each showing a cut through the same hairs a bit higher up.
 */

/** The joints of a pose, in the order the dances are stored. Wings: A and F are the upper arm up from hanging and swung forward, B and G the same for the forearm. */
internal object Joint {
    const val RX = 0; const val RY = 1; const val HOP = 2; const val LEG = 3; const val SQ = 4; const val YAW = 5; const val PITCH = 6; const val ROLL = 7
    const val HY = 8; const val HP = 9; const val HR = 10
    const val LEFT_WING = 11
    const val RIGHT_WING = 15
    const val LEFT_FOOT = 19
    const val RIGHT_FOOT = 24
    const val LID = 29; const val LOW = 30; const val GX = 31; const val GY = 32; const val PUP = 33; const val BROW = 34; const val BANG = 35; const val BEAK = 36
    const val WINK_LEFT = 37; const val WINK_RIGHT = 38
    /** How fast asleep: the Zs drift up. */
    const val SLEEP = 39
    const val COUNT = 40
}

/** How much fur is drawn. [Full] is for a computer or a good phone, [Light] halves the layers, and [Least] is for the weakest phones and for drawing without a graphics chip. */
internal enum class Coat(val shells: Int) { Full(12), Light(6), Least(4) }

private const val DEG = (PI / 180).toFloat()
private const val TAU = (2 * PI).toFloat()
private const val EA = 1.24f
private const val EB = 1.08f
private const val EC = 1.20f
private const val LOOK_Y = 0.9956f
private const val LOOK_Z = 0.0936f
private const val ATLAS_W = 512
private const val PICTURE_H = 256

/** A place in the picture: left, top, width, height. */
private class Spot(val x: Float, val y: Float, val w: Float, val h: Float)

private val Blk = Spot(2f, 2f, 80f, 80f)
private val Pad = Spot(86f, 2f, 80f, 80f)
private val Sil = Spot(170f, 2f, 80f, 80f)
private val Beak = Spot(254f, 2f, 80f, 80f)
private val Foot = Spot(338f, 2f, 80f, 80f)
private val Lid = Spot(422f, 2f, 80f, 80f)
private val Cream = Spot(2f, 86f, 80f, 80f)
private val Gloss = Spot(86f, 86f, 80f, 80f)
private val Amber = Spot(254f, 86f, 80f, 80f)
private val Dot = Spot(2f, 170f, 80f, 80f)
private val Blob = Spot(86f, 170f, 80f, 80f)
private val Flat = Spot(170f, 170f, 8f, 8f)
private const val FIN_X = 340f
private const val FIN_Y = 168f
private const val FIN_W = 160f
private const val FIN_H = 56f

private const val WHITE = 0xFFFFFF

private fun rgb(r: Int, g: Int, b: Int) = (r shl 16) or (g shl 8) or b
private fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t
private fun smooth(a: Float, b: Float, v: Float): Float { val t = ((v - a) / (b - a)).coerceIn(0f, 1f); return t * t * (3 - 2 * t) }
/** Thick in the middle, thin at both ends. Never a hair under nothing, or its power would not be a number. */
private fun swell(t: Float) = max(0f, sin(PI.toFloat() * min(1f, t)))
private fun root(v: Float) = sqrt(max(0f, v))

/** How much a surface with this direction looks at the viewer. */
private fun face(nx: Float, ny: Float, nz: Float) = -ny * LOOK_Y + LOOK_Z * nz

// A placement: nine numbers of a 3 by 3 table (rows), then the shift.
private fun mul(a: FloatArray, b: FloatArray): FloatArray {
    val r = FloatArray(12)
    for (i in 0..2) {
        val p = a[i * 3]; val q = a[i * 3 + 1]; val s = a[i * 3 + 2]
        for (j in 0..2) r[i * 3 + j] = p * b[j] + q * b[3 + j] + s * b[6 + j]
        r[9 + i] = p * b[9] + q * b[10] + s * b[11] + a[9 + i]
    }
    return r
}

private fun rot(pitch: Float, roll: Float, yaw: Float): FloatArray {
    val cx = cos(pitch * DEG); val sx = sin(pitch * DEG); val cy = cos(roll * DEG); val sy = sin(roll * DEG); val cz = cos(yaw * DEG); val sz = sin(yaw * DEG)
    return mul(
        floatArrayOf(cz, -sz, 0f, sz, cz, 0f, 0f, 0f, 1f, 0f, 0f, 0f),
        mul(floatArrayOf(1f, 0f, 0f, 0f, cx, -sx, 0f, sx, cx, 0f, 0f, 0f), floatArrayOf(cy, 0f, sy, 0f, 1f, 0f, -sy, 0f, cy, 0f, 0f, 0f)),
    )
}

private fun scale(x: Float, y: Float, z: Float) = floatArrayOf(x, 0f, 0f, 0f, y, 0f, 0f, 0f, z, 0f, 0f, 0f)
private fun move(x: Float, y: Float, z: Float) = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, x, y, z)
private fun pt(m: FloatArray, x: Float, y: Float, z: Float) =
    floatArrayOf(m[0] * x + m[1] * y + m[2] * z + m[9], m[3] * x + m[4] * y + m[5] * z + m[10], m[6] * x + m[7] * y + m[8] * z + m[11])
private fun pt(m: FloatArray, v: FloatArray) = pt(m, v[0], v[1], v[2])
private fun turned(m: FloatArray, x: Float, y: Float, z: Float) =
    floatArrayOf(m[0] * x + m[1] * y + m[2] * z, m[3] * x + m[4] * y + m[5] * z, m[6] * x + m[7] * y + m[8] * z)

/** The table that turns surface directions along with [m], whatever its stretch. */
private fun cof(m: FloatArray) = floatArrayOf(
    m[4] * m[8] - m[5] * m[7], m[5] * m[6] - m[3] * m[8], m[3] * m[7] - m[4] * m[6],
    m[2] * m[7] - m[1] * m[8], m[0] * m[8] - m[2] * m[6], m[1] * m[6] - m[0] * m[7],
    m[1] * m[5] - m[2] * m[4], m[2] * m[3] - m[0] * m[5], m[0] * m[4] - m[1] * m[3], 0f, 0f, 0f,
)

private fun nrm(x: Float, y: Float, z: Float): FloatArray { var l = sqrt(x * x + y * y + z * z); if (l == 0f) l = 1f; return floatArrayOf(x / l, y / l, z / l) }
private fun nrm(v: FloatArray) = nrm(v[0], v[1], v[2])
private fun crs(a: FloatArray, b: FloatArray) = floatArrayOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])
private fun mix3(a: FloatArray, b: FloatArray, t: Float) = floatArrayOf(mix(a[0], b[0], t), mix(a[1], b[1], t), mix(a[2], b[2], t))

/** The same made-up hairs every time: a tiny number maker with a fixed start. */
private class Dice(private var s: Int) {
    fun next(): Float {
        s += 0x6D2B79F5
        var t = (s xor (s ushr 15)) * (1 or s)
        t = (t + (t xor (t ushr 7)) * (61 or t)) xor t
        return ((t xor (t ushr 14)).toLong() and 0xFFFFFFFFL).toFloat() / 4294967296f
    }
}

/** One frame of triangles, ready to paint in order: places on the screen, places in the picture, colours (alpha first) and three corners a triangle. */
internal class Mesh(room: Int, corners: Int) {
    val pos = FloatArray(room * 2)
    val uv = FloatArray(room * 2)
    val color = IntArray(room)
    val index = ShortArray(corners)
    var vertices = 0
        private set
    var indices = 0
        private set

    /** Clears what is left of the last frame, so the whole list may be painted: a triangle with all its corners in one place shows nothing. */
    fun filled(vertices: Int, indices: Int) {
        if (indices < this.indices) index.fill(0, indices, this.indices)
        this.vertices = vertices
        this.indices = indices
    }
}

/**
 * The bird. [draw] fills a [Mesh] for a pose, and [step] moves the loose bits (the fur, the tuft and the pupils) that trail behind.
 * [light] holds four tables (fur, belly, dark face, wing) of 17 by 17 colours, read by direction. Not safe to share between threads.
 */
internal class RuruModel(private val light: ByteArray, val coat: Coat, val tile: Int) {
    private val shells = coat.shells
    private val tileBox = tile + 4
    private val perRow = ATLAS_W / tileBox
    val atlasWidth = ATLAS_W
    val atlasHeight = PICTURE_H + ceil(shells / perRow.toFloat()).toInt() * tileBox

    /** Lists with room for the fullest pose of this coat. Two of them let one be filled while the other is painted. */
    fun mesh() = when (coat) { Coat.Full -> Mesh(26_000, 80_000); Coat.Light -> Mesh(18_500, 56_000); Coat.Least -> Mesh(16_500, 49_000) }

    private var pos = FloatArray(0)
    private var uv = FloatArray(0)
    private var color = IntArray(0)
    private var index = ShortArray(0)
    private var vertices = 0
    private var indices = 0

    private var unit = 100f
    private var x0 = 0f
    private var y0 = 0f
    private var windX = 0f
    private var windY = 0f
    private var windZ = 0f

    /** The picture with the fur layers added under it, as colours for [atlasWidth] by [atlasHeight]. [picture] is the 512 by 256 picture. */
    fun atlas(picture: IntArray): IntArray {
        val out = IntArray(atlasWidth * atlasHeight)
        picture.copyInto(out, 0, 0, ATLAS_W * PICTURE_H)
        val n = tile
        val hairs = ArrayList<FloatArray>()
        val dice = Dice(7)
        val clumps = Array(20) { floatArrayOf(dice.next(), dice.next()) }
        val g = 17
        for (i in 0 until g * g) {
            val x = (i % g + dice.next()) / g
            val y = (i / g + dice.next()) / g
            var best = 9f; var bx = 0f; var by = 0f
            for (c in clumps) {
                var dx = c[0] - x; var dy = c[1] - y
                dx -= dx.roundToInt(); dy -= dy.roundToInt()
                val d = dx * dx + dy * dy
                if (d < best) { best = d; bx = dx; by = dy }
            }
            hairs += floatArrayOf(x, y, bx, by, .45f + .55f * sqrt(dice.next()), .62f + .38f * dice.next(), .8f + .4f * dice.next())
        }
        val a = IntArray(n * n); val c = IntArray(n * n)
        for (l in 0 until shells) {
            val h = l / (shells - 1f)
            if (l == 0) { a.fill(255); c.fill(235) } else {
                a.fill(0); c.fill(0)
                for (s in hairs) {
                    if (h > s[4]) continue
                    val k = .62f * h * h
                    val r = (.052f * s[6] * (1 - h / s[4] * .86f).pow(.8f)) * n
                    val x = (s[0] + s[2] * k) * n; val y = (s[1] + s[3] * k) * n
                    val m = ceil(r + 1).toInt()
                    for (j in -m..m) for (i in -m..m) {
                        val px = kotlin.math.floor(x).toInt() + i; val py = kotlin.math.floor(y).toInt() + j
                        val dx = px + .5f - x; val dy = py + .5f - y
                        val v = ((r - sqrt(dx * dx + dy * dy) + .5f).coerceIn(0f, 1f) * 255).toInt()
                        if (v <= 0) continue
                        val q = py.mod(n) * n + px.mod(n)
                        if (v >= a[q]) { a[q] = v; c[q] = (s[5] * 255).toInt() }
                    }
                }
            }
            // Two pixels round each tile repeat the other side, so tiles meet without a line.
            val left = (l % perRow) * tileBox; val top = PICTURE_H + (l / perRow) * tileBox
            for (j in 0 until tileBox) for (i in 0 until tileBox) {
                val q = (j - 2).mod(n) * n + (i - 2).mod(n)
                out[(top + j) * atlasWidth + left + i] = (a[q] shl 24) or (c[q] * 0x010101)
            }
        }
        return out
    }

    // ---------------------------------------------------------------- triangles

    private fun vert(x: Float, y: Float, z: Float, u: Float, v: Float, argb: Int): Int {
        val i = vertices++
        val s = 17f / (17f + y)
        pos[i * 2] = x0 + x * s * unit
        pos[i * 2 + 1] = y0 - ((z - 1.6f) * s + 1.6f) * unit
        uv[i * 2] = u
        uv[i * 2 + 1] = v
        color[i] = argb
        return i
    }

    private fun tri(a: Int, b: Int, c: Int) {
        index[indices++] = a.toShort()
        index[indices++] = b.toShort()
        index[indices++] = c.toShort()
    }

    // One point of a surface: place, direction, colour (or place in the picture), how solid, how long the hair.
    private var vx = 0f; private var vy = 0f; private var vz = 0f
    private var nx = 0f; private var ny = 0f; private var nz = 0f
    private var cr = 0f; private var cg = 0f; private var cb = 0f
    private var solid = 1f
    private var hair = 0f

    private fun put(m: FloatArray, n: FloatArray, x: Float, y: Float, z: Float, a: Float, b: Float, c: Float) {
        vx = m[0] * x + m[1] * y + m[2] * z + m[9]
        vy = m[3] * x + m[4] * y + m[5] * z + m[10]
        vz = m[6] * x + m[7] * y + m[8] * z + m[11]
        aim(n[0] * a + n[1] * b + n[2] * c, n[3] * a + n[4] * b + n[5] * c, n[6] * a + n[7] * b + n[8] * c)
    }

    private fun aim(p: Float, q: Float, r: Float) {
        var l = sqrt(p * p + q * q + r * r)
        if (l == 0f) l = 1f
        nx = p / l; ny = q / l; nz = r / l
    }

    /** The colour of table [k] for the current direction, times the three strengths. */
    private fun lit(k: Int, mr: Float, mg: Float, mb: Float) {
        var a = nx; var b = nz * LOOK_Y + LOOK_Z * ny
        val l = sqrt(a * a + b * b)
        if (face(nx, ny, nz) < .12f && l > 0) { a /= l / .99f; b /= l / .99f }
        val x = ((a * .465f + .5f) * 16).coerceIn(0f, 15.999f); val y = ((.5f - b * .465f) * 16).coerceIn(0f, 15.999f)
        val i = x.toInt(); val j = y.toInt(); val u = x - i; val v = y - j
        val q = k * TABLE + (j * 17 + i) * 3
        cr = cell(q, u, v) * mr; cg = cell(q + 1, u, v) * mg; cb = cell(q + 2, u, v) * mb
    }

    private fun cell(q: Int, u: Float, v: Float): Float {
        fun at(i: Int) = (light[i].toInt() and 255).toFloat()
        return (at(q) * (1 - u) + at(q + 3) * u) * (1 - v) + (at(q + 51) * (1 - u) + at(q + 54) * u) * v
    }

    // ---- furry surfaces: a grid of n by m; every 4 by 4 squares carry one tile
    private val gf = FloatArray(1100)
    private val gp = FloatArray(3300)
    private val gh = FloatArray(6600)
    private val gc = FloatArray(4400)

    private inline fun fur(n: Int, m: Int, layers: Int, cut: Float, droop: Float, faces: Int = 1, at: (i: Int, j: Int, face: Int) -> Unit) {
        val w = n + 1; val cnt = w * (m + 1)
        var k = 0
        for (c in 0 until faces) for (j in 0..m) for (i in 0..n) {
            at(i, j, c)
            gf[k] = face(nx, ny, nz)
            gp[k * 3] = vx; gp[k * 3 + 1] = vy; gp[k * 3 + 2] = vz
            // Hairs sag down along the skin and trail behind the movement.
            var gx = windX; var gy = windY; var gz = windZ - droop
            val d = gx * nx + gy * ny + gz * nz
            gx -= d * nx; gy -= d * ny; gz -= d * nz
            val g = k * 6; val l = hair
            gh[g] = nx * l; gh[g + 1] = ny * l; gh[g + 2] = nz * l; gh[g + 3] = gx * l; gh[g + 4] = gy * l; gh[g + 5] = gz * l
            gc[k * 4] = cr; gc[k * 4 + 1] = cg; gc[k * 4 + 2] = cb; gc[k * 4 + 3] = solid
            k++
        }
        furry(n, m, layers, cut, faces, w, cnt)
    }

    private fun furry(n: Int, m: Int, layers: Int, cut: Float, faces: Int, w: Int, cnt: Int) {
        // Hairs standing up along the outline.
        for (c in 0 until faces) {
            val o = c * cnt
            for (j in 0..m) for (i in 0..n) {
                val k = o + j * w + i
                if (i < n) fin(k, k + 1)
                if (j < m) fin(k, k + w)
            }
        }
        val step = (shells - 1f) / (layers - 1)
        for (l in 0 until layers) {
            val h = l / (layers - 1f); val hh = h * h
            val tl = (l * step).roundToInt()
            val tx = ((tl % perRow) * tileBox + 2).toFloat(); val ty = (PICTURE_H + (tl / perRow) * tileBox + 2).toFloat()
            val e = .50f + .92f * h
            val lim = if (l > 0) -cut * sqrt(h) else 0f
            val part = tile / 4f
            for (c in 0 until faces) for (tj in 0 until m step 4) for (ti in 0 until n step 4) {
                val o = c * cnt
                var base = -1
                for (j in 0..3) for (i in 0..3) {
                    val a = o + (tj + j) * w + ti + i
                    if (max(max(gf[a], gf[a + 1]), max(gf[a + w], gf[a + w + 1])) <= lim) continue
                    if (base < 0) {
                        base = vertices
                        for (jj in 0..4) for (ii in 0..4) {
                            val k = o + (tj + jj) * w + ti + ii; val g = k * 6; val q = k * 4
                            vert(
                                gp[k * 3] + gh[g] * h + gh[g + 3] * hh, gp[k * 3 + 1] + gh[g + 1] * h + gh[g + 4] * hh, gp[k * 3 + 2] + gh[g + 2] * h + gh[g + 5] * hh,
                                tx + ii * part, ty + jj * part, argb(gc[q + 3], gc[q] * e, gc[q + 1] * e, gc[q + 2] * e),
                            )
                        }
                    }
                    val q = base + j * 5 + i
                    tri(q, q + 1, q + 5); tri(q + 1, q + 6, q + 5)
                }
            }
        }
    }

    private fun argb(a: Float, r: Float, g: Float, b: Float) =
        ((a * 255).toInt() shl 24) or (min(255, r.toInt()) shl 16) or (min(255, g.toInt()) shl 8) or min(255, b.toInt())

    private fun fin(a: Int, b: Int) {
        if ((gf[a] > 0) == (gf[b] > 0) && min(abs(gf[a]), abs(gf[b])) > .16f) return
        if (min(gc[a * 4 + 3], gc[b * 4 + 3]) < .5f) return
        val wide = FIN_W / 4; val u = FIN_X + ((a * 37) % 4) * wide
        val q = vertices
        for (t in 0..1) {
            val k = if (t == 0) a else b
            val g = k * 6; val x = gp[k * 3]; val y = gp[k * 3 + 1]; val z = gp[k * 3 + 2]
            val c = argb(1f, gc[k * 4] * 1.0856f, gc[k * 4 + 1] * 1.0856f, gc[k * 4 + 2] * 1.0856f)
            vert(x - gh[g] * .3f, y - gh[g + 1] * .3f, z - gh[g + 2] * .3f, u + t * wide, FIN_Y + FIN_H - 1, c)
            vert(x + gh[g] * 1.12f + gh[g + 3], y + gh[g + 1] * 1.12f + gh[g + 4], z + gh[g + 2] * 1.12f + gh[g + 5], u + t * wide, FIN_Y + 1, c)
        }
        tri(q, q + 1, q + 2); tri(q + 1, q + 3, q + 2)
    }

    // ---- smooth surfaces: a baked ball looked up by direction, or (flat) a place in the picture given as cr, cg
    private inline fun sheet(n: Int, m: Int, tex: Spot, flat: Boolean = false, two: Boolean = false, tint: Int = WHITE, alpha: Float = 1f, at: (i: Int, j: Int) -> Unit) {
        val w = n + 1; val base = vertices
        val cx = tex.x + tex.w / 2; val cy = tex.y + tex.h / 2; val rad = tex.w / 2 * .96f
        val c = ((alpha * 255).toInt() shl 24) or tint
        var k = 0
        for (j in 0..m) for (i in 0..n) {
            at(i, j)
            val f = face(nx, ny, nz)
            gf[k] = f
            if (flat) vert(vx, vy, vz, cx + cr * tex.w / 2, cy - cg * tex.h / 2, c) else {
                var a = nx; var b = nz * LOOK_Y + LOOK_Z * ny
                if (f < 0) { var l = sqrt(a * a + b * b); if (l == 0f) l = 1f; a /= l; b /= l }
                vert(vx, vy, vz, cx + a * rad, cy - b * rad, c)
            }
            k++
        }
        for (j in 0 until m) for (i in 0 until n) {
            val a = j * w + i
            if (!two && max(max(gf[a], gf[a + 1]), max(gf[a + w], gf[a + w + 1])) <= 0) continue
            tri(base + a, base + a + 1, base + a + w); tri(base + a + 1, base + a + w + 1, base + a + w)
        }
    }

    private fun ball(mm: FloatArray, x: Float, y: Float, z: Float, a: Float, b: Float, c: Float, tex: Spot, n: Int, m: Int, flat: Boolean = false, tint: Int = WHITE) {
        val nn = cof(mm)
        sheet(n, m, tex, flat, tint = tint) { i, j ->
            val p = i / n.toFloat() * TAU; val t = j / m.toFloat() * PI.toFloat(); val s = sin(t)
            val u = cos(p) * s; val v = sin(p) * s; val w = cos(t)
            put(mm, nn, x + u * a, y + v * b, z + w * c, u / a, v / b, w / c)
            cr = 0f; cg = 0f
        }
    }

    /** A tube through points, as thick as [r] says along it (0 to 1). */
    private inline fun tube(p: Array<FloatArray>, tex: Spot, n: Int, flat: Boolean = false, tint: Int = WHITE, alpha: Float = 1f, r: (Float) -> Float) {
        val m = p.size - 1
        val along = Array(m + 1) { i -> val a = p[min(m, i + 1)]; val b = p[max(0, i - 1)]; nrm(a[0] - b[0], a[1] - b[1], a[2] - b[2]) }
        var s = nrm(crs(along[0], if (abs(along[0][1]) < .8f) floatArrayOf(0f, 1f, 0f) else floatArrayOf(1f, 0f, 0f)))
        val sides = arrayOfNulls<FloatArray>(m + 1); val ups = arrayOfNulls<FloatArray>(m + 1)
        for (i in 0..m) {
            val d = along[i]; val k = s[0] * d[0] + s[1] * d[1] + s[2] * d[2]
            s = nrm(s[0] - k * d[0], s[1] - k * d[1], s[2] - k * d[2])
            sides[i] = s; ups[i] = crs(d, s)
        }
        sheet(n, m, tex, flat, tint = tint, alpha = alpha) { i, j ->
            val a = i / n.toFloat() * TAU; val c = cos(a); val e = sin(a); val u = sides[j]!!; val v = ups[j]!!; val o = p[j]
            val rr = r(j / m.toFloat())
            nx = u[0] * c + v[0] * e; ny = u[1] * c + v[1] * e; nz = u[2] * c + v[2] * e
            vx = o[0] + nx * rr; vy = o[1] + ny * rr; vz = o[2] + nz * rr
            cr = 0f; cg = 0f
        }
    }

    /** A turned shape round the x axis: pairs of a place along it and a radius. */
    private fun lathe(mm: FloatArray, z: Float, s: Float, prof: FloatArray, tex: Spot, n: Int) {
        val nn = cof(mm); val m = prof.size / 2 - 1
        sheet(n, m, tex) { i, j ->
            val a = i / n.toFloat() * TAU; val c = cos(a); val e = sin(a); val p = max(0, j - 1) * 2; val q = min(m, j + 1) * 2
            val dx = prof[q] - prof[p]; val dr = prof[q + 1] - prof[p + 1]; val r = prof[j * 2 + 1]
            put(mm, nn, s * prof[j * 2], c * r * .80f, z + e * r, -dr * s, c * dx / .80f, e * dx)
        }
    }

    // ---- the loose bits
    private val spring = FloatArray(6)
    private val last = FloatArray(6)
    private val googly = FloatArray(8)
    private var first = true
    private var clock = 0f

    /** Moves the loose bits on by [seconds]: the fur and the tuft trail behind the body, and the pupils roll a little. */
    fun step(p: FloatArray, seconds: Float) {
        clock = (clock + seconds) % Z_SECONDS
        val dt = seconds.coerceIn(.001f, .05f)
        val n = ceil(dt / .008f).toInt(); val h = dt / n
        for (i in 0..2) {
            val b = when (i) {
                0 -> p[Joint.RX] + p[Joint.ROLL] * .018f + sin(p[Joint.YAW] * DEG) * .1f
                1 -> p[Joint.RY] - p[Joint.PITCH] * .018f
                else -> p[Joint.HOP] + p[Joint.LEG] - p[Joint.HP] * .004f
            }
            if (first) last[i] = b
            val v = (b - last[i]) / dt; last[i] = b
            val a = (v - last[3 + i]) / dt; last[3 + i] = v
            repeat(n) {
                spring[3 + i] += (-190 * spring[i] - 15 * spring[3 + i] - a.coerceIn(-60f, 60f)) * h
                spring[i] += spring[3 + i] * h
            }
            spring[i] = spring[i].coerceIn(-1.1f, 1.1f)
        }
        first = false
        windX = spring[0] * 1.5f; windY = spring[1] * 1.5f; windZ = spring[2] * 1.5f
        for (e in 0..1) {
            val g = e * 4; val k = if (e == 1) 1f else -1f
            repeat(n) {
                googly[g + 2] += (-120 * googly[g] - 9 * googly[g + 2] + spring[0] * 150 * (1 + .15f * k)) * h
                googly[g + 3] += (-120 * googly[g + 1] - 9 * googly[g + 3] + spring[2] * 170 * (1 - .12f * k)) * h
                googly[g] += googly[g + 2] * h
                googly[g + 1] += googly[g + 3] * h
            }
        }
    }

    // ---------------------------------------------------------------- the bird

    private class Job(val layer: Int, val depth: Float, val paint: () -> Unit)

    private val jobs = ArrayList<Job>(40)

    private fun onFace(x: Float, z: Float) = faceAt(x, z)

    /** Fills [mesh] for pose [p]: the feet stand at ([x], [y]) and one unit is [unit] pixels; Ruru is about 3.2 units high. */
    fun draw(p: FloatArray, x: Float, y: Float, unit: Float, mesh: Mesh) {
        pos = mesh.pos; uv = mesh.uv; color = mesh.color; index = mesh.index
        this.unit = unit; x0 = x; y0 = y
        vertices = 0; indices = 0
        jobs.clear()
        val sq = p[Joint.SQ]; val sx = 1 + sq * .55f; val sz = 1 - sq
        val up = 1.24f + p[Joint.LEG] + p[Joint.HOP]
        val r = rot(p[Joint.PITCH], p[Joint.ROLL], p[Joint.YAW]); val pv = turned(r, 0f, 0f, -.9f)
        val body = mul(r, scale(sx, sx, sz))
        body[9] = p[Joint.RX] - pv[0]; body[10] = p[Joint.RY] - pv[1]; body[11] = up - (1 - sz) * .9f - .9f - pv[2]
        val lowest = body[11] - sqrt((body[6] * EA).pow(2) + (body[7] * EB).pow(2) + (body[8] * EC).pow(2))
        if (lowest < .07f) body[11] += .07f - lowest
        val bodyN = cof(body)
        spin = rot(p[Joint.HP], p[Joint.HR], p[Joint.HY])
        val head = mul(body, mul(scale(EA, EB, EC), mul(spin, scale(1 / EA, 1 / EB, 1 / EC))))
        val headN = cof(head)
        // Whether a place is on the near side of the body.
        val iv = nrm((-body[3] + LOOK_Z * body[6]) * EA, (-body[4] + LOOK_Z * body[7]) * EB, (-body[5] + LOOK_Z * body[8]) * EC)
        val det = body[0] * bodyN[0] + body[1] * bodyN[1] + body[2] * bodyN[2]
        fun near(w: FloatArray): Float {
            val a = w[0] - body[9]; val b = w[1] - body[10]; val c = w[2] - body[11]
            return ((bodyN[0] * a + bodyN[3] * b + bodyN[6] * c) / EA * iv[0] + (bodyN[1] * a + bodyN[4] * b + bodyN[7] * c) / EB * iv[1] +
                (bodyN[2] * a + bodyN[5] * b + bodyN[8] * c) / EC * iv[2]) / det
        }
        fun job(front: Boolean, depth: Float, back: Int = -1, paint: () -> Unit) { jobs += Job(if (front) 1 else back, depth, paint) }

        shadow(p)
        val feet = feet(p, body, bodyN, det)
        for (side in 0..1) {
            val s = if (side == 0) -1f else 1f
            val eye = mul(head, mul(move(s * .485f, onFace(.485f, .13f) + .02f, .13f), rot(-5f, 0f, s * 19)))
            val at = pt(eye, 0f, -.1f, 0f)
            val eyeN = cof(eye)
            job(near(at) > 0, at[1] + .3f) { eyeSocket(eye, eyeN) }
            job(near(at) > 0, at[1]) { eye(p, side, s, eye, eyeN) }
            val brow = mul(head, mul(move(s * .56f, 0f, .80f + p[Joint.BROW] * .16f), rot(0f, s * p[Joint.BANG] * -22, 0f)))
            val browAt = pt(brow, 0f, -1f, 0f)
            val browSize = smooth(0f, .25f, near(browAt)) // a brow shrinks away as it turns past the outline
            if (browSize > .04f) job(true, browAt[1] - .05f) { brow(brow, s, p[Joint.BROW], browSize) }
            val cx = s * .86f; val cz = -.36f
            val cheek = pt(head, cx, onFace(cx, cz), cz)
            if (near(cheek) > .1f) job(true, cheek[1] + .5f) { cheek(head, headN, cx, cz) }
            val worn = mul(head, floatArrayOf(.88f, 0f, 0f, 0f, .90f, 0f, 0f, 0f, .90f, s * .139f, 0f, .068f)) // the headphones sit forward of the shoulders
            val cup = pt(worn, s * 1.45f, 0f, .08f)
            job(near(cup) > 0, cup[1]) { cup(worn, s) }
            wing(p, if (side == 0) Joint.LEFT_WING else Joint.RIGHT_WING, s, body, ::near, ::job)
            leg(p, if (side == 0) Joint.LEFT_FOOT else Joint.RIGHT_FOOT, s, feet[side], body, bodyN, det, ::near, ::job)
        }
        val beak = mul(head, move(0f, onFace(0f, -.10f) - .07f, -.08f))
        val beakAt = pt(beak, 0f, 0f, 0f)
        job(near(beakAt) > 0, beakAt[1] - .1f) { beak(beak, p[Joint.BEAK]) }
        job(near(pt(head, 0f, -.45f, 1.1f)) > -.2f, pt(head, 0f, -.2f, 1.24f)[1] - .3f) { tuft(head) }
        for (g in 0 until 22 step 2) {
            val mid = pt(head, BAND[g + 1][0], 0f, BAND[g + 1][1])
            job(near(mid) > 0, mid[1] + .2f) { band(head, g) }
        }
        if (p[Joint.SLEEP] > .02f) sleepy(head, p[Joint.SLEEP])
        jobs.sortWith { a, b -> if (a.layer != b.layer) a.layer - b.layer else b.depth.compareTo(a.depth) }
        var painted = false
        for (j in jobs) {
            if (j.layer > 0 && !painted) { body(body, bodyN); painted = true }
            j.paint()
        }
        if (!painted) body(body, bodyN)
        jobs.clear()
        mesh.filled(vertices, indices)
    }

    // ---- nothing may cut into anything else
    private var spin = FloatArray(12)
    private val own = FloatArray(3)

    /** Moves a place on the body with the head's turn, or ([back]) the other way. */
    private fun turnHead(x: Float, y: Float, z: Float, back: Boolean) {
        val a = x / EA; val b = y / EB; val c = z / EC; val r = spin
        if (back) { own[0] = (r[0] * a + r[3] * b + r[6] * c) * EA; own[1] = (r[1] * a + r[4] * b + r[7] * c) * EB; own[2] = (r[2] * a + r[5] * b + r[8] * c) * EC }
        else { own[0] = (r[0] * a + r[1] * b + r[2] * c) * EA; own[1] = (r[3] * a + r[4] * b + r[5] * c) * EB; own[2] = (r[6] * a + r[7] * b + r[8] * c) * EC }
    }

    /**
     * Pushes [q] (a place in the body's own space) out of the body, the cups, the band, the eyes and the beak, [gap] away from each and [cupGap] from the cups.
     * Says how close the nearest one is (0 to 1), and in [out] which way it looks, so a wing can lie flat on it.
     */
    private fun clear(q: FloatArray, gap: Float, cupGap: Float, out: FloatArray?): Float {
        var close = 0f
        out?.fill(0f)
        for (pass in 0..2) for (i in 0 until SOFT.size / 6) {
            val o = i * 6; val onHead = i > 0
            val r = if (i == 1 || i == 2) cupGap else gap
            if (onHead) turnHead(q[0], q[1], q[2], back = true) else q.copyInto(own)
            val a = own[0] - SOFT[o]; val b = own[1] - SOFT[o + 1]; val c = own[2] - SOFT[o + 2]
            if (i == 3 && c < -.1f) continue // the band is only an arch
            val x = SOFT[o + 3] + r; val y = SOFT[o + 4] + r; val z = SOFT[o + 5] + r
            val k = max(1e-3f, sqrt(a * a / x / x + b * b / y / y + c * c / z / z))
            if (out != null && pass == 2) {
                val w = 1 - smooth(1.02f, 1.45f, k)
                if (w > 0) {
                    own[0] = a / x / x; own[1] = b / y / y; own[2] = c / z / z
                    val l = max(1e-6f, sqrt(own[0] * own[0] + own[1] * own[1] + own[2] * own[2]))
                    if (onHead) turnHead(own[0], own[1], own[2], back = false)
                    for (j in 0..2) out[j] += own[j] / l * w
                    close = max(close, w)
                }
            }
            if (k < 1) {
                own[0] = SOFT[o] + a / k; own[1] = SOFT[o + 1] + b / k; own[2] = SOFT[o + 2] + c / k
                if (onHead) turnHead(own[0], own[1], own[2], back = false)
                own.copyInto(q)
            }
        }
        return close
    }

    /** A place in the world, seen from the body's own space. */
    private fun inside(w: FloatArray, b: FloatArray, bn: FloatArray, det: Float): FloatArray {
        val x = w[0] - b[9]; val y = w[1] - b[10]; val z = w[2] - b[11]
        return FloatArray(3) { (bn[it] * x + bn[3 + it] * y + bn[6 + it] * z) / det }
    }

    /** Where the two feet are: apart from each other, above the floor and out of the body. */
    private fun feet(p: FloatArray, b: FloatArray, bn: FloatArray, det: Float): Array<FloatArray> {
        val yaw = p[Joint.YAW] * DEG; val c = cos(yaw); val e = sin(yaw)
        val feet = Array(2) { i ->
            val at = if (i == 0) Joint.LEFT_FOOT else Joint.RIGHT_FOOT; val x = (if (i == 0) -1 else 1) * p[at]; val f = p[at + 1]
            floatArrayOf(p[Joint.RX] + x * c + f * e, p[Joint.RY] + x * e - f * c, p[at + 2] + p[Joint.HOP] + .075f)
        }
        val dx = feet[1][0] - feet[0][0]; val dy = feet[1][1] - feet[0][1]; val dz = feet[1][2] - feet[0][2]
        val a = dx * c + dy * e; val f = -dx * e + dy * c
        val apart = sqrt((a / .36f).pow(2) + (f / .62f).pow(2) + (dz / .24f).pow(2))
        if (apart < 1) {
            val g = (1 / max(apart, .3f) - 1) * .5f; val u = if (abs(a) < .02f) .18f else a * g; val v = f * g
            for (i in 0..1) { val m = if (i == 0) -1 else 1; feet[i][0] += m * (u * c - v * e); feet[i][1] += m * (u * e + v * c) }
        }
        for (i in 0..1) {
            val q = feet[i]; val toes = sin(p[(if (i == 0) Joint.LEFT_FOOT else Joint.RIGHT_FOOT) + 4] * DEG)
            val floor = .075f + max(0f, max(-toes * .36f, toes * .27f))
            if (q[2] < floor) q[2] = floor
            repeat(2) {
                for (n in 0..2) {
                    val along = SOLE[n * 2]
                    val t = floatArrayOf(q[0] + along * e, q[1] - along * c, q[2] + SOLE[n * 2 + 1] + along * toes)
                    val v = inside(t, b, bn, det); val k = sqrt((v[0] / (EA + .09f)).pow(2) + (v[1] / (EB + .12f)).pow(2) + (v[2] / (EC + .05f)).pow(2))
                    if (k >= 1) continue
                    val o = pt(b, v[0] / k, v[1] / k, v[2] / k)
                    for (j in 0..2) q[j] += o[j] - t[j]
                    if (q[2] < floor) q[2] = floor
                }
            }
        }
        return feet
    }

    /** Asleep, soft puffy Zs drift up from the head, growing as they go. */
    private fun sleepy(head: FloatArray, asleep: Float) {
        val from = pt(head, .55f, -.5f, 1.2f)
        for (i in 0..2) {
            val a = (clock / Z_SECONDS + i / 3f) % 1; val k = (.09f + .17f * a) * min(1f, asleep * 1.5f)
            val seen = asleep * min(1f, a * 6) * min(1f, (1 - a) * 3.2f)
            if (seen < .03f) continue
            val x = from[0] + .18f + .75f * a + .10f * sin(a * 7 + i); val z = from[2] + .10f + 1.05f * a; val lean = .22f * sin(a * 5 + i * 2); val c = cos(lean); val e = sin(lean)
            val pts = Array(ZED.size / 2) { n -> val u = ZED[n * 2]; val v = ZED[n * 2 + 1]; floatArrayOf(x + (u * c - v * e) * k * .82f, -1.7f, z + (u * e + v * c) * k) }
            jobs += Job(2, 0f) { tube(pts, Cream, 7, alpha = seen) { k * .24f } }
        }
    }

    private fun shadow(p: FloatArray) {
        val hop = max(0f, p[Joint.HOP]); val wide = 1.25f / (1 + hop * .7f)
        sheet(1, 1, Blob, flat = true, two = true, tint = 0, alpha = .85f / (1 + hop * 1.4f)) { i, j ->
            vx = p[Joint.RX] + (i * 2 - 1) * wide * 1.15f; vy = p[Joint.RY] + (1 - j * 2) * wide * 1.5f; vz = 0f
            nx = 0f; ny = -1f; nz = 0f
            cr = i * 2f - 1; cg = 1f - j * 2
        }
    }

    private fun body(b: FloatArray, bn: FloatArray) {
        fur(GRID, GRID, shells, .35f, .55f, 6) { i, j, k ->
            val q = (k * (GRID + 1) * (GRID + 1) + j * (GRID + 1) + i) * 3
            val x = BALL[q]; val y = BALL[q + 1]; val z = BALL[q + 2]
            put(b, bn, x * EA, y * EB, z * EC, x / EA, y / EB, z / EC)
            val m = MOTTLE[q / 3]
            lit(FUR, m * 1.16f, m * 1.13f, m * 1.10f)
            solid = 1f
            hair = .15f + .03f * smooth(.3f, -.6f, z)
        }
        // The belly: a cream bib lying on the body.
        fur(12, 8, max(4, (shells * .8f).toInt()), .35f, .6f) { i, j, _ ->
            val u = i / 6f - 1; val v = j / 4f - 1; val az = u * 1.02f; val el = -.76f - v * .60f
            val x = sin(az) * cos(el); val y = -cos(az) * cos(el); val z = sin(el)
            val vv = if (v < 0) v else v * .9f; val r = sqrt(u * u + vv * vv)
            val f = 1.025f + .05f * smooth(1f, .2f, r)
            put(b, bn, x * EA * f, y * EB * f, z * EC * f, x / EA, y / EB, z / EC)
            val m = 1 - .10f * smooth(-.5f, -1f, z)
            lit(BELLY, m * 1.08f, m * 1.05f, m)
            solid = smooth(1f, .78f, r)
            hair = .14f
        }
    }

    private fun eyeSocket(e: FloatArray, en: FloatArray) = fur(4, 4, max(4, shells / 3), .35f, .4f) { i, j, _ ->
        val s = i / 2f - 1; val t = 1 - j / 2f
        val x = s * sqrt(1 - t * t / 2); val z = t * sqrt(1 - s * s / 2); val y = -root(1 - x * x - z * z)
        put(e, en, x * .63f, .07f + y * .2f, z * .62f, x / .63f, y / .2f, z / .62f)
        lit(DARK, 1.25f, 1.2f, 1.15f)
        solid = 1f
        hair = .07f
    }

    private fun dome(x: Float, z: Float, k: Float) = -.05f - DEEP * k * root(1 - (x * x + z * z) / (EYE * EYE * k * k))

    private fun eyeCap(e: FloatArray, en: FloatArray, tex: Spot, cx: Float, cz: Float, r: Float, k: Float, tint: Int = WHITE, alpha: Float = 1f) =
        sheet(18, 4, tex, flat = true, tint = tint, alpha = alpha) { i, j ->
            val a = i / 18f * TAU; val u = cos(a) * j / 4; val v = sin(a) * j / 4
            var x = cx + u * r; var z = cz + v * r
            val l = sqrt(x * x + z * z); val edge = EYE * .985f
            if (l > edge) { x *= edge / l; z *= edge / l }
            val y = dome(x, z, k)
            put(e, en, x, y, z, x / (EYE * EYE), (y + .05f) / (DEEP * DEEP), z / (EYE * EYE))
            cr = u; cg = v
        }

    private fun eye(p: FloatArray, side: Int, s: Float, e: FloatArray, en: FloatArray) {
        val wink = p[Joint.WINK_LEFT + side]
        val lid = (p[Joint.LID] + wink).coerceIn(0f, 1f)
        val low = (max(0f, p[Joint.LOW]).pow(1.9f) + .75f * wink).coerceIn(0f, 1f)
        if (lid < .97f) {
            eyeCap(e, en, Amber, 0f, 0f, EYE, 1f)
            val pr = .275f * p[Joint.PUP]; val edge = EYE - pr * .92f; val g = side * 4
            var x = p[Joint.GX] * .2f + s * -.045f + googly[g] * .8f
            var z = p[Joint.GY] * .2f + (if (s < 0) .012f else -.02f) + googly[g + 1] * .8f
            val l = sqrt(x * x + z * z)
            if (l > edge) { x *= edge / l; z *= edge / l }
            eyeCap(e, en, Dot, x, z, pr, 1.012f, rgb(16, 10, 8))
            val glint = pr / .255f * .55f
            eyeCap(e, en, Dot, x * .6f - .27f * glint, z * .6f + .30f * glint, max(.045f, pr * .27f), 1.02f, rgb(255, 252, 246))
            eyeCap(e, en, Gloss, 0f, 0f, EYE, 1.03f, alpha = .35f)
        }
        // The top lid comes down and the bottom one pushes up; they meet on a line that smiles when the bottom one is up.
        val k = 1.075f; val rr = EYE * 1.04f; val tilt = s * .12f * (1 - lid)
        fun edge(a: Float) = root(rr * rr - a * a)
        fun meet(a: Float) = mix(-.20f + .75f * a * a, .13f - 1.15f * a * a, min(1f, low * 1.2f))
        fun top(a: Float) = mix(edge(a), (meet(a) + tilt * a).coerceIn(-edge(a), edge(a)), lid)
        fun foot(a: Float) = mix(-edge(a), meet(a).coerceIn(-edge(a), edge(a)), max(low, lid.pow(5)))
        fun strip(lower: Boolean) = sheet(14, 5, Lid) { i, j ->
            val a = (i / 14f * 2 - 1) * rr * .999f
            val b = if (lower) mix(foot(a), -edge(a), j / 5f) else mix(edge(a), top(a), j / 5f)
            val y = dome(a, b, k)
            put(e, en, a, y, b, a / (rr * rr), (y + .05f) / (DEEP * DEEP), b / (rr * rr))
        }
        fun line(which: Int, w: Float) {
            val pts = Array(15) { i ->
                val a = (i / 14f * 2 - 1) * rr * .93f
                val b = when (which) { 0 -> meet(a); 1 -> top(a); else -> foot(a) }
                pt(e, a, dome(a, b, k) - .012f, b)
            }
            tube(pts, Flat, 5, flat = true, tint = rgb(38, 18, 10)) { w * (.35f + .65f * sin(PI.toFloat() * it)) }
        }
        if (low > .02f || lid > .5f) strip(true)
        if (lid > .01f) strip(false)
        if (lid > .6f) line(0, .030f * min(1f, (lid - .6f) * 4)) else {
            if (lid > .01f) line(1, .017f)
            if (low > .05f) line(2, .013f)
        }
    }

    /** A brow is a soft cream feather with two loose ends. */
    private fun brow(m: FloatArray, s: Float, up: Float, size: Float) {
        fun curve(ax: Float, az: Float, bx: Float, bz: Float, cx: Float, cz: Float) = Array(9) { i ->
            val t = i / 8f; val u = mix(mix(ax, bx, t), mix(bx, cx, t), t); val v = mix(mix(az, bz, t), mix(bz, cz, t), t)
            pt(m, s * (u - .56f), onFace(u, v + up * .1f) - .15f, v - .80f)
        }
        tube(curve(.20f, .90f, .56f, 1.13f, .98f, .73f), Cream, 8) { size * (.018f + .062f * swell(.12f + it * .88f).pow(.8f)) }
        tube(curve(.5f, .97f, .84f, 1.0f, 1.09f, .86f), Cream, 6) { size * .045f * swell(.15f + it * .84f) }
    }

    private fun cheek(h: FloatArray, hn: FloatArray, cx: Float, cz: Float) {
        val out = nrm(cx / EA / EA, onFace(cx, cz) / EB / EB, cz / EC / EC)
        sheet(4, 4, Blob, flat = true, tint = rgb(255, 112, 84), alpha = .62f) { i, j ->
            val a = cx + (i / 2f - 1) * .25f; val b = cz + (1 - j / 2f) * .17f; val y = onFace(a, b)
            put(h, hn, a + out[0] * .13f, y + out[1] * .13f, b + out[2] * .13f, a / EA / EA, y / EB / EB, b / EC / EC)
            cr = i / 2f - 1; cg = 1 - j / 2f
        }
    }

    private fun cup(h: FloatArray, s: Float) {
        val out = nrm(turned(h, s, 0f, 0f))
        val seen = face(out[0], out[1], out[2]) > 0
        for (i in 0..3) when (if (seen) i else 3 - i) {
            0 -> lathe(h, .08f, s, CUP_PAD, Pad, 18)
            1 -> lathe(h, .08f, s, CUP_SHELL, Blk, 20)
            2 -> lathe(h, .08f, s, CUP_RING, Sil, 20)
            else -> lathe(h, .08f, s, CUP_CAP, Blk, 16)
        }
        ball(h, s * 1.50f, -.385f, .10f, .06f, .035f, .07f, Flat, 8, 5, flat = true, tint = rgb(255, 190, 60))
    }

    private fun wing(p: FloatArray, at: Int, s: Float, b: FloatArray, near: (FloatArray) -> Float, job: (Boolean, Float, Int, () -> Unit) -> Unit) {
        fun aimed(up: Float, fwd: Float): FloatArray {
            val a = up * DEG; val f = fwd * DEG
            return floatArrayOf(sin(a) * cos(f) * s, -sin(a) * sin(f), -cos(a))
        }
        // Raised wings make a V instead of standing straight up beside the headphones.
        fun vee(a: Float) = if (a > 105) 105 + (a - 105) * .55f else a
        val upper = p[at]; val fore = p[at + 2]
        val d1 = aimed(vee(upper), p[at + 1]); val d2 = aimed(vee(fore), p[at + 3])
        // Folded, a wing is short; it stretches as it lifts.
        val l1 = mix(.36f, .66f, smooth(15f, 80f, upper)); val l2 = mix(.34f, .64f, smooth(15f, 90f, fore)) + .16f * smooth(100f, 150f, fore)
        val sh = floatArrayOf(s * 1.10f, -.05f, -.42f)
        val el = FloatArray(3) { sh[it] + d1[it] * l1 }
        val ha = FloatArray(3) { el[it] + d2[it] * l2 }
        val last = 8
        fun wide(t: Float) = .11f + .23f * swell(.10f + t * .80f).pow(.8f)
        fun thick(t: Float) = .08f + .13f * swell(.18f + t * .72f)
        val line = Array(last + 1) { i ->
            val t = i / last.toFloat()
            FloatArray(3) { k -> val c = el[k] + (el[k] - (sh[k] + ha[k]) / 2) * .55f; (1 - t) * (1 - t) * sh[k] + 2 * t * (1 - t) * c + t * t * ha[k] }
        }
        // Lay it round whatever is in the way, then ease out the kinks. [flat] says which way the nearest surface looks, [touch] how close it is.
        val flat = Array(last + 1) { FloatArray(3) }; val touch = FloatArray(last + 1)
        fun lay() {
            for (i in 1..last) { val t = i / last.toFloat(); touch[i] = clear(line[i], thick(t) * .8f + .05f, wide(t) * .9f, flat[i]) }
            touch[0] = touch[1]; flat[1].copyInto(flat[0])
        }
        lay()
        repeat(2) {
            for (i in 1 until last) for (k in 0..2) line[i][k] = line[i][k] * .5f + (line[i - 1][k] + line[i + 1][k]) * .25f
            lay()
        }
        val dir = Array(last + 1) { i -> val a = line[max(0, i - 1)]; val c = line[min(last, i + 1)]; nrm(c[0] - a[0], c[1] - a[1], c[2] - a[2]) }
        // Raised, the broad side of the wing turns to the viewer; against the body it lies flat.
        val broad = Array(last + 1) { i ->
            val d = dir[i]; val f = crs(d, floatArrayOf(0f, -1f, 0f))
            val q = max(smooth(.15f, .75f, 1 - d[2] * d[2]), smooth(-.3f, .4f, d[2]))
            var x = -f[0] * q; var y = mix(s, -f[1], q); var z = -f[2] * q
            val c = crs(d, nrm(flat[i])); val g = touch[i]; val e = if (c[0] * x + c[1] * y + c[2] * z < 0) -1f else 1f
            x = mix(x, c[0] * e, g); y = mix(y, c[1] * e, g); z = mix(z, c[2] * e, g)
            val k = x * d[0] + y * d[1] + z * d[2]
            nrm(x - k * d[0], y - k * d[1], z - k * d[2])
        }
        val thin = Array(last + 1) { crs(dir[it], broad[it]) }
        val hw = pt(b, line[last]); val ew = pt(b, line[last / 2])
        job((near(hw) + near(ew)) / 2 > .02f, min(hw[1], ew[1]), -1) {
            // Three loose feathers at the tip, then the wing.
            val tipB = nrm(turned(b, broad[last][0], broad[last][1], broad[last][2])); val tipT = nrm(turned(b, thin[last][0], thin[last][1], thin[last][2]))
            for (n in 0..2) {
                val off = if (n == 2) 0f else if (n == 0) -.15f else .15f; val lean = if (n == 2) 0f else if (n == 0) -.42f else .42f; val len = if (n == 2) .40f else .30f
                val pts = Array(6) { i ->
                    val t = i / 5f; val o = line[last - 1]
                    val v = FloatArray(3) { k -> o[k] + broad[last][k] * off + (dir[last][k] + broad[last][k] * lean) * len * t }
                    clear(v, .11f, .2f, null)
                    pt(b, v)
                }
                fur(4, 4, 4, .5f, .3f) { i, j, _ ->
                    val a = i / 4f * TAU; val c = cos(a); val e = sin(a); val t = j / 4f
                    val r = .155f * swell(.30f + t * .69f).pow(.7f)
                    val f = min(5f, t * 5); val i0 = min(4, f.toInt()); val o = pts[i0]; val o2 = pts[i0 + 1]; val fr = f - i0
                    vx = mix(o[0], o2[0], fr) + tipB[0] * c * r + tipT[0] * e * r * .62f
                    vy = mix(o[1], o2[1], fr) + tipB[1] * c * r + tipT[1] * e * r * .62f
                    vz = mix(o[2], o2[2], fr) + tipB[2] * c * r + tipT[2] * e * r * .62f
                    aim(tipB[0] * c + tipT[0] * e * 2, tipB[1] * c + tipT[1] * e * 2, tipB[2] * c + tipT[2] * e * 2)
                    val m = 1.05f + .35f * t
                    lit(WING, m, m, m)
                    solid = 1f
                    hair = .05f
                }
            }
            val bn = cof(b)
            fur(8, last, max(4, shells / 2), .5f, .45f) { i, j, _ ->
                val a = i / 8f * TAU; val c = cos(a); val e = sin(a); val t = j / last.toFloat()
                val w = wide(t); val h = thick(t)
                val q = broad[j]; val r = thin[j]; val o = line[j]
                put(
                    b, bn, o[0] + q[0] * c * w + r[0] * e * h, o[1] + q[1] * c * w + r[1] * e * h, o[2] + q[2] * c * w + r[2] * e * h,
                    q[0] * c / w + r[0] * e / h, q[1] * c / w + r[1] * e / h, q[2] * c / w + r[2] * e / h,
                )
                val m = 1.12f + .12f * sin(t * 16)
                lit(WING, m, m, m)
                solid = 1f
                hair = .085f
            }
        }
    }

    /** A fluffy thigh, a thin shank and a big foot. The feet stay with the floor, not with the body. */
    private fun leg(p: FloatArray, at: Int, s: Float, fp: FloatArray, b: FloatArray, bodyN: FloatArray, det: Float, near: (FloatArray) -> Float, job: (Boolean, Float, Int, () -> Unit) -> Unit) {
        val foot = mul(move(fp[0], fp[1], fp[2]), rot(-p[at + 4], 0f, p[Joint.YAW] + s * p[at + 3]))
        val ankle = pt(foot, 0f, .10f, .07f); val hip = pt(b, s * .40f, -.16f, -.88f); val fwd = turned(foot, 0f, -1f, 0f)
        val d = floatArrayOf(ankle[0] - hip[0], ankle[1] - hip[1], ankle[2] - hip[2])
        val dl = sqrt(d[0] * d[0] + d[1] * d[1] + d[2] * d[2])
        val long = max(dl * 1.015f, (.34f + p[Joint.LEG]) * 1.10f); val bend = root(long * long - dl * dl) / 2
        val l = if (dl == 0f) 1f else dl
        val u = floatArrayOf(d[0] / l, d[1] / l, d[2] / l); val bf = nrm(fwd[0], fwd[1], .25f); val kk = bf[0] * u[0] + bf[1] * u[1] + bf[2] * u[2]
        val bn = nrm(bf[0] - kk * u[0], bf[1] - kk * u[1], bf[2] - kk * u[2])
        val knee = FloatArray(3) { hip[it] + d[it] * .5f + bn[it] * bend }
        val v = inside(knee, b, bodyN, det); val deep = sqrt((v[0] / (EA + .02f)).pow(2) + (v[1] / (EB + .02f)).pow(2) + (v[2] / (EC + .02f)).pow(2))
        if (deep < 1 && deep > .2f) pt(b, v[0] / deep, v[1] / deep, v[2] / deep).copyInto(knee)
        job(near(knee) > .42f || near(fp) > .62f, min(knee[1], fp[1]), -1) {
            fun thigh() {
                val e = mix3(hip, knee, 1.02f); val q = nrm(e[0] - hip[0], e[1] - hip[1], e[2] - hip[2])
                val a = nrm(crs(q, if (abs(q[1]) < .8f) floatArrayOf(0f, 1f, 0f) else floatArrayOf(1f, 0f, 0f))); val c2 = crs(q, a)
                fur(8, 4, max(4, shells / 2), .5f, .5f) { i, j, _ ->
                    val w = i / 8f * TAU; val c = cos(w); val z = sin(w); val t = THIGH[j]; val r = if (j > 3) .012f else mix(.215f, .10f, t.pow(.8f))
                    nx = a[0] * c + c2[0] * z; ny = a[1] * c + c2[1] * z; nz = a[2] * c + c2[2] * z
                    vx = mix(hip[0], e[0], t) + nx * r; vy = mix(hip[1], e[1], t) + ny * r; vz = mix(hip[2], e[2], t) + nz * r
                    lit(FUR, 1.1f, 1.08f, 1.05f)
                    if (j > 3) { nx = q[0]; ny = q[1]; nz = q[2] }
                    solid = 1f
                    hair = .10f
                }
            }
            fun shank() = tube(arrayOf(knee, mix3(knee, ankle, .33f), mix3(knee, ankle, .66f), ankle), Foot, 8) { .062f - .008f * sin(PI.toFloat() * it) }
            fun toes() {
                val f = nrm(fwd); val away = face(f[0], f[1], f[2]) >= 0
                for (n in 0..4) when (val part = if (away) n else 4 - n) {
                    0 -> ball(foot, 0f, .17f, .02f, .065f, .13f, .055f, Foot, 8, 5)
                    1 -> ball(foot, 0f, .06f, .045f, .12f, .13f, .075f, Foot, 10, 6)
                    else -> { val k = if (part == 2) -1f else if (part == 3) 1f else 0f; ball(mul(foot, rot(0f, 0f, k * 16)), k * .085f, -.17f, .018f, .085f, .21f, .075f, Foot, 10, 7) }
                }
            }
            if (ankle[1] > knee[1] + .12f) { toes(); shank(); thigh() } else { thigh(); shank(); toes() }
        }
    }

    private fun beak(m: FloatArray, open: Float) {
        if (open > .03f) {
            ball(m, 0f, 0f, -.10f - .05f * open, .13f, .09f, .05f + .11f * open, Flat, 12, 7, flat = true, tint = rgb(74, 16, 12))
            ball(m, 0f, -.05f, -.12f - .12f * open, .075f, .05f, .03f + .03f * open, Flat, 10, 5, flat = true, tint = rgb(235, 92, 74))
            beakHalf(mul(m, mul(move(0f, .02f, -.09f), rot(-10 + 42 * open, 0f, 0f))), .095f, .12f, -.17f, .6f)
        }
        beakHalf(m, .15f, .15f, -.30f, 1f)
    }

    private fun beakHalf(m: FloatArray, w: Float, h: Float, len: Float, k: Float) {
        val nn = cof(m)
        sheet(12, 7, Beak) { i, j ->
            val a = i / 12f * TAU; val t = max(0f, (j - 1) / 6f); val s = root(1 - sin(t * PI.toFloat() / 2).pow(2))
            val q = if (j > 0) s.pow(.75f) else .45f
            put(
                m, nn, cos(a) * w * q, sin(a) * h * q - .10f * sin(t * PI.toFloat() / 2) * k, .10f * k * (1 - t) + len * t.pow(1.25f) + (if (j > 0) 0f else .05f * k),
                cos(a) / w, sin(a) / h, if (j > 0) -3.2f * t * t + (if (j < 2) 3f else 0f) else 9f,
            )
        }
    }

    private fun tuft(h: FloatArray) {
        for (n in 0..2) {
            val x = TUFT[n * 3]; val high = TUFT[n * 3 + 1]; val lean = TUFT[n * 3 + 2]
            val pts = Array(7) { i ->
                val t = i / 6f; val o = pt(h, x * .5f + lean * .22f * t * t, -.42f - .10f * t, 1.04f + high * 1.25f * t)
                o[0] += windX * .22f * t * t; o[1] += windY * .22f * t * t; o[2] += (windZ * .16f - .03f) * t * t
                o
            }
            tube(pts, Lid, 7) { .055f * swell(.28f + it * .71f).pow(.8f) }
        }
    }

    private fun band(h: FloatArray, g: Int) {
        fun arc(k: Float) = Array(min(4, BAND.size - g)) { i -> val q = BAND[g + i]; pt(h, q[0] * k, 0f, .10f + (q[1] - .10f) * k) }
        tube(arc(.955f), Pad, 8) { .085f }
        tube(arc(1f), Blk, 10) { .086f }
    }

    companion object {
        /** The bytes of one light table, and of the four. */
        private const val TABLE = 17 * 17 * 3
        const val LIGHT_BYTES = TABLE * 4
        private const val FUR = 0
        private const val BELLY = 1
        private const val DARK = 2
        private const val WING = 3
        private const val EYE = .475f
        private const val DEEP = .20f
        private const val GRID = 12

        /** How long one Z takes to drift away. */
        private const val Z_SECONDS = 3.6f
        private val ZED = floatArrayOf(-1f, 1f, -.05f, 1f, 1f, 1f, .96f, .86f, 0f, 0f, -.96f, -.86f, -1f, -1f, .05f, -1f, 1f, -1f)

        private val SOLE = floatArrayOf(0f, .02f, .26f, 0f, -.2f, .05f)

        private fun faceAt(x: Float, z: Float) = -EB * sqrt(max(.02f, 1 - (x / EA) * (x / EA) - (z / EC) * (z / EC)))

        /** The soft shapes the wings go round: a middle and three half sizes each. The body first, then on the head the two cups, the band, the eyes and the beak. */
        private val SOFT = floatArrayOf(
            0f, 0f, 0f, EA, EB, EC,
            1.38f, 0f, .14f, .24f, .38f, .47f,
            -1.38f, 0f, .14f, .24f, .38f, .47f,
            0f, 0f, .10f, 1.50f, .10f, 1.35f,
            .485f, faceAt(.485f, .13f) + .02f, .13f, .50f, .27f, .50f,
            -.485f, faceAt(.485f, .13f) + .02f, .13f, .50f, .27f, .50f,
            0f, faceAt(0f, -.1f) - .10f, -.14f, .17f, .28f, .20f,
        )

        private val THIGH = floatArrayOf(0f, .4f, .75f, .97f, 1f)
        private val TUFT = floatArrayOf(-.11f, .23f, -.5f, .13f, .21f, .5f, .01f, .30f, .06f)
        private val CUP_PAD = floatArrayOf(1.16f, .05f, 1.17f, .40f, 1.21f, .49f, 1.30f, .52f, 1.38f, .49f, 1.42f, .40f)
        private val CUP_SHELL = floatArrayOf(1.37f, .38f, 1.38f, .46f, 1.42f, .50f, 1.55f, .50f, 1.60f, .47f, 1.625f, .40f, 1.63f, .001f)
        private val CUP_RING = floatArrayOf(1.62f, .34f, 1.65f, .33f, 1.655f, .29f, 1.64f, .28f)
        private val CUP_CAP = floatArrayOf(1.625f, .27f, 1.655f, .24f, 1.665f, .12f, 1.667f, .001f)
        private val BAND = Array(23) { i -> val a = PI.toFloat() * (.02f + .96f * i / 22); floatArrayOf(1.42f * cos(a), .10f + 1.27f * sin(a)) }

        /** The body is a cube blown up to a ball, three by three tiles a side, so the fur is even everywhere. */
        private val BALL: FloatArray = run {
            val sides = arrayOf(
                intArrayOf(0, -1, 0, 1, 0, 0, 0, 0, -1), intArrayOf(0, 1, 0, -1, 0, 0, 0, 0, -1), intArrayOf(1, 0, 0, 0, 1, 0, 0, 0, -1),
                intArrayOf(-1, 0, 0, 0, -1, 0, 0, 0, -1), intArrayOf(0, 0, 1, 1, 0, 0, 0, -1, 0), intArrayOf(0, 0, -1, 1, 0, 0, 0, 1, 0),
            )
            val out = FloatArray(6 * (GRID + 1) * (GRID + 1) * 3)
            var k = 0
            for (f in sides) for (j in 0..GRID) for (i in 0..GRID) {
                val u = tan((i / GRID.toFloat() * 2 - 1) * PI.toFloat() / 4); val v = tan((j / GRID.toFloat() * 2 - 1) * PI.toFloat() / 4)
                val n = nrm(f[0] + f[3] * u + f[6] * v, f[1] + f[4] * u + f[7] * v, f[2] + f[5] * u + f[8] * v)
                n.copyInto(out, k); k += 3
            }
            out
        }
        private val MOTTLE = FloatArray(BALL.size / 3) { i ->
            val x = BALL[i * 3]; val y = BALL[i * 3 + 1]; val z = BALL[i * 3 + 2]
            1 + .13f * sin(x * 7 + z * 5) * sin(z * 9 - y * 6 + 1) - .10f * smooth(.2f, -1f, z)
        }
    }
}
