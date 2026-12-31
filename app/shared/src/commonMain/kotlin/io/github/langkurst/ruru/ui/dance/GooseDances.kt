package io.github.langkurst.ruru.ui.dance

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin

/** The places in a pose. One unit is a third of the goose's height; angles are radians, wings 0 straight out and up from there. */
internal object Pose {
    const val X = 0; const val Y = 1; const val DIP = 2; const val TWIST = 3
    const val L = 4; const val L_BEND = 5; const val L_FORE = 6; const val R = 7; const val R_BEND = 8; const val R_FORE = 9
    const val L_LIFT = 10; const val L_X = 11; const val L_Y = 12; const val R_LIFT = 13; const val R_X = 14; const val R_Y = 15
    const val HEAD_X = 16; const val HEAD_Y = 17; const val HEAD_Z = 18; const val HEAD_TURN = 19
    const val COUNT = 20
}

private const val DOWN = -.62f
private const val LIMP = -.86f

/** Wings hanging, both feet on the floor. */
internal fun stand(q: FloatArray) { q.fill(0f); q[Pose.L] = DOWN; q[Pose.R] = DOWN; q[Pose.L_BEND] = LIMP; q[Pose.R_BEND] = LIMP }

private const val TAU = 2 * PI.toFloat()
private fun wave(turns: Float) = sin(TAU * turns)
private fun smooth(a: Float, b: Float, x: Float): Float { val t = ((x - a) / (b - a)).coerceIn(0f, 1f); return t * t * (3 - 2 * t) }
/** 1 on the beat, 0 half way to the next. */
private fun hit(beat: Float) = abs(cos(PI.toFloat() * beat)).pow(1.6f)
/** From one side to the other, one a beat: there early, then held. */
private fun sides(beat: Float, quick: Float = .5f): Float { val n = floor(beat).toInt(); val to = if (n % 2 == 0) 1f else -1f; return to * (2 * smooth(0f, quick, beat - n) - 1) }
/** A small jump over the first [part] of the beat. */
private fun hop(beat: Float, part: Float = .55f): Float { val t = beat - floor(beat); return if (t < part) sin(PI.toFloat() * t / part) else 0f }
private fun FloatArray.wing(left: Boolean, angle: Float, bend: Float, fore: Float = 0f) { val i = if (left) Pose.L else Pose.R; this[i] = angle; this[i + 1] = bend; this[i + 2] = fore }
private fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t

/**
 * A dance: [beats] long, then it starts again. [move] writes the pose at a beat over a standing goose. The head is never touched, which is the joke:
 * whatever the body does, the face has nothing to do with it.
 */
internal class GooseDance(val id: String, val bpm: Int, val beats: Int, private val move: FloatArray.(Float) -> Unit) {
    fun pose(beat: Float, out: FloatArray) { stand(out); out.move(beat.mod(beats.toFloat())) }
}

/** What it does most of the time while music plays: listens, knees going, one foot tapping. Real people hardly do more. */
internal val LISTEN = GooseDance("listen", 112, 16) { b ->
    this[Pose.DIP] = .055f * hit(b)
    this[Pose.X] = .07f * wave(b / 8)
    val left = b >= 8
    this[if (left) Pose.L_LIFT else Pose.R_LIFT] = .085f * (1 - hit(b)) * smooth(0f, .5f, b.mod(8f)) * (1 - smooth(7.5f, 8f, b.mod(8f)))
}

internal val GOOSE_DANCES: List<GooseDance> = listOf(
    // Step to the side, touch, both wings swinging over; then two beats of wings in the air, as if someone had told it to.
    GooseDance("pop", 116, 16) { b ->
        val s = sides(b); val up = smooth(5.8f, 6.2f, b.mod(8f)) * (1 - smooth(7.6f, 8f, b.mod(8f)))
        this[Pose.X] = .40f * s; this[Pose.DIP] = .10f * hit(b) - .05f * up; this[Pose.TWIST] = .28f * s
        val n = floor(b).toInt() % 2
        this[if (n == 0) Pose.L_LIFT else Pose.R_LIFT] = .20f * hop(b); this[if (n == 0) Pose.L_X else Pose.R_X] = (if (n == 0) .12f else -.12f) * hop(b)
        wing(true, mix(-.05f + .4f * s, 1.10f + .12f * wave(b), up), mix(-.45f, .10f, up)); wing(false, mix(-.05f - .4f * s, 1.10f - .12f * wave(b), up), mix(-.45f, .10f, up))
    },
    // The body goes round under the head like something in a washing machine.
    GooseDance("house", 124, 16) { b ->
        val r = smooth(7.6f, 8.2f, b) * (1 - smooth(15.5f, 16f, b)); val s = sides(b)
        this[Pose.X] = mix(.34f * s, .50f * wave(b), r); this[Pose.Y] = mix(-.16f * wave(b), .32f * cos(TAU * b), r)
        this[Pose.DIP] = .10f * hit(b) + .06f * r; this[Pose.TWIST] = mix(.35f * s, .5f * wave(b + .16f), r)
        val step = mix(wave(b / 2), wave(b), r)
        this[Pose.L_LIFT] = .19f * max(0f, step); this[Pose.R_LIFT] = .19f * max(0f, -step)
        val f = wave(b * 2)
        wing(true, mix(-.30f + .35f * wave(b / 2), .35f + .75f * f, r), mix(-.7f, .5f * wave(2 * b - .17f), r)); wing(false, mix(-.30f - .35f * wave(b / 2), .35f - .75f * f, r), mix(-.7f, -.5f * wave(2 * b - .17f), r))
    },
    // One wing to the ceiling, then back to its hip. Four times a side, with great care.
    GooseDance("disco", 118, 16) { b ->
        val left = b.mod(8f) >= 4; val side = if (left) -1f else 1f; val t = b.mod(2f); val high = smooth(0f, .38f, t) * (1 - smooth(1f, 1.38f, t))
        val come = smooth(0f, .35f, b.mod(4f)) * (1 - smooth(3.65f, 4f, b.mod(4f)))
        this[Pose.X] = side * mix(.26f, -.40f, high) * come; this[Pose.DIP] = mix(.13f, .0f, high) + .05f * hit(b); this[Pose.TWIST] = side * mix(-.45f, .30f, high) * come
        wing(left, mix(DOWN, mix(-.15f, .92f, high), come), mix(LIMP, mix(-1.55f, .05f, high), come))
        wing(!left, mix(DOWN, -.15f, come), mix(LIMP, -1.55f, come))
        this[if (left) Pose.L_LIFT else Pose.R_LIFT] = .14f * hop(b, .4f) * come; this[if (left) Pose.L_X else Pose.R_X] = side * .16f * high * come
    },
    // Low, late and heavy, one wing up patting the air.
    GooseDance("hiphop", 92, 16) { b ->
        val s = sides(b / 2, .55f); val flip = b >= 8; val pat = hit(b)
        this[Pose.X] = .38f * s; this[Pose.DIP] = .12f + .15f * pat + .05f * hit(2 * b); this[Pose.TWIST] = .40f * s; this[Pose.Y] = -.10f * pat
        val change = smooth(0f, .5f, b.mod(8f)) * (1 - smooth(7.5f, 8f, b.mod(8f)))
        // The wing on the side the body goes to is lifted a little, or the belly would hide it.
        val l = -.36f - .1f * s; val r = -.36f + .1f * s
        wing(flip, mix(if (flip) l else r, .72f - .34f * pat, change), mix(LIMP, .42f, change), .25f * change); wing(!flip, if (flip) r else l, LIMP)
        val n = floor(b / 2).toInt() % 2
        this[if (n == 0) Pose.L_LIFT else Pose.R_LIFT] = .13f * hop(b / 2, .3f); this[Pose.L_X] = -.10f; this[Pose.R_X] = .10f
    },
    // The feet run and get nowhere. Everything above them is only shaken by it.
    GooseDance("dnb", 174, 16) { b ->
        val kick = b.mod(8f) >= 6
        this[Pose.L_LIFT] = .26f * max(0f, wave(b / 2)).pow(.8f); this[Pose.R_LIFT] = .26f * max(0f, -wave(b / 2)).pow(.8f)
        this[Pose.L_X] = -.20f * max(0f, wave(b / 2)); this[Pose.R_X] = .20f * max(0f, -wave(b / 2)); this[Pose.L_Y] = -.18f * max(0f, wave(b / 2)); this[Pose.R_Y] = -.18f * max(0f, -wave(b / 2))
        this[Pose.X] = .20f * wave(b / 2 + .25f) + .16f * wave(b / 8); this[Pose.DIP] = .06f + .09f * hit(b); this[Pose.TWIST] = .24f * wave(b / 2 + .1f)
        val w = if (kick) smooth(6f, 6.4f, b.mod(8f)) * (1 - smooth(7.6f, 8f, b.mod(8f))) else 0f
        wing(true, mix(-.20f + .22f * wave(b / 2), .55f + .5f * wave(b), w), mix(-1.25f, .1f, w)); wing(false, mix(-.20f - .22f * wave(b / 2), .55f - .5f * wave(b), w), mix(-1.25f, .1f, w))
    },
    // A kick a beat, straight out in front, leaning back from it. Hands in fists it does not have.
    GooseDance("hardstyle", 150, 16) { b ->
        val n = floor(b).toInt() % 2; val k = hop(b, .86f).pow(.7f); val s = if (n == 0) 1f else -1f; val spin = smooth(11.7f, 12.3f, b) * (1 - smooth(15.5f, 16f, b))
        this[if (n == 0) Pose.L_LIFT else Pose.R_LIFT] = .40f * k; this[if (n == 0) Pose.L_Y else Pose.R_Y] = -.42f * k; this[if (n == 0) Pose.L_X else Pose.R_X] = -s * .10f * k
        this[Pose.X] = .20f * s * k + .22f * spin * wave(b / 2); this[Pose.Y] = .16f * k; this[Pose.DIP] = .10f * (1 - k) - .06f * k; this[Pose.TWIST] = -.42f * s * k
        wing(n == 0, mix(-.45f, .30f, k), mix(-.9f, -.25f, k), .35f * k); wing(n != 0, mix(-.45f, -.75f, k), -.9f)
        if (spin > 0) { this[Pose.L] = mix(this[Pose.L], .95f + .2f * wave(b), spin); this[Pose.R] = mix(this[Pose.R], .95f - .2f * wave(b), spin); this[Pose.L_BEND] = mix(this[Pose.L_BEND], .1f, spin); this[Pose.R_BEND] = mix(this[Pose.R_BEND], .1f, spin) }
    },
    // Headbanging, done by the rest of the body: the head is what stays out of it.
    GooseDance("metal", 140, 16) { b ->
        val r = smooth(7.7f, 8.3f, b) * (1 - smooth(15.5f, 16f, b)); val bang = cos(TAU * b / 2 * 2)
        this[Pose.L_X] = -.17f; this[Pose.R_X] = .17f
        this[Pose.Y] = mix(-.34f * bang, .34f * cos(TAU * b / 2), r); this[Pose.X] = .46f * wave(b / 2) * r; this[Pose.DIP] = .12f + .12f * bang * (1 - r); this[Pose.TWIST] = .3f * wave(b / 2 + .2f) * r
        val shake = .10f * wave(b * 2)
        wing(true, mix(1.02f + shake, .15f, r), mix(.18f, -1.1f, r), .1f); wing(false, mix(1.02f - shake, -.40f + .45f * wave(b * 2), r), mix(.18f, -1.0f, r), mix(.1f, .55f, r))
    },
    // Nearly nothing. After a while one wing goes up, stays there, and comes down again. No reason is given.
    GooseDance("lofi", 78, 16) { b ->
        this[Pose.X] = .17f * wave(b / 4); this[Pose.DIP] = .035f + .05f * hit(b / 2); this[Pose.TWIST] = .13f * wave(b / 4 - .1f)
        val up = smooth(8f, 10f, b) * (1 - smooth(13f, 15f, b))
        wing(false, mix(DOWN, .85f, up) + .05f * wave(b / 4), mix(LIMP, .25f, up)); wing(true, DOWN + .05f * wave(b / 4), LIMP)
        this[Pose.L_LIFT] = .06f * (1 - hit(b)) * smooth(0f, 1f, b) * (1 - smooth(6f, 7f, b))
    },
)

private val BY_ID = (GOOSE_DANCES + LISTEN).associateBy { it.id }
internal fun gooseDance(id: String): GooseDance = BY_ID[id] ?: LISTEN

/** Hanging about for [t] seconds: breathing, now and then a slow look to one side, and back. */
internal fun idle(t: Float, q: FloatArray) {
    stand(q)
    q[Pose.DIP] = .014f * wave(t / 4.2f)
    q[Pose.X] = .05f * smooth(5f, 5.8f, t.mod(23f)) * (1 - smooth(16f, 16.8f, t.mod(23f)))
    val a = t.mod(23f)
    q[Pose.HEAD_TURN] = .85f * smooth(6f, 6.7f, a) * (1 - smooth(9.4f, 9.7f, a)) - .85f * smooth(17f, 17.7f, a) * (1 - smooth(20.4f, 20.7f, a))
}

/** Asleep for [t] seconds, with its eyes open. The neck slowly gives way, and it catches itself. */
internal fun asleep(t: Float, q: FloatArray) {
    stand(q)
    val a = t.mod(9f); val sink = smooth(0f, 6.6f, a) * (1 - smooth(6.9f, 7.15f, a))
    q[Pose.DIP] = .02f * wave(t / 4.5f)
    q[Pose.HEAD_Z] = -.10f - .34f * sink; q[Pose.HEAD_Y] = -.16f * sink; q[Pose.HEAD_X] = .12f * sink
}
