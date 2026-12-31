package io.github.langkurst.ruru.ui.dance

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Big-endian numbers out of a file, as Gorbert's files hold them. */
private class Reader(private val data: ByteArray, private var at: Int) {
    fun u8() = data[at++].toInt() and 255
    fun i8() = data[at++].toInt()
    fun u16() = (u8() shl 8) or u8()
    fun i16() = u16().toShort().toInt()
    fun f32() = Float.fromBits((u16() shl 16) or u16())
}

private fun named(data: ByteArray, name: String) = require(data.size > name.length && name.indices.all { data[it].toInt() == name[it].code }) { "not a $name file" }

/**
 * Gorbert as he stands: body, clothes and bones, as art's app_pack.py wrote them (its first lines give the layout). A corner is a place on him and
 * hangs on up to four bones. A point is a corner with a place in the picture, so a corner on a seam is two points. Triangles are three points.
 */
internal class GorbertLook(data: ByteArray) {
    val corners: Int
    val points: Int
    val triangles: Int
    val bones: Int
    val rest: FloatArray
    val bone: IntArray
    val share: FloatArray
    /** Corners that are shaded as one: the same place on him, whatever the picture says. */
    val group: IntArray
    val corner: IntArray
    /** Where a point is in the picture, 0 to 1 across and down. */
    val uv: FloatArray
    val tri: ShortArray
    /** How much nearer a triangle counts in the queue, so the beak, belt and collar paint over what they sit on. */
    val step: FloatArray
    /** Points of the flat parts (chain, buckle, buttons), which are not shaded. */
    val flat: BooleanArray

    init {
        named(data, "GORBL1")
        val r = Reader(data, 6)
        corners = r.u16(); points = r.u16(); triangles = r.u16(); bones = r.u8()
        rest = FloatArray(corners * 3) { r.i16() / 8000f }
        bone = IntArray(corners * 4) { r.u8() }
        share = FloatArray(corners * 4) { r.u8() / 255f }
        group = IntArray(corners) { r.u16() }
        corner = IntArray(points) { r.u16() }
        uv = FloatArray(points * 2) { r.u16() / 65535f }
        tri = ShortArray(triangles * 3) { r.u16().toShort() }
        step = FloatArray(triangles) { r.i8() / 380f }
        flat = BooleanArray(points)
        for (k in 0 until triangles) if (r.u8() != 0) for (i in 0..2) flat[tri[k * 3 + i].toInt() and 0xFFFF] = true
        require(bone.all { it < bones } && corner.all { it < corners } && group.all { it < corners } && tri.all { (it.toInt() and 0xFFFF) < points }) { "a number in the look points outside it" }
    }
}

/**
 * One of Gorbert's dances: how far each bone has moved from standing, 24 times a second. It is kept as a few whole-body movements and how much of
 * each a frame has, which is what makes the file small.
 */
internal class GorbertDance(data: ByteArray) {
    val loops: Boolean
    val frames: Int
    val fps: Float
    val bpm: Float
    val bones: Int
    private val movements: Int
    private val rest: FloatArray
    private val shape: FloatArray
    private val track: FloatArray

    init {
        named(data, "GORBD1")
        val r = Reader(data, 6)
        loops = r.u8() != 0; frames = r.u16(); fps = r.f32(); bpm = r.f32(); bones = r.u8(); movements = r.u8()
        val m = bones * 12
        rest = FloatArray(m) { r.i16() / 4096f }
        val size = FloatArray(movements) { r.f32() }
        shape = FloatArray(movements * m) { r.i8() / 127f }
        // Each number is the change since the frame before, and the sum wraps round like the 16 bits it was packed in.
        val sum = ShortArray(movements)
        track = FloatArray(frames * movements) { i -> val k = i % movements; sum[k] = (sum[k] + r.i16()).toShort(); sum[k] / 32767f * size[k] }
        require(frames > 0 && bones > 0) { "an empty dance" }
    }

    /** The bones at frame [at], which may fall between two frames: a smooth curve runs through four of them. [out] holds twelve numbers a bone. */
    fun pose(at: Float, out: FloatArray) {
        val i = floor(at).toInt(); val u = at - i
        fun frame(j: Int) = (if (loops) j.mod(frames) else j.coerceIn(0, frames - 1)) * movements
        val a = frame(i - 1); val b = frame(i); val c = frame(i + 1); val e = frame(i + 2)
        val ca = u * (-.5f + u * (1 - .5f * u)); val cb = 1 + u * u * (-2.5f + 1.5f * u); val cc = u * (.5f + u * (2 - 1.5f * u)); val ce = u * u * (-.5f + .5f * u)
        val m = bones * 12
        rest.copyInto(out, 0, 0, m)
        for (k in 0 until movements) {
            val g = track[a + k] * ca + track[b + k] * cb + track[c + k] * cc + track[e + k] * ce
            if (g > -1e-6f && g < 1e-6f) continue
            val q = k * m
            for (j in 0 until m) out[j] += g * shape[q + j]
        }
    }
}

/**
 * Gorbert, drawn from a [GorbertLook] and the bones of a [GorbertDance]: [draw] moves the corners, lists the triangles from the farthest to the
 * nearest and gives each point its place on the screen, its place in the picture and how bright it is. The picture holds his colours, so the painter
 * only multiplies the two. The lens, eye height and tilt are the old goose's, so he stands in the same place on the dial.
 * Not safe to share between threads.
 */
internal class GorbertModel(private val look: GorbertLook, private val pictureWidth: Int, private val pictureHeight: Int) {
    private val at = FloatArray(look.corners * 3)
    private val sx = FloatArray(look.corners)
    private val sy = FloatArray(look.corners)
    private val facing = FloatArray(look.corners * 3)
    private val light = IntArray(look.corners)
    private val shelf = IntArray(SHELVES)
    private val next = IntArray(look.triangles)
    private val where = IntArray(look.triangles)
    private val low = (0 until look.corners).filter { look.rest[it * 3 + 2] < LOW }.toIntArray()
    private val faces = BooleanArray(look.triangles)

    /** The triangle across each side of each triangle: [EDGE] where he ends (an open edge of his clothes), [MANY] where more than two meet. */
    private val across = IntArray(look.triangles * 3) { EDGE }

    init {
        val first = HashMap<Long, Int>()
        for (side in across.indices) {
            val k = side / 3; val i = side % 3
            val a = look.corner[look.tri[k * 3 + i].toInt() and 0xFFFF]; val b = look.corner[look.tri[k * 3 + (i + 1) % 3].toInt() and 0xFFFF]
            val key = min(a, b).toLong() shl 32 or max(a, b).toLong()
            val other = first[key]
            when {
                other == null -> first[key] = side
                across[other] == EDGE -> { across[other] = k; across[side] = other / 3 }
                else -> { across[other] = MANY; across[side] = MANY }
            }
        }
    }

    /** Where his feet are, left to right, in units: the shadow follows it. */
    var lean = 0f
        private set

    /** How far the lower foot is off the floor, 0 to 1: the shadow fades with it. */
    var lift = 0f
        private set

    val bones get() = look.bones

    /** Room for every point, and for a soft edge on every side of every triangle, which is more than a frame can need. */
    fun mesh() = Mesh(look.points + look.triangles * 6, look.triangles * 3 * 7)

    /**
     * Lists him with his [bones] moved (twelve numbers each, from [GorbertDance.pose]), [unit] pixels to one unit, feet round the point 0, 0, into [out].
     * [fine] also softens the edges inside his outline, where one part of him lies over another, for about twice the triangles.
     */
    fun draw(bones: FloatArray, unit: Float, out: Mesh, fine: Boolean = true) {
        place(bones)
        queue()
        shade()
        for (p in 0 until look.points) {
            val c = look.corner[p]
            out.pos[p * 2] = sx[c] * unit
            out.pos[p * 2 + 1] = -sy[c] * unit
            out.uv[p * 2] = look.uv[p * 2] * pictureWidth
            out.uv[p * 2 + 1] = look.uv[p * 2 + 1] * pictureHeight
            out.color[p] = if (look.flat[p]) FLAT else light[c]
        }
        list(out, fine)
        var x = 0f; var floor = Float.MAX_VALUE
        for (c in low) { x += at[c * 3]; floor = min(floor, at[c * 3 + 2]) }
        lean = if (low.isEmpty()) 0f else x / low.size
        lift = if (low.isEmpty()) 0f else (floor / LOW).coerceIn(0f, 1f)
    }

    /** Moves each corner by the bones it hangs on. A bone's twelve numbers are how far it has turned and moved from standing. */
    private fun place(r: FloatArray) {
        val x = look.rest; val bone = look.bone; val share = look.share
        for (i in 0 until look.corners) {
            val px = x[i * 3]; val py = x[i * 3 + 1]; val pz = x[i * 3 + 2]
            var a = 0f; var b = 0f; var c = 0f
            for (j in i * 4 until i * 4 + 4) {
                val w = share[j]
                if (w == 0f) continue
                val q = bone[j] * 12
                a += w * (px * r[q] + py * r[q + 3] + pz * r[q + 6] + r[q + 9])
                b += w * (px * r[q + 1] + py * r[q + 4] + pz * r[q + 7] + r[q + 10])
                c += w * (px * r[q + 2] + py * r[q + 5] + pz * r[q + 8] + r[q + 11])
            }
            at[i * 3] = px + a; at[i * 3 + 1] = py + b; at[i * 3 + 2] = pz + c
        }
    }

    /** Places on the screen, the way each group of corners faces, and the triangles that face us, sorted onto shelves by how far away they are. */
    private fun queue() {
        val tri = look.tri; val corner = look.corner; val group = look.group
        for (i in 0 until look.corners) {
            val y = at[i * 3 + 1]; val s = LENS / (LENS + y)
            sx[i] = at[i * 3] * s
            sy[i] = (at[i * 3 + 2] - EYE) * s + EYE + y * TILT
        }
        facing.fill(0f); shelf.fill(-1)
        for (k in 0 until look.triangles) {
            val a = corner[tri[k * 3].toInt() and 0xFFFF]; val b = corner[tri[k * 3 + 1].toInt() and 0xFFFF]; val c = corner[tri[k * 3 + 2].toInt() and 0xFFFF]
            val ux = at[b * 3] - at[a * 3]; val uy = at[b * 3 + 1] - at[a * 3 + 1]; val uz = at[b * 3 + 2] - at[a * 3 + 2]
            val vx = at[c * 3] - at[a * 3]; val vy = at[c * 3 + 1] - at[a * 3 + 1]; val vz = at[c * 3 + 2] - at[a * 3 + 2]
            val nx = uy * vz - uz * vy; val ny = uz * vx - ux * vz; val nz = ux * vy - uy * vx
            facing[group[a] * 3] += nx; facing[group[a] * 3 + 1] += ny; facing[group[a] * 3 + 2] += nz
            facing[group[b] * 3] += nx; facing[group[b] * 3 + 1] += ny; facing[group[b] * 3 + 2] += nz
            facing[group[c] * 3] += nx; facing[group[c] * 3 + 1] += ny; facing[group[c] * 3 + 2] += nz
            faces[k] = (sx[b] - sx[a]) * (sy[c] - sy[a]) - (sy[b] - sy[a]) * (sx[c] - sx[a]) > 0
            if (!faces[k]) continue
            val depth = (at[a * 3 + 1] + at[b * 3 + 1] + at[c * 3 + 1]) / 3 - look.step[k]
            val h = ((depth + 2) / 4 * SHELVES).toInt().coerceIn(0, SHELVES - 1)
            where[k] = h
            next[k] = shelf[h]; shelf[h] = k
        }
    }

    /**
     * The triangles from the farthest to the nearest. Where he ends, a strip about a pixel wide fades out straight after the triangle it belongs
     * to: a triangle's own edge is a staircase. With [fine] the same strip follows every side whose neighbour is farther away, because another
     * part of him (his neck over his collar, a hand over a trouser leg) may have been painted between the two, and then that side shows too.
     */
    private fun list(out: Mesh, fine: Boolean) {
        val tri = look.tri
        var vertex = look.points; var m = 0
        for (h in SHELVES - 1 downTo 0) {
            var k = shelf[h]
            while (k >= 0) {
                out.index[m++] = tri[k * 3]; out.index[m++] = tri[k * 3 + 1]; out.index[m++] = tri[k * 3 + 2]
                for (i in 0..2) {
                    val other = across[k * 3 + i]
                    if (other == MANY || (other >= 0 && faces[other] && (!fine || where[other] <= where[k]))) continue
                    val a = tri[k * 3 + i].toInt() and 0xFFFF; val b = tri[k * 3 + (i + 1) % 3].toInt() and 0xFFFF; val c = tri[k * 3 + (i + 2) % 3].toInt() and 0xFFFF
                    val ax = out.pos[a * 2]; val ay = out.pos[a * 2 + 1]; val bx = out.pos[b * 2]; val by = out.pos[b * 2 + 1]
                    var ox = by - ay; var oy = ax - bx
                    val long = sqrt(ox * ox + oy * oy)
                    if (long < 1e-3f) continue
                    // Away from the triangle's third point.
                    val side = if (ox * (out.pos[c * 2] - ax) + oy * (out.pos[c * 2 + 1] - ay) > 0) -SOFT / long else SOFT / long
                    ox *= side; oy *= side
                    out.pos[vertex * 2] = ax + ox; out.pos[vertex * 2 + 1] = ay + oy; out.uv[vertex * 2] = out.uv[a * 2]; out.uv[vertex * 2 + 1] = out.uv[a * 2 + 1]
                    out.color[vertex] = out.color[a] and 0xFFFFFF
                    out.pos[vertex * 2 + 2] = bx + ox; out.pos[vertex * 2 + 3] = by + oy; out.uv[vertex * 2 + 2] = out.uv[b * 2]; out.uv[vertex * 2 + 3] = out.uv[b * 2 + 1]
                    out.color[vertex + 1] = out.color[b] and 0xFFFFFF
                    out.index[m++] = a.toShort(); out.index[m++] = b.toShort(); out.index[m++] = vertex.toShort()
                    out.index[m++] = b.toShort(); out.index[m++] = (vertex + 1).toShort(); out.index[m++] = vertex.toShort()
                    vertex += 2
                }
                k = next[k]
            }
        }
        out.filled(vertex, m)
    }

    /** One brightness a corner, never above 1: soft light from the upper left and a thin rim. */
    private fun shade() {
        for (i in 0 until look.corners) {
            val g = look.group[i] * 3
            val long = sqrt(facing[g] * facing[g] + facing[g + 1] * facing[g + 1] + facing[g + 2] * facing[g + 2]).let { if (it == 0f) 1f else it }
            val x = facing[g] / long; val y = facing[g + 1] / long; val z = facing[g + 2] / long
            val k = ((x * -.4496f - y * .7194f + z * .5296f) * .62f + .38f).coerceIn(0f, 1f)
            val r = (1 + y).coerceIn(0f, 1f)
            light[i] = grey(min(1f, (.5f + .62f * k + .1f * max(0f, z) + .16f * r * r * r) / 1.15f))
        }
    }

    /** For tests: where corner [i] is after the last [draw]. */
    internal fun placeOf(i: Int) = at[i]

    companion object {
        private const val SHELVES = 1024
        private const val LENS = 9.3f
        private const val EYE = 1.6f
        private const val TILT = .06f
        private const val LOW = .35f
        private const val SOFT = 1.3f
        private const val EDGE = -1
        private const val MANY = -2
        private fun grey(v: Float): Int { val g = (v * 255 + .5f).toInt().coerceIn(0, 255); return (0xFF shl 24) or (g shl 16) or (g shl 8) or g }
        private val FLAT = grey(.93f)
    }
}

/** What the goose is doing. [dance] is the dance that fits the song, [full] whether to dance all of it instead of a move now and then. Asleep wins. */
internal data class Act(val music: Boolean = false, val dance: String? = null, val full: Boolean = false, val asleep: Boolean = false, val calm: Boolean = false, val aware: Boolean = false)

/** Gorbert's moves. [standing], [listening], [disco] and [sleeping] loop; [nodOff] plays once, from standing to asleep. */
internal class GorbertMoves(val standing: GorbertDance, val listening: GorbertDance, val disco: GorbertDance, val nodOff: GorbertDance, val sleeping: GorbertDance)

/**
 * Chooses what Gorbert does and how far through it he is, and leaves his bones in [pose]. With no music he stands. With music he listens, and dances
 * the disco when the song has a dance, in stretches or all the time. Away, he nods off once and then sleeps. Changing from one move to the next, he
 * goes from the pose he was in to the new move over [MELT] seconds, which is also what shuts and opens his eyes.
 */
internal class GorbertDancer(private val moves: GorbertMoves) {
    val pose = FloatArray(moves.disco.bones * 12).also { moves.standing.pose(0f, it) }
    private val held = FloatArray(pose.size)
    private var now = STAND
    private var clock = 0f
    private var since = MELT
    private var song = 0f
    private var started = false

    /** What he is doing, for tests. Nodding off and sleeping are both [ASLEEP]. */
    val move get() = if (now == NOD) ASLEEP else now

    /** Moves on by [seconds]. */
    fun step(seconds: Float, act: Act) {
        song = if (act.music) song + seconds else 0f
        val beats = beatsASecond(act)
        val want = when {
            // The nod-off plays once, then he sleeps.
            act.asleep -> if (now == ASLEEP || now == NOD && clock >= moves.nodOff.frames / moves.nodOff.fps) ASLEEP else NOD
            !act.music -> STAND
            act.dance == null -> LISTEN
            act.full -> DANCE
            // Mostly he listens. One stretch of dancing after a while, then not again for some time.
            (song * beats).mod(BETWEEN) in FIRST..<FIRST + MOVE -> DANCE
            else -> LISTEN
        }
        // Opened on someone already away: asleep at once, not nodding off again.
        if (!started) { started = true; now = if (want == NOD) ASLEEP else want; since = MELT; clock = 0f }
        else if (want != now) { pose.copyInto(held); now = want; since = 0f; clock = 0f }
        clock += seconds; since += seconds
        write(now, clock, beats, pose)
        if (since < MELT) {
            val t = since / MELT; val e = t * t * (3 - 2 * t)
            for (i in pose.indices) pose[i] = held[i] + (pose[i] - held[i]) * e
        }
    }

    /** Gorbert standing, or asleep, without moving: for reduced motion. */
    fun still(act: Act) {
        started = false
        step(0f, act.copy(music = false))
        started = false
    }

    /** The beat he keeps: that of the dance that fits the song, or the one his moves were made at. A fast one is halved, so he never has to rush. */
    private fun beatsASecond(act: Act) = (act.dance?.let { TEMPO[it]?.toFloat() } ?: moves.listening.bpm).let { if (it > 145) it / 2 else it } / 60

    private fun write(id: String, seconds: Float, beats: Float, out: FloatArray) = when (id) {
        // Made to a beat, twelve frames to each, so they follow any tempo.
        DANCE -> moves.disco.let { it.pose(seconds * beats * it.fps * 60 / it.bpm, out) }
        LISTEN -> moves.listening.let { it.pose(seconds * beats * it.fps * 60 / it.bpm, out) }
        // These go by the clock, whatever the music.
        NOD -> moves.nodOff.pose(seconds * moves.nodOff.fps, out)
        ASLEEP -> moves.sleeping.pose(seconds * moves.sleeping.fps, out)
        else -> moves.standing.pose(seconds * moves.standing.fps, out)
    }

    companion object {
        const val STAND = "stand"
        const val LISTEN = "listen"
        const val DANCE = "dance"
        const val ASLEEP = "asleep"
        private const val NOD = "nod"
        const val MELT = .45f
        private const val BETWEEN = 48f
        private const val FIRST = 16f
        private const val MOVE = 8f
    }
}
