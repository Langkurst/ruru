package io.github.langkurst.ruru.sleep

import io.github.langkurst.ruru.sleep.sound.ChannelMode
import io.github.langkurst.ruru.sleep.sound.SoundLayer
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class SleepAudioRunnerTest {
    private class FakeEngine : SleepAudioEngine {
        override val events: Flow<SleepAudioEvent> = emptyFlow()
        var started = 0
        var stopped = 0
        var mode: ChannelMode? = null
        var layers: List<SoundLayer> = emptyList()
        val gains = ArrayList<Float>()

        override suspend fun start(layers: List<SoundLayer>, channelMode: ChannelMode, seed: Long) {
            started++
            mode = channelMode
            this.layers = layers
        }

        override suspend fun setLayers(layers: List<SoundLayer>, channelMode: ChannelMode, seed: Long) = Unit
        override fun setGain(gain: Float) { gains += gain }
        override fun stop() { stopped++ }
    }

    private val plan = SleepPlan(
        durationMinutes = 15,
        layers = listOf(SleepLayer("rain", 0.5f)),
        fadeOutMinutes = 5,
        volume = 0.8f,
        soundSide = SoundSide.LEFT_ONLY,
    )

    @Test
    fun `the level follows the envelope and the engine stops at the end`() = runTest {
        val engine = FakeEngine()
        val timeline = SleepPlanner.timeline(plan, 0L)
        SleepAudioRunner(engine, { currentTime }).run(plan, { timeline }, seed = 1L)

        assertEquals(1, engine.started)
        assertEquals(1, engine.stopped)
        assertEquals(ChannelMode.LEFT_ONLY, engine.mode)
        assertEquals(listOf(SoundLayer("rain", 0.5f)), engine.layers)
        assertEquals(0f, engine.gains.first(), "starts silent")
        assertEquals(timeline.endsAtMillis, currentTime, "runs exactly to the end of the night")
        // Holds at the plan's volume in the middle, never above it, and ends quiet.
        assertTrue(engine.gains.any { it == 0.8f })
        assertTrue(engine.gains.all { it <= 0.8f + 1e-6f })
        assertTrue(engine.gains.last() < 0.01f, "the last level is almost silent: ${engine.gains.last()}")
        // The fade in rises and the fade out falls.
        val early = engine.gains.take(50)
        assertEquals(early.sorted(), early)
    }

    @Test
    fun `extending the night keeps the sound going`() = runTest {
        val engine = FakeEngine()
        var timeline = SleepPlanner.timeline(plan, 0L)
        val job: Job = launch { SleepAudioRunner(engine, { currentTime }).run(plan, { timeline }, 1L) }
        advanceTimeBy(14 * 60_000L)
        runCurrent()
        timeline = SleepPlanner.extended(timeline, plan, 30)
        advanceTimeBy(20 * 60_000L)
        runCurrent()
        assertFalse(job.isCompleted, "still running 34 minutes in, after a 30 minute extension")
        assertEquals(0, engine.stopped)
        advanceTimeBy(20 * 60_000L)
        runCurrent()
        assertTrue(job.isCompleted)
        assertEquals(1, engine.stopped)
    }

    @Test
    fun `cancelling stops the engine`() = runTest {
        val engine = FakeEngine()
        val timeline = SleepPlanner.timeline(plan, 0L)
        val job = launch { SleepAudioRunner(engine, { currentTime }).run(plan, { timeline }, 1L) }
        advanceTimeBy(60_000L)
        runCurrent()
        job.cancel()
        runCurrent()
        assertEquals(1, engine.stopped)
    }

    @Test
    fun `a timer-only night never touches the engine`() = runTest {
        val engine = FakeEngine()
        val p = plan.copy(layers = emptyList())
        SleepAudioRunner(engine, { currentTime }).run(p, { SleepPlanner.timeline(p, 0L) }, 1L)
        assertEquals(0, engine.started)
        assertEquals(0, engine.stopped)
    }

    @Test
    fun `ticks are fast while fading in and slow after`() {
        val t = SleepPlanner.timeline(plan, 1_000L)
        assertEquals(SleepAudioRunner.FAST_TICK_MS, SleepAudioRunner.tickMillis(t, 1_000L))
        assertEquals(SleepAudioRunner.SLOW_TICK_MS, SleepAudioRunner.tickMillis(t, 1_000L + SleepPlanner.FADE_IN_MS))
    }

    @Test
    fun `every side maps to its channel mode`() {
        assertEquals(ChannelMode.STEREO, SleepAudioRunner.channelMode(SoundSide.BOTH))
        assertEquals(ChannelMode.MONO, SleepAudioRunner.channelMode(SoundSide.MONO))
        assertEquals(ChannelMode.LEFT_ONLY, SleepAudioRunner.channelMode(SoundSide.LEFT_ONLY))
        assertEquals(ChannelMode.RIGHT_ONLY, SleepAudioRunner.channelMode(SoundSide.RIGHT_ONLY))
    }
}
