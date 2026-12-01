package io.github.langkurst.ruru.sleep.sound

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SleepLoopRenderTest {
    private val rate = 22_050
    private val brown = listOf(SoundLayer(SleepSound.BROWN_NOISE, 0.6f))

    private fun render(layers: List<SoundLayer> = brown, mode: ChannelMode = ChannelMode.STEREO, seed: Long = 7L) =
        SleepLoopRender.render(layers, mode, seed, seconds = 6, seam = 1, sampleRate = rate)

    @Test
    fun `buffer sizing follows the loop length`() {
        assertEquals(60, SleepLoopRender.loopSeconds(hasRecording = false))
        assertEquals(90, SleepLoopRender.loopSeconds(hasRecording = true))
        assertEquals(60 * 48_000 * 2, SleepLoopRender.sampleCount(60, 48_000))
        // A full-size loop is about 23 MB of floats for a minute and 35 MB for a minute and a half.
        assertEquals(23_040_000, SleepLoopRender.sampleCount(60, 48_000) * 4)
    }

    @Test
    fun `the loop has the length asked for, is not silent and is the same for the same seed`() {
        val a = render()
        assertEquals(6 * rate * 2, a.size)
        assertTrue(a.any { abs(it) > 0.01f }, "not silent")
        assertTrue(a.all { it.isFinite() })
        assertContentEquals(a, render())
        assertTrue(!a.contentEquals(render(seed = 8L)), "a different seed gives a different night")
    }

    @Test
    fun `the end runs into the start without a jump`() {
        val a = render()
        val seamJump = abs(a[0] - a[a.size - 2])
        var biggest = 0f
        for (i in 2 until a.size - 2 step 2) biggest = maxOf(biggest, abs(a[i] - a[i - 2]))
        assertTrue(seamJump <= biggest * 1.5f + 1e-4f, "seam jump $seamJump against the loudest step $biggest")
    }

    @Test
    fun `the warm-up fade-in of the layers is not in the loop`() {
        val a = render()
        // Within the first 100 ms the level is already that of the steady mix (not climbing from silence).
        val head = (0 until rate / 10).maxOf { abs(a[it * 2]) }
        val body = (rate * 2 until rate * 3).maxOf { abs(a[it * 2]) }
        assertTrue(head > body * 0.2f, "the start is not faded in: $head against $body")
    }

    @Test
    fun `a side sleeper's loop is silent on the other side`() {
        val a = render(mode = ChannelMode.LEFT_ONLY)
        var left = 0f
        var right = 0f
        for (i in a.indices step 2) {
            left = maxOf(left, abs(a[i]))
            right = maxOf(right, abs(a[i + 1]))
        }
        assertTrue(left > 0.01f)
        assertEquals(0f, right)
    }

    @Test
    fun `no layers render silence`() {
        assertTrue(render(layers = emptyList()).all { it == 0f })
    }
}
