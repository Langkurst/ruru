package io.github.langkurst.ruru.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * What the owl is doing all the time (docs/DESIGN.md, "Ruru the owl"). The mood sets the eyes, the headphones and the loop it moves in.
 * The numbers come from docs/DESIGN.md ("Ruru the owl"), and the shapes from the design source (art/owl/owl.py).
 */
enum class OwlMood {
    /** Open eyes, blinks now and then. The default. */
    Awake,

    /** Noise cancelling: eyes shut in a calm curve, slow breathing. */
    Quiet,

    /** Hear the world: one lid half down, looks around. */
    Aware,

    /** Immersion: bobs to the music. */
    Immersion,

    /** No headphones found: headphones off, eyes shut, breathing, small "z" marks rising. */
    Sleeping,

    /** Looking for or connecting to headphones: eyes sweep left and right. */
    Searching,

    /** Headphones connected but in standby or off the head: headphones on, eyes shut, "z" marks. */
    Asleep,
}

/** A short move on top of the mood. It ends by itself and the owl goes back to the mood. */
enum class OwlReaction(val durationMs: Int) {
    /** An upvote, a profile added. */
    Hop(HOP_MS),

    /** A favourite saved. */
    Squint(SQUINT_MS),

    /** A confirmed change. */
    Nod(NOD_MS),
}

/**
 * One frame of the owl: every number the drawing takes. Lengths are in units of the 400 x 400 design cell, angles in degrees.
 * Three eye shapes are drawn together, each as strong as its weight, so a change of eyes crosses over instead of jumping.
 */
data class OwlPose(
    /** Weight (0 to 1) of the open eyes: iris, pupil and glints. */
    val eyesOpen: Float = 1f,
    /** Weight of the shut eyes, a calm curve ("‿"). */
    val eyesClosed: Float = 0f,
    /** Weight of the happy eyes ("^"). */
    val eyesHappy: Float = 0f,
    /** How tall the happy eyes are; 0.7 is the squint. */
    val happyHeight: Float = 1f,
    /** -1 (looking left) to 1 (looking right); the pupils move up to 9 units. */
    val gazeX: Float = 0f,
    /** 0 (no lid) to 1 (the lid 24 units from the eye's centre, as in the aware picture). */
    val lidLeft: Float = 0f,
    val lidRight: Float = 0f,
    /** How far each brow is lifted, in units; negative is up (the design's `lift`). */
    val browLeft: Float = -4f,
    val browRight: Float = -4f,
    /** 0 (open) to 1 (shut): closes open eyes towards the shut curve. */
    val blink: Float = 0f,
    /** Strength of the cheeks, 0 to 1 (0.33 normally, 0.6 when happy). */
    val blush: Float = 0.33f,
    /** 1 with the headphones on, 0 with them off. */
    val headphones: Float = 1f,
    /** Strength of the dots on the cups (they pulse in Immersion). */
    val dotAlpha: Float = 1f,
    /** The "z" marks: each is how far through its life it is (0 just born, 1 gone). Empty when asleep marks are not wanted. */
    val zAges: List<Float> = emptyList(),
    /** How far the body is lifted, as a fraction of the cell (-0.03 is up by 3%). */
    val bodyY: Float = 0f,
    /** Tilt in degrees about the feet; positive leans right. */
    val tilt: Float = 0f,
    /** Squash and stretch about the feet. */
    val squashX: Float = 1f,
    val squashY: Float = 1f,
)

// ---------------------------------------------------------------- timings (ms), from the motion spec

internal const val BLINK_CLOSE_MS = 110
internal const val BLINK_OPEN_MS = 140
internal const val BLINK_MIN_GAP_MS = 3800
internal const val BLINK_MAX_GAP_MS = 5200
internal const val MOOD_CROSS_MS = 180
internal const val BREATH_QUIET_MS = 3200
internal const val BREATH_SLEEP_MS = 4000
internal const val AWARE_HOLD_MS = 1400
internal const val AWARE_MOVE_MS = 260
internal const val BEAT_MS = 600
internal const val SEARCH_SWEEP_MS = 1600
internal const val Z_EVERY_MS = 2400
internal const val HOP_RISE_MS = 90
internal const val HOP_SQUASH_MS = 120
internal const val HOP_MS = 700
internal const val SQUINT_MS = 600
internal const val NOD_MS = 520

private const val HOP_HEIGHT = 0.14f

// ---------------------------------------------------------------- the pose

/** The pose that is the mood at rest: no loop, no blink. This is what reduced motion draws, and the mark in an icon. */
fun stillPose(mood: OwlMood): OwlPose = when (mood) {
    OwlMood.Awake -> OwlPose()
    OwlMood.Quiet -> OwlPose(eyesOpen = 0f, eyesClosed = 1f, browLeft = 2f, browRight = 2f)
    OwlMood.Aware -> OwlPose(gazeX = 1f, lidRight = 1f, browLeft = -14f, browRight = 0f)
    OwlMood.Immersion -> OwlPose(lidLeft = 0.3f, lidRight = 0.3f)
    OwlMood.Sleeping -> OwlPose(eyesOpen = 0f, eyesClosed = 1f, browLeft = 2f, browRight = 2f, headphones = 0f, zAges = listOf(0.3f))
    OwlMood.Searching -> OwlPose()
    OwlMood.Asleep -> OwlPose(eyesOpen = 0f, eyesClosed = 1f, browLeft = 2f, browRight = 2f, zAges = listOf(0.3f))
}

/**
 * The owl at [timeMs] (the time the mood has been running) in [mood], with [reaction] on top when one began [reactionTimeMs] ago.
 * With [reducedMotion] there is no loop, no blink and no reaction: the mood's still pose. [forcedBlinkMs] is how long ago a blink was asked
 * for by hand (-1 for none).
 */
fun owlPose(
    mood: OwlMood,
    timeMs: Long,
    reaction: OwlReaction? = null,
    reactionTimeMs: Long = 0,
    reducedMotion: Boolean = false,
    forcedBlinkMs: Long = -1,
): OwlPose {
    if (reducedMotion) return stillPose(mood)
    val t = max(0L, timeMs)
    var pose = moodPose(mood, t)
    if (mood.opensEyes) {
        val blink = max(blinkAt(t), blinkPulse(forcedBlinkMs))
        if (blink > 0f) pose = pose.copy(blink = blink)
    }
    if (reaction != null && reactionTimeMs >= 0 && reactionTimeMs < reaction.durationMs) pose = react(pose, reaction, reactionTimeMs)
    return pose
}

private val OwlMood.opensEyes get() = this == OwlMood.Awake || this == OwlMood.Aware || this == OwlMood.Immersion || this == OwlMood.Searching

private fun moodPose(mood: OwlMood, t: Long): OwlPose = when (mood) {
    OwlMood.Awake -> stillPose(mood)
    OwlMood.Quiet -> stillPose(mood).copy(squashY = 1f + 0.02f * breath(t, BREATH_QUIET_MS))
    OwlMood.Aware -> {
        val gaze = awareGaze(t)
        stillPose(mood).copy(gazeX = gaze, browRight = -6f * max(0f, gaze))
    }
    OwlMood.Immersion -> {
        val phase = (t % BEAT_MS).toFloat() / BEAT_MS
        val bump = sin(PI.toFloat() * phase)
        stillPose(mood).copy(
            bodyY = -0.03f * bump,
            tilt = -3f * cos(PI.toFloat() * t / BEAT_MS),
            dotAlpha = 1f - 0.4f * bump,
        )
    }
    OwlMood.Sleeping, OwlMood.Asleep ->
        stillPose(mood).copy(squashY = 1f + 0.02f * breath(t, BREATH_SLEEP_MS), zAges = zAges(t))
    OwlMood.Searching -> {
        val sweep = -cos(PI.toFloat() * t / SEARCH_SWEEP_MS)
        stillPose(mood).copy(gazeX = sweep, tilt = 5f * sweep)
    }
}

/** 0 at rest, 1 at the top of the breath after [riseMs], and back down over the next [riseMs]. */
private fun breath(t: Long, riseMs: Int): Float = 0.5f - 0.5f * cos(PI.toFloat() * t / riseMs)

/** Aware looks 0, -1, 0, +1 and round again: a hold of 1400, then a move of 260 on the ease-out curve, for each. */
internal fun awareGaze(t: Long): Float {
    val waypoints = floatArrayOf(0f, -1f, 0f, 1f)
    val step = AWARE_HOLD_MS + AWARE_MOVE_MS
    val i = ((t / step) % waypoints.size).toInt()
    val into = (t % step).toInt()
    val from = waypoints[i]
    if (into <= AWARE_HOLD_MS) return from
    val to = waypoints[(i + 1) % waypoints.size]
    val f = Motion.EaseOut.transform((into - AWARE_HOLD_MS).toFloat() / AWARE_MOVE_MS)
    return from + (to - from) * f
}

/** The "z" marks: a new one every 2400, each living twice that, rising and fading, so two are on show. */
internal fun zAges(t: Long): List<Float> {
    val newest = (t % Z_EVERY_MS).toFloat() / (2 * Z_EVERY_MS)
    return listOf(newest, newest + 0.5f)
}

// ---------------------------------------------------------------- the blink

/** The wait before blink number [n], 3800 to 5200 ms, uneven but always the same, so it does not tick. */
internal fun blinkGapMs(n: Int): Int = BLINK_MIN_GAP_MS + ((n.toLong() * 7919L + 1234L) % (BLINK_MAX_GAP_MS - BLINK_MIN_GAP_MS + 1)).toInt()

private const val BLINKS_IN_CYCLE = 8
private val blinkCycleMs: Long = (0 until BLINKS_IN_CYCLE).sumOf { blinkGapMs(it).toLong() }

/** When each blink starts in the first [BLINKS_IN_CYCLE]: blink 0 comes one gap after the start. */
internal fun blinkStartMs(n: Int): Long {
    val cycles = n / BLINKS_IN_CYCLE
    val within = n % BLINKS_IN_CYCLE
    return cycles * blinkCycleMs + (0..within).sumOf { blinkGapMs(it).toLong() }
}

/** How shut the lids are at [t]: 0 to 1, 110 ms closing and 140 ms opening, at the scheduled times. */
internal fun blinkAt(t: Long): Float {
    val cycle = t / blinkCycleMs
    val within = t % blinkCycleMs
    // The last blink of a cycle falls on the cycle's end, so it is seen at the start of the next one.
    if (cycle > 0 && within < BLINK_CLOSE_MS + BLINK_OPEN_MS) return blinkPulse(within)
    var start = 0L
    for (i in 0 until BLINKS_IN_CYCLE) {
        start += blinkGapMs(i)
        if (within >= start && within < start + BLINK_CLOSE_MS + BLINK_OPEN_MS) return blinkPulse(within - start)
    }
    return 0f
}

/** One blink, [sinceMs] after it began: 0 before and after, 1 when shut. */
internal fun blinkPulse(sinceMs: Long): Float = when {
    sinceMs < 0 -> 0f
    sinceMs < BLINK_CLOSE_MS -> sinceMs.toFloat() / BLINK_CLOSE_MS
    sinceMs < BLINK_CLOSE_MS + BLINK_OPEN_MS -> 1f - (sinceMs - BLINK_CLOSE_MS).toFloat() / BLINK_OPEN_MS
    else -> 0f
}

/** How long until the next blink starts, 0 during one. */
internal fun untilBlinkMs(t: Long): Long {
    val within = t % blinkCycleMs
    val blinking = BLINK_CLOSE_MS + BLINK_OPEN_MS
    // The last blink of a cycle is seen at the start of the next one.
    if (t >= blinkCycleMs && within < blinking) return 0L
    var start = 0L
    for (i in 0 until BLINKS_IN_CYCLE) {
        start += blinkGapMs(i)
        if (within in start until start + blinking) return 0L
        if (start > within) return start - within
    }
    return 0L
}

/** How long the owl in [mood] draws exactly the same picture from [t] on: until its next blink or glance, or 0 for a mood that never holds still. */
internal fun moodStillForMs(mood: OwlMood, t: Long): Long = when (mood) {
    OwlMood.Awake -> untilBlinkMs(t)
    OwlMood.Aware -> minOf(untilBlinkMs(t), max(0L, AWARE_HOLD_MS - t % (AWARE_HOLD_MS + AWARE_MOVE_MS)))
    else -> 0L
}

// ---------------------------------------------------------------- reactions

private fun react(base: OwlPose, reaction: OwlReaction, rt: Long): OwlPose = when (reaction) {
    OwlReaction.Hop -> {
        val squash = if (rt >= HOP_RISE_MS && rt < HOP_RISE_MS + HOP_SQUASH_MS) sin(PI.toFloat() * (rt - HOP_RISE_MS) / HOP_SQUASH_MS) else 0f
        base.copy(
            bodyY = base.bodyY - hopLift(rt) * HOP_HEIGHT,
            squashX = base.squashX * (1f + 0.05f * squash),
            squashY = base.squashY * (1f - 0.08f * squash),
        )
    }
    OwlReaction.Squint -> {
        val w = squintWeight(rt)
        blendPoses(base, base.copy(eyesOpen = 0f, eyesClosed = 0f, eyesHappy = 1f, happyHeight = 0.7f, lidLeft = 0f, lidRight = 0f, browLeft = -8f, browRight = -8f, blink = 0f, blush = 0.6f), w)
    }
    OwlReaction.Nod -> base.copy(tilt = base.tilt + nodTilt(rt))
}

/** How high the hop is, 0 to 1 (a little below 0 as the landing springs): a 90 ms rise, then a spring (damping 0.35, medium stiffness). */
internal fun hopLift(rt: Long): Float {
    if (rt < HOP_RISE_MS) return FastOutSlowInEasing.transform(rt.toFloat() / HOP_RISE_MS)
    val s = (rt - HOP_RISE_MS) / 1000.0
    val zeta = 0.35
    val w0 = sqrt(1500.0)
    val wd = w0 * sqrt(1 - zeta * zeta)
    return (exp(-zeta * w0 * s) * (cos(wd * s) + zeta * w0 / wd * sin(wd * s))).toFloat()
}

/** How far the eyes are towards the squint: crossing over in 180 ms at each end of the 600. */
internal fun squintWeight(rt: Long): Float {
    val inF = min(1f, rt.toFloat() / MOOD_CROSS_MS)
    val outF = min(1f, (SQUINT_MS - rt).toFloat() / MOOD_CROSS_MS)
    return smooth(min(inF, outF))
}

/** The nod: 0, 6, 0, 4, 0 degrees across 520 ms, each leg a smooth swing. */
internal fun nodTilt(rt: Long): Float {
    val keys = floatArrayOf(0f, 6f, 0f, 4f, 0f)
    val leg = NOD_MS / (keys.size - 1)
    val i = min((rt / leg).toInt(), keys.size - 2)
    val f = smooth(((rt - i * leg).toFloat() / leg).coerceIn(0f, 1f))
    return keys[i] + (keys[i + 1] - keys[i]) * f
}

private fun smooth(f: Float): Float = 0.5f - 0.5f * cos(PI.toFloat() * f.coerceIn(0f, 1f))

// ---------------------------------------------------------------- blending

/** [a] to [b] by [f] (0 to 1): every number moves in step, so changing mood crosses the eyes over. The "z" marks go with whichever is nearer. */
fun blendPoses(a: OwlPose, b: OwlPose, f: Float): OwlPose {
    if (f <= 0f) return a
    if (f >= 1f) return b
    fun m(x: Float, y: Float) = x + (y - x) * f
    return OwlPose(
        eyesOpen = m(a.eyesOpen, b.eyesOpen),
        eyesClosed = m(a.eyesClosed, b.eyesClosed),
        eyesHappy = m(a.eyesHappy, b.eyesHappy),
        happyHeight = m(a.happyHeight, b.happyHeight),
        gazeX = m(a.gazeX, b.gazeX),
        lidLeft = m(a.lidLeft, b.lidLeft),
        lidRight = m(a.lidRight, b.lidRight),
        browLeft = m(a.browLeft, b.browLeft),
        browRight = m(a.browRight, b.browRight),
        blink = m(a.blink, b.blink),
        blush = m(a.blush, b.blush),
        headphones = m(a.headphones, b.headphones),
        dotAlpha = m(a.dotAlpha, b.dotAlpha),
        zAges = if (f < 0.5f) a.zAges else b.zAges,
        bodyY = m(a.bodyY, b.bodyY),
        tilt = m(a.tilt, b.tilt),
        squashX = m(a.squashX, b.squashX),
        squashY = m(a.squashY, b.squashY),
    )
}

/** How far a change of mood has got, [sinceMs] after it began: 0 to 1, over 180 ms on a smooth curve. */
internal fun moodCrossing(sinceMs: Long): Float = smooth(sinceMs.toFloat() / MOOD_CROSS_MS)
