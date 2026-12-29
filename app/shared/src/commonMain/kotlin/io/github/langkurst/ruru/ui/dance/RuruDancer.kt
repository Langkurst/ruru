package io.github.langkurst.ruru.ui.dance

import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/** What Ruru is doing: a dance by its name, or hanging about when it is null. Asleep wins over both. */
internal data class Act(val dance: String? = null, val asleep: Boolean = false, val calm: Boolean = false, val aware: Boolean = false)

/** Works out the pose for each moment: one dance melting into the next, blinks, and the mood on the face. */
internal class RuruDancer(private val dances: RuruDances, private val random: Random = Random.Default) {
    val pose = dances.rest.copyOf()
    private val other = FloatArray(pose.size)
    private var now = IDLE
    private var from = IDLE
    private var clock = 0f
    private var fromClock = 0f
    private var since = MELT
    private var blink = 1.5f
    private var alive = 0f
    private var calm = 0f
    private var aware = 0f
    private var quiet = 0f
    private var started = false

    /** Moves on by [seconds] and leaves the result in [pose]. */
    fun step(seconds: Float, act: Act) {
        val want = when { act.asleep -> ASLEEP; act.dance != null && act.dance in dances.all -> act.dance; else -> IDLE }
        if (!started) { started = true; now = want; calm = if (act.calm) 1f else 0f; aware = if (act.aware) 1f else 0f }
        if (want != now) { from = now; fromClock = clock; now = want; clock = 0f; since = 0f }
        clock += seconds; fromClock += seconds; since += seconds; alive += seconds
        write(now, clock, pose)
        if (since < MELT) {
            write(from, fromClock, other)
            val t = since / MELT; val e = t * t * (3 - 2 * t)
            for (i in pose.indices) {
                var d = pose[i] - other[i]
                if (i == Joint.YAW) d -= 360 * (d / 360).roundToInt() // the short way round
                pose[i] = other[i] + d * e
            }
        }
        // In a quiet mode the eyes shut with a smile for a while, and again now and then: shut all the time, nobody would see them.
        quiet = if (act.calm) quiet + seconds else 0f
        calm = ease(calm, act.calm && !act.asleep && (quiet < 5 || (now == IDLE && quiet % 16 < 4)), seconds)
        aware = ease(aware, act.aware && !act.asleep, seconds)
        // Quiet: eyes shut, smiling. Aware: brows up, eyes a little wider.
        pose[Joint.LID] = max(pose[Joint.LID], calm)
        pose[Joint.LOW] += (max(.62f, pose[Joint.LOW]) - pose[Joint.LOW]) * calm
        pose[Joint.BROW] = min(1.4f, pose[Joint.BROW] + .55f * aware)
        pose[Joint.LID] = max(0f, pose[Joint.LID] - .10f * aware * (1 - calm))
        if (alive > blink + .24f) blink = alive + 1.8f + random.nextFloat() * 3.6f * if (random.nextFloat() < .18f) .06f else 1f
        val u = (alive - blink) / .2f
        if (u > 0 && u < 1) pose[Joint.LID] = max(pose[Joint.LID], sin(PI.toFloat() * u).pow(.6f))
    }

    /** A still Ruru, for reduced motion and when moving is switched off. */
    fun still(act: Act) {
        started = false
        step(0f, act.copy(dance = null))
        if (!act.asleep) { dances.all.getValue(IDLE).pose(0f, pose); if (act.calm) { pose[Joint.LID] = 1f; pose[Joint.LOW] = .62f }; if (act.aware) pose[Joint.BROW] += .55f }
        started = false
    }

    private fun ease(v: Float, on: Boolean, seconds: Float) = if (on) min(1f, v + seconds * 3) else max(0f, v - seconds * 3)

    private fun write(id: String, seconds: Float, out: FloatArray) {
        // Asleep is the nap in the middle of the idle, breathing back and forth through it.
        if (id == ASLEEP) return dances.all.getValue(IDLE).pose(43f + .9f * sin(seconds * 2 * PI.toFloat() / 4.8f), out)
        val d = dances.all.getValue(id)
        d.pose(seconds * d.bpm / 60, out)
    }

    companion object {
        const val IDLE = "idle"
        private const val ASLEEP = "asleep"
        /** How long one dance takes to become the next. */
        private const val MELT = .45f
    }
}
