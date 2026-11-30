package io.github.langkurst.ruru.sleep

import io.github.langkurst.ruru.sleep.sound.ChannelMode
import io.github.langkurst.ruru.sleep.sound.SoundLayer
import kotlinx.coroutines.flow.Flow

/** Things that happen to the sound output that the Sleep session cares about. */
enum class SleepAudioEvent {
    /** A call, Siri or another app took the audio; the sounds are paused. */
    INTERRUPTED,

    /** The interruption ended and the sounds are playing again. */
    RESUMED,

    /** The earbuds or headphones that were playing went away; the sounds stopped so they don't come out of the phone's speaker. */
    OUTPUT_LOST,
}

/**
 * The sound output of a night, as the Sleep session drives it. The iPhone's `IosSleepAudio`
 * implements it (AVAudioEngine); [SleepAudioRunner] is the loop that applies the fades through it.
 * Methods are called from one thread (the app's main thread).
 */
interface SleepAudioEngine {
    val events: Flow<SleepAudioEvent>

    /** Prepares and starts [layers] silently (gain 0); the runner then raises the gain. */
    suspend fun start(layers: List<SoundLayer>, channelMode: ChannelMode, seed: Long)

    /** Changes what plays; the old and new mixes cross-fade. */
    suspend fun setLayers(layers: List<SoundLayer>, channelMode: ChannelMode, seed: Long)

    /** The overall level, 0..1 linear. The engine smooths it, so steps never click. */
    fun setGain(gain: Float)

    fun stop()
}
