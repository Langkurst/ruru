package io.github.langkurst.ruru.sleep.sound

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Pre-renders a sleep mix into one seamless loop, for players that can't run the live
 * [SoundMixer] on their audio thread (the iPhone's AVAudioEngine plays a looping buffer, which
 * keeps going while the phone is locked). The mix keeps its limiter and channel mode; the loop's
 * seam is an equal-power cross-fade of the tail into the start, so the end runs into the beginning
 * without a click.
 */
object SleepLoopRender {
    /** Mixes of synthesised sounds loop every minute; with a recording in the mix, a minute and a half (the recordings are that long). */
    const val SYNTH_SECONDS = 60
    const val RECORDED_SECONDS = 90
    const val SEAM_SECONDS = 3

    /** Rendered and thrown away first, so the layers' own fade-in never ends up in the loop. */
    const val WARM_UP_SECONDS = 2

    fun loopSeconds(hasRecording: Boolean): Int = if (hasRecording) RECORDED_SECONDS else SYNTH_SECONDS

    /** Interleaved stereo floats in a loop of [seconds]: the size of the buffer the player needs. */
    fun sampleCount(seconds: Int, sampleRate: Int): Int = seconds * sampleRate * 2

    /**
     * Renders [layers] (at their own gains; the player's volume handles the rest) into an
     * interleaved stereo loop of [seconds] at [sampleRate]. Deterministic for [seed].
     */
    fun render(
        layers: List<SoundLayer>,
        mode: ChannelMode,
        seed: Long,
        seconds: Int = SYNTH_SECONDS,
        seam: Int = SEAM_SECONDS,
        sampleRate: Int = SleepSounds.SAMPLE_RATE,
    ): FloatArray {
        require(seconds > 2 * seam) { "A loop must be longer than two seams" }
        val loopFrames = seconds * sampleRate
        val seamFrames = seam * sampleRate
        val warmFrames = WARM_UP_SECONDS * sampleRate

        val mixer = SoundMixer(seed, sampleRate)
        mixer.channelMode = mode
        mixer.masterGain = 1f
        mixer.setLayers(layers)

        val block = FloatArray(2 * BLOCK_FRAMES)
        var skip = warmFrames
        while (skip > 0) {
            val n = min(skip, BLOCK_FRAMES)
            mixer.render(block, n)
            skip -= n
        }

        // The loop plus the tail that is blended into its start.
        val allFrames = loopFrames + seamFrames
        val total = FloatArray(allFrames * 2)
        var done = 0
        while (done < allFrames) {
            val n = min(allFrames - done, BLOCK_FRAMES)
            mixer.render(block, n)
            block.copyInto(total, done * 2, 0, n * 2)
            done += n
        }

        // Frame i of the first seam is the start fading in plus the tail fading out.
        for (i in 0 until seamFrames) {
            val x = (i + 0.5) / seamFrames * PI / 2.0
            val fadeIn = sin(x).toFloat()
            val fadeOut = cos(x).toFloat()
            val tail = (loopFrames + i) * 2
            total[i * 2] = total[i * 2] * fadeIn + total[tail] * fadeOut
            total[i * 2 + 1] = total[i * 2 + 1] * fadeIn + total[tail + 1] * fadeOut
        }
        return total.copyOf(loopFrames * 2)
    }

    private const val BLOCK_FRAMES = 4096
}
