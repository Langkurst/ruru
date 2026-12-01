package io.github.langkurst.ruru.app.transfer

import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TransferMathTest {
    private val ms = 1_000_000L

    /** Runs the bar for [seconds] at [hz] frames a second against a real fraction given by [real] (a function of time). */
    private fun run(hz: Int, seconds: Double, real: (Double) -> Float): List<Pair<Float, Float>> {
        val dt = 1.0 / hz
        var shown = 0f
        val out = ArrayList<Pair<Float, Float>>()
        var t = 0.0
        while (t <= seconds) {
            val target = real(t)
            shown = SmoothProgress.step(shown, target, dt)
            out += shown to target
            t += dt
        }
        return out
    }

    @Test
    fun `the bar never goes backwards and never passes the real fraction, at any refresh rate`() {
        for (hz in listOf(30, 60, 75, 120, 144, 240)) {
            val rng = Random(hz)
            // Bytes arrive in uneven bursts: the real fraction climbs in jumps and sometimes stalls.
            var real = 0f
            val frames = run(hz, 8.0) { _ ->
                if (rng.nextInt(10) == 0) real = minOf(1f, real + rng.nextFloat() * 0.03f)
                real
            }
            var previous = 0f
            for ((shown, target) in frames) {
                assertTrue(shown >= previous, "went backwards at $hz Hz: $previous then $shown")
                assertTrue(shown <= target + 1e-6f, "passed the real fraction at $hz Hz: $shown > $target")
                assertTrue(shown in 0f..1f)
                previous = shown
            }
        }
    }

    @Test
    fun `it converges on the real fraction and then sits on it`() {
        val frames = run(60, 3.0) { 0.8f }
        assertEquals(0.8f, frames.last().first)
        // About a second is plenty: 120 ms time constant.
        val at1s = run(60, 1.0) { 0.8f }.last().first
        assertTrue(at1s > 0.79f, "after a second the bar is at $at1s")
    }

    @Test
    fun `the motion is the same at 60 and at 240 frames a second`() {
        val slow = run(60, 0.5) { 1f }.last().first
        val fast = run(240, 0.5) { 1f }.last().first
        assertTrue(abs(slow - fast) < 0.002f, "60 Hz $slow, 240 Hz $fast")
        // One time constant covers 1 - 1/e of the gap.
        val oneTau = SmoothProgress.step(0f, 1f, SmoothProgress.TIME_CONSTANT_SECONDS)
        assertTrue(abs(oneTau - 0.632f) < 0.002f, "one time constant gave $oneTau")
    }

    @Test
    fun `a real fraction that drops, a stopped clock, or bad numbers leave the bar where it is`() {
        assertEquals(0.5f, SmoothProgress.step(0.5f, 0.2f, 0.016))
        assertEquals(0.5f, SmoothProgress.step(0.5f, 0.9f, 0.0))
        assertEquals(0.5f, SmoothProgress.step(0.5f, 0.9f, -1.0))
        assertEquals(0.5f, SmoothProgress.step(0.5f, Float.NaN, 0.016))
        assertEquals(0f, SmoothProgress.step(Float.NaN, 0f, 0.016))
        assertEquals(1f, SmoothProgress.step(0.99f, 7f, 100.0))
        assertEquals(0f, SmoothProgress.step(-3f, -2f, 0.016))
    }

    @Test
    fun `speed settles on the real speed, follows a change and fades when the data stops`() {
        val meter = SpeedMeter()
        var bytes = 0L
        var now = 0L
        fun advance(millis: Int, bytesPerSecond: Long) {
            repeat(millis / 4) { now += 4 * ms; bytes += bytesPerSecond * 4 / 1000; meter.sample(now, bytes) }
        }
        meter.sample(now, bytes)
        advance(4000, 2_000_000)
        assertTrue(abs(meter.bytesPerSecond!! - 2_000_000) < 40_000, "steady: ${meter.bytesPerSecond}")
        advance(1000, 8_000_000)
        val after1s = meter.bytesPerSecond!!
        assertTrue(after1s in 5_000_000.0..6_500_000.0, "a second after the speed rose: $after1s")
        advance(5000, 0)
        assertTrue(meter.bytesPerSecond!! < 100_000, "after the data stopped: ${meter.bytesPerSecond}")
    }

    @Test
    fun `a first reading waits for the first gap and tiny gaps are ignored`() {
        val meter = SpeedMeter()
        assertNull(meter.bytesPerSecond)
        meter.sample(0, 0)
        assertNull(meter.bytesPerSecond)
        meter.sample(10 * ms, 1_000_000)
        assertNull(meter.bytesPerSecond, "10 ms is too short a gap to measure")
        meter.sample(200 * ms, 400_000)
        assertEquals(2_000_000.0, meter.bytesPerSecond!!, 1.0)
    }

    @Test
    fun `the readout changes at most four times a second however often it is asked`() {
        val readout = TransferReadout()
        var bytes = 0L
        var changes = 0
        var last: Readout? = null
        var now = 0L
        // Asked every 2 ms (500 times a second) for 3 seconds, as a 240 Hz screen with a spare timer might.
        repeat(1500) {
            now += 2 * ms
            bytes += 3_000 + (it % 7) * 400
            val r = readout.update(now, bytes, 20_000_000)
            if (r !== last) changes++
            last = r
        }
        assertTrue(changes <= 4 * 3 + 1, "the text changed $changes times in 3 seconds")
        assertTrue(changes >= 8)
    }

    @Test
    fun `sizes are written with one decimal in one shared unit`() {
        val unit = TransferText.unitFor(22_000_000)
        assertEquals("MB", unit)
        assertEquals("12.3", TransferText.number(12_340_000, unit, "."))
        assertEquals("22.0", TransferText.number(22_000_000, unit, "."))
        assertEquals("0.0", TransferText.number(0, unit, "."))
        assertEquals("12,3", TransferText.number(12_340_000, unit, ","))
        assertEquals("12.0", TransferText.number(11_980_366, "MB", "."))
        assertEquals("KB", TransferText.unitFor(640_000))
        assertEquals("640", TransferText.number(640_000, "KB", "."))
        assertEquals("GB", TransferText.unitFor(1_500_000_000))
        assertEquals("1.5", TransferText.number(1_500_000_000, "GB", "."))
    }

    @Test
    fun `speeds are rounded so the last digit does not flicker`() {
        assertEquals("2.4 MB/s", TransferText.speed(2_400_000.0, "."))
        assertEquals("2.4 MB/s", TransferText.speed(2_449_999.0, "."))
        assertEquals("18 MB/s", TransferText.speed(17_600_000.0, "."))
        assertEquals("850 KB/s", TransferText.speed(851_900.0, "."))
        assertEquals("42 KB/s", TransferText.speed(42_300.0, "."))
        assertEquals("0 KB/s", TransferText.speed(0.0, "."))
        assertEquals("2,4 MB/s", TransferText.speed(2_400_000.0, ","))
    }

    @Test
    fun `the time left is one readable number`() {
        fun left(seconds: Double) = TransferText.timeLeft((seconds * 1_000_000).toLong(), 1_000_000.0)
        assertEquals(TimeLeft(1, TimeUnitKind.SECONDS), left(0.2))
        assertEquals(TimeLeft(6, TimeUnitKind.SECONDS), left(5.6))
        assertEquals(TimeLeft(10, TimeUnitKind.SECONDS), left(9.9))
        assertEquals(TimeLeft(15, TimeUnitKind.SECONDS), left(14.0))
        assertEquals(TimeLeft(55, TimeUnitKind.SECONDS), left(54.0))
        assertEquals(TimeLeft(1, TimeUnitKind.MINUTES), left(58.0))
        assertEquals(TimeLeft(2, TimeUnitKind.MINUTES), left(110.0))
        assertEquals(TimeLeft(1, TimeUnitKind.HOURS), left(3_580.0))
        assertEquals(TimeLeft(3, TimeUnitKind.HOURS), left(3 * 3600.0))
        assertNull(TransferText.timeLeft(1_000, null))
        assertNull(TransferText.timeLeft(1_000_000, 500.0), "a stall says nothing")
        assertNull(TransferText.timeLeft(0, 1_000_000.0))
        assertNull(TransferText.timeLeft(-1, 1_000_000.0), "unknown total says nothing")
        assertNotNull(left(3.0))
    }
}
