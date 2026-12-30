package io.github.langkurst.ruru.ui.dance

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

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
 * The goose: one smooth lump, two beads, a beak and headphones, about 3,900 triangles. [data] is what art/goose/export.py wrote. [draw] bends it for a
 * [Pose] and lists the triangles from the farthest to the nearest, so nothing can cut through anything else. The head stays where it is while the body
 * moves under it, the way a real goose holds its head still. The light is a picture of a clay ball, read by the direction each point faces.
 * Not safe to share between threads.
 */
internal class GooseModel(data: ByteArray) {
    private val kind: ByteArray // which limb a point hangs on
    private val glossy: BooleanArray
    private val rest: FloatArray
    private val tone: IntArray
    private val tri: ShortArray
    private val near: FloatArray // how much nearer a triangle counts: the face sits on the head
    private val behind: BooleanArray // wings, legs and ear pads go in behind the body, so where they meet it the edge is the body's own and clean
    private val edges: IntArray // two points and the two triangles that share them
    val points: Int
    val triangles: Int

    init {
        var at = 0
        fun u8() = data[at++].toInt() and 255
        fun u16() = (u8() shl 8) or u8()
        require(data.decodeToString(0, 6) == "GOOSE1") { "not a goose" }
        at = 6
        val parts = u8()
        val k = ArrayList<Byte>(); val g = ArrayList<Boolean>(); val v = ArrayList<Float>(); val c = ArrayList<Int>(); val t = ArrayList<Short>(); val n = ArrayList<Float>(); val h = ArrayList<Boolean>()
        repeat(parts) {
            val limb = u8(); val shine = u8() == 1
            val r = u8(); val gr = u8(); val b = u8()
            val points = u16(); val faces = u16(); val first = k.size
            repeat(points * 3) { v += u16().toShort() / 8000f }
            repeat(points) {
                // Where little light reaches, the clay turns warm and dark instead of grey.
                val open = if (shine) 1f else min(1f, .16f + .92f * u8Of(data, at)); at++
                fun mix(x: Int, dark: Float) = (x * (dark + (1 - dark) * open)).toInt().coerceIn(0, 255)
                c += (255 shl 24) or (mix(r, .30f) shl 16) or (mix(gr, .15f) shl 8) or mix(b, .11f)
                k += limb.toByte(); g += shine
            }
            val leg = (limb == FOOT_L || limb == FOOT_R) && (first until k.size).any { v[it * 3 + 2] > .3f }
            repeat(faces) {
                repeat(3) { t += (u16() + first).toShort() }
                h += limb == WING_L || limb == WING_R || leg || (limb == HEAD && !shine && r < 90)
                n += if (limb == HEAD && (shine || (r > 200 && gr > 120))) .10f else 0f
            }
        }
        kind = k.toByteArray(); glossy = g.toBooleanArray(); rest = v.toFloatArray(); tone = c.toIntArray(); tri = t.toShortArray(); near = n.toFloatArray(); behind = h.toBooleanArray()
        points = kind.size; triangles = tri.size / 3
        val open = HashMap<Int, Int>(); val e = ArrayList<Int>()
        for (f in 0 until triangles) for (i in 0..2) {
            val a = tri[f * 3 + i].toInt(); val b = tri[f * 3 + (i + 1) % 3].toInt()
            val other = open.remove(b * points + a)
            if (other == null) open[a * points + b] = f else { e += a; e += b; e += f; e += other }
        }
        edges = e.toIntArray()
    }

    private val p = FloatArray(points * 3)
    private val n = FloatArray(points * 3)
    private val depth = FloatArray(triangles)
    private val front = BooleanArray(triangles)
    private val count = IntArray(SHELVES * 2 + 1)
    private val order = IntArray(triangles)
    private val rim = IntArray(triangles * 3) { -1 }
    private val wingX = FloatArray(BENDS + 1)
    private val wingZ = FloatArray(BENDS + 1)

    /** Room for the triangles and the soft edge round them. */
    fun mesh() = Mesh(points + triangles * 2, triangles * 3 * 3)

    private fun smooth(a: Float, b: Float, x: Float): Float { val t = ((x - a) / (b - a)).coerceIn(0f, 1f); return t * t * (3 - 2 * t) }

    /** How much of the body's move reaches this height: nothing at the head and at the floor, all of it at the belly. */
    private fun sway(z: Float) = (1 - smooth(1.10f, 2.50f, z)) * smooth(0f, .62f, z)

    /** Moves the point [i] of [p], at rest at x, y, z, along with the body and the head. */
    private fun under(q: FloatArray, i: Int, x: Float, y: Float, z: Float) {
        val w = sway(z); val turn = q[Pose.TWIST] * w; val c = cos(turn); val s = sin(turn); val up = smooth(1.10f, 2.55f, z)
        p[i] = c * x - s * y + q[Pose.X] * w + q[Pose.HEAD_X] * up
        p[i + 1] = s * x + c * y + q[Pose.Y] * w + q[Pose.HEAD_Y] * up
        p[i + 2] = z - q[Pose.DIP] * w + q[Pose.HEAD_Z] * up
    }

    private fun bend(q: FloatArray) {
        val hc = cos(q[Pose.HEAD_TURN]); val hs = sin(q[Pose.HEAD_TURN])
        var last = -1
        for (v in 0 until points) {
            val i = v * 3; val x = rest[i]; val y = rest[i + 1]; val z = rest[i + 2]
            when (val limb = kind[v].toInt()) {
                BODY -> under(q, i, x, y, z)
                HEAD -> {
                    p[i] = hc * x - hs * y + q[Pose.HEAD_X]
                    p[i + 1] = hs * x + hc * y + q[Pose.HEAD_Y]
                    p[i + 2] = z + q[Pose.HEAD_Z]
                }
                WING_L, WING_R -> {
                    val side = if (limb == WING_L) -1f else 1f
                    val a = q[if (limb == WING_L) Pose.L else Pose.R]; val k = q[if (limb == WING_L) Pose.L_BEND else Pose.R_BEND]; val fore = q[if (limb == WING_L) Pose.L_FORE else Pose.R_FORE]
                    if (last != limb) {
                        last = limb
                        val step = WING / BENDS
                        wingX[0] = 0f; wingZ[0] = 0f
                        for (j in 0 until BENDS) { val at = a + k * (j + .5f) * step; wingX[j + 1] = wingX[j] + cos(at) * step; wingZ[j + 1] = wingZ[j] + sin(at) * step }
                    }
                    val l = x.coerceIn(0f, WING); val e = x - l; val at = a + k * l; val f = l / WING * BENDS; val j = f.toInt().coerceAtMost(BENDS - 1); val part = f - j
                    val along = wingX[j] + (wingX[j + 1] - wingX[j]) * part - sin(at) * z + e * cos(at)
                    val up = wingZ[j] + (wingZ[j + 1] - wingZ[j]) * part + cos(at) * z + e * sin(at)
                    under(q, i, side * .33f, .03f, 1.52f)
                    p[i] += side * along
                    p[i + 1] += y - (.12f + fore) * smooth(0f, 1f, l)
                    p[i + 2] += up
                }
                else -> {
                    val left = limb == FOOT_L
                    val low = smooth(.08f, .34f, z); val ground = 1 - low
                    under(q, i, x, y, z)
                    p[i] = x + (p[i] - x) * low + q[if (left) Pose.L_X else Pose.R_X] * ground
                    p[i + 1] = y + (p[i + 1] - y) * low + q[if (left) Pose.L_Y else Pose.R_Y] * ground
                    p[i + 2] = z + (p[i + 2] - z) * low + q[if (left) Pose.L_LIFT else Pose.R_LIFT] * (1 - .35f * low)
                }
            }
        }
    }

    /** Lists the goose for [q], standing with its feet round the point 0, 0, [unit] pixels to one unit (it is three units tall), into [out]. */
    fun draw(q: FloatArray, unit: Float, out: Mesh) {
        bend(q)
        n.fill(0f)
        var far = -9f; var close = 9f
        for (f in 0 until triangles) {
            val a = tri[f * 3] * 3; val b = tri[f * 3 + 1] * 3; val c = tri[f * 3 + 2] * 3
            val ux = p[b] - p[a]; val uy = p[b + 1] - p[a + 1]; val uz = p[b + 2] - p[a + 2]
            val vx = p[c] - p[a]; val vy = p[c + 1] - p[a + 1]; val vz = p[c + 2] - p[a + 2]
            val x = uy * vz - uz * vy; val y = uz * vx - ux * vz; val z = ux * vy - uy * vx
            n[a] += x; n[a + 1] += y; n[a + 2] += z; n[b] += x; n[b + 1] += y; n[b + 2] += z; n[c] += x; n[c + 1] += y; n[c + 2] += z
            depth[f] = (p[a + 1] + p[b + 1] + p[c + 1]) / 3 - near[f]
            if (depth[f] > far) far = depth[f]
            if (depth[f] < close) close = depth[f]
        }
        for (v in 0 until points) {
            val i = v * 3
            val s = LENS / (LENS + p[i + 1])
            out.pos[v * 2] = p[i] * s * unit
            out.pos[v * 2 + 1] = -((p[i + 2] - EYE) * s + EYE + p[i + 1] * TILT) * unit
            val long = max(1e-9f, sqrt(n[i] * n[i] + n[i + 1] * n[i + 1] + n[i + 2] * n[i + 2]))
            var nx = n[i] / long; var nz = n[i + 2] / long
            if (n[i + 1] > 0) { val flat = max(1e-6f, sqrt(nx * nx + nz * nz)); nx /= flat; nz /= flat }
            n[i] = nx; n[i + 2] = nz
            out.uv[v * 2] = PAD + (if (glossy[v]) TILE + 2 * PAD else 0) + (.5f + .485f * nx) * TILE
            out.uv[v * 2 + 1] = PAD + (.5f - .485f * nz) * TILE
            out.color[v] = tone[v]
        }
        count.fill(0)
        val wide = (SHELVES - 1) / max(1e-4f, far - close)
        fun shelf(f: Int) = ((far - depth[f]) * wide).toInt() + if (behind[f]) 0 else SHELVES
        for (f in 0 until triangles) {
            val a = tri[f * 3] * 2; val b = tri[f * 3 + 1] * 2; val c = tri[f * 3 + 2] * 2
            front[f] = (out.pos[b] - out.pos[a]) * (out.pos[c + 1] - out.pos[a + 1]) - (out.pos[b + 1] - out.pos[a + 1]) * (out.pos[c] - out.pos[a]) < 0
            if (front[f]) count[shelf(f) + 1]++
        }
        for (i in 1..SHELVES * 2) count[i] += count[i - 1]
        val shown = count[SHELVES * 2]
        for (f in 0 until triangles) if (front[f]) order[count[shelf(f)]++] = f
        // Where the goose ends, a strip one pixel wide fades out: a triangle's own edge is a staircase.
        for (e in edges.indices step 4) {
            val one = edges[e + 2]; val two = edges[e + 3]
            if (front[one] == front[two]) continue
            val f = if (front[one]) one else two
            var slot = f * 3
            while (slot < f * 3 + 2 && rim[slot] >= 0) slot++
            rim[slot] = e
        }
        var vertex = points; var corner = 0
        for (o in 0 until shown) {
            val f = order[o]
            out.index[corner++] = tri[f * 3]; out.index[corner++] = tri[f * 3 + 1]; out.index[corner++] = tri[f * 3 + 2]
            for (slot in f * 3..f * 3 + 2) {
                val e = rim[slot]
                if (e < 0) break
                rim[slot] = -1
                val a = edges[e]; val b = edges[e + 1]
                val from = vertex
                for (v in intArrayOf(a, b)) {
                    val nx = n[v * 3]; val ny = -n[v * 3 + 2]; val long = max(.2f, sqrt(nx * nx + ny * ny))
                    out.pos[vertex * 2] = out.pos[v * 2] + nx / long * SOFT; out.pos[vertex * 2 + 1] = out.pos[v * 2 + 1] + ny / long * SOFT
                    out.uv[vertex * 2] = out.uv[v * 2]; out.uv[vertex * 2 + 1] = out.uv[v * 2 + 1]
                    out.color[vertex] = tone[v] and 0xFFFFFF
                    vertex++
                }
                out.index[corner++] = a.toShort(); out.index[corner++] = b.toShort(); out.index[corner++] = from.toShort()
                out.index[corner++] = b.toShort(); out.index[corner++] = (from + 1).toShort(); out.index[corner++] = from.toShort()
            }
        }
        out.filled(vertex, corner)
    }

    companion object {
        /** The size of each ball in goose.webp, and the empty edge round it. */
        const val TILE = 128
        const val PAD = 2
        private const val BODY = 0
        private const val WING_L = 1
        private const val WING_R = 2
        private const val FOOT_L = 3
        private const val FOOT_R = 4
        private const val HEAD = 5
        private const val WING = 1.3f
        private const val BENDS = 16
        private const val SHELVES = 1024
        private const val LENS = 9.3f
        private const val EYE = 1.6f
        private const val TILT = .06f
        private const val SOFT = 1.3f
        private fun u8Of(data: ByteArray, at: Int) = (data[at].toInt() and 255) / 255f
    }
}
