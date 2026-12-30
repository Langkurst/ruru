package io.github.langkurst.ruru.ui.dance

import kotlin.math.max
import kotlin.math.min

/** What the goose is doing. [dance] is the dance that fits the song, [full] whether to dance all of it instead of a move now and then. Asleep wins. */
internal data class Act(val music: Boolean = false, val dance: String? = null, val full: Boolean = false, val asleep: Boolean = false, val calm: Boolean = false, val aware: Boolean = false)

/** Works out the pose for each moment, one move melting into the next. */
internal class GooseDancer {
    val pose = FloatArray(Pose.COUNT).also(::stand)
    private val other = FloatArray(Pose.COUNT)
    private var now = IDLE
    private var from = IDLE
    private var clock = 0f
    private var fromClock = 0f
    private var since = MELT
    private var song = 0f
    private var aware = 0f
    private var calm = 0f
    private var started = false

    /** The move being made, for tests and the Zs. */
    val move get() = now

    /** Moves on by [seconds] and leaves the result in [pose]. */
    fun step(seconds: Float, act: Act) {
        song = if (act.music) song + seconds else 0f
        val want = when {
            act.asleep -> ASLEEP
            !act.music -> IDLE
            act.dance == null -> LISTEN.id
            act.full -> act.dance
            // Mostly it listens. One proper move after a while, then not again for some time.
            (song * gooseDance(act.dance).bpm / 60).mod(BETWEEN) in FIRST..<FIRST + MOVE -> act.dance
            else -> LISTEN.id
        }
        if (!started) { started = true; now = want; since = MELT; aware = if (act.aware) 1f else 0f; calm = if (act.calm) 1f else 0f }
        if (want != now) {
            // Both share the beat, so a move starts on it.
            val keep = act.music && now != IDLE && now != ASLEEP && !(act.full || want != LISTEN.id)
            from = now; fromClock = clock; now = want; since = 0f
            if (!keep) clock = 0f
        }
        clock += seconds; fromClock += seconds; since += seconds
        write(now, clock, act, pose)
        if (since < MELT) {
            write(from, fromClock, act, other)
            val t = since / MELT; val e = t * t * (3 - 2 * t)
            for (i in pose.indices) pose[i] = other[i] + (pose[i] - other[i]) * e
        }
        aware = ease(aware, act.aware && !act.asleep, seconds); calm = ease(calm, act.calm && !act.asleep && !act.aware, seconds)
        // Listening to the room, the neck gets longer. With the noise shut out, a little shorter. The face has no opinion.
        pose[Pose.HEAD_Z] += .20f * aware - .07f * calm
    }

    /** A still goose, for reduced motion. */
    fun still(act: Act) {
        started = false
        step(0f, act.copy(music = false))
        started = false
    }

    private fun ease(v: Float, on: Boolean, seconds: Float) = if (on) min(1f, v + seconds * 3) else max(0f, v - seconds * 3)

    private fun write(id: String, seconds: Float, act: Act, out: FloatArray) = when (id) {
        IDLE -> idle(seconds, out)
        ASLEEP -> asleep(seconds, out)
        else -> {
            val d = gooseDance(id)
            // Listening keeps the time of the dance that fits the song.
            d.pose(seconds * (if (id == LISTEN.id && act.dance != null) gooseDance(act.dance).bpm.let { if (it > 145) it / 2 else it } else d.bpm) / 60, out)
        }
    }

    companion object {
        const val IDLE = "idle"
        const val ASLEEP = "asleep"
        private const val MELT = .35f
        private const val BETWEEN = 48f
        private const val FIRST = 16f
        private const val MOVE = 8f
    }
}
