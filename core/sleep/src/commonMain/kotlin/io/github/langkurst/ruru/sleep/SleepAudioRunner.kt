package io.github.langkurst.ruru.sleep

import io.github.langkurst.ruru.sleep.sound.ChannelMode
import io.github.langkurst.ruru.sleep.sound.SoundLayer
import kotlinx.coroutines.delay

/**
 * Runs the sound side of one night against a [SleepAudioEngine]: starts the mix, then keeps the
 * engine's level on the night's envelope (fade in, hold, the long fade out) until the timeline's
 * end, and stops it. The timeline is read again each tick, so "+N min" takes effect at once.
 */
class SleepAudioRunner(
    private val engine: SleepAudioEngine,
    private val now: () -> Long,
) {
    /** Returns when the night's sounds have ended (the engine has been stopped). Cancelling it stops the engine too. */
    suspend fun run(plan: SleepPlan, timeline: () -> SleepTimeline, seed: Long) {
        val p = SleepPlanner.sanitise(plan)
        val layers = p.layers.map { SoundLayer(it.soundId, it.gain) }
        if (layers.isEmpty()) return
        val mode = channelMode(p.soundSide)
        try {
            engine.start(layers, mode, seed)
            while (true) {
                val t = timeline()
                val at = now()
                if (at >= t.endsAtMillis) break
                engine.setGain(SleepPlanner.envelope(t, at) * p.volume)
                delay(tickMillis(t, at))
            }
        } finally {
            engine.stop()
        }
    }

    companion object {
        /** Fast ticks while the level is climbing in, slower once it only creeps down. */
        const val FAST_TICK_MS = 100L
        const val SLOW_TICK_MS = 500L

        fun tickMillis(timeline: SleepTimeline, nowMillis: Long): Long =
            if (nowMillis < timeline.startedAtMillis + SleepPlanner.FADE_IN_MS) FAST_TICK_MS else SLOW_TICK_MS

        fun channelMode(side: SoundSide): ChannelMode = when (side) {
            SoundSide.BOTH -> ChannelMode.STEREO
            SoundSide.MONO -> ChannelMode.MONO
            SoundSide.LEFT_ONLY -> ChannelMode.LEFT_ONLY
            SoundSide.RIGHT_ONLY -> ChannelMode.RIGHT_ONLY
        }
    }
}
