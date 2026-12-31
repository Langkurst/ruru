package io.github.langkurst.ruru.app.record

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class BatteryMeterTest {
    private val meter = BatteryMeter()
    private var now = 1_000_000L

    /** Watches [percent] for [minutes], once a minute as the recorder does, and gives every use it measured. */
    private fun watch(percent: Int?, minutes: Int, charging: Boolean? = false): List<BatteryUse> =
        (1..minutes).mapNotNull { now += 60_000; meter.next(percent, charging, now) }

    @Test
    fun `the step it started in is thrown away and the next one is timed`() {
        assertEquals(emptyList(), watch(90, 20))
        assertEquals(emptyList(), watch(80, 120), "the first fall only starts the clock")
        assertEquals(listOf(BatteryUse(10, 120)), watch(70, 30))
        assertEquals(20.0, BatteryUse(10, 120).hours)
    }

    @Test
    fun `a fall of two steps at once counts for both`() {
        watch(90, 5); watch(80, 240)
        assertEquals(listOf(BatteryUse(20, 240)), watch(60, 1))
    }

    @Test
    fun `charging and a lost connection start it again`() {
        for (between in listOf<() -> Unit>({ watch(80, 3, charging = true) }, { watch(null, 3) })) {
            watch(90, 5); watch(80, 60)
            between()
            watch(80, 60)
            assertEquals(emptyList(), watch(70, 100), "only a new first fall")
            assertEquals(listOf(BatteryUse(10, 100)), watch(60, 1))
            watch(null, 1)
        }
    }

    @Test
    fun `a number that goes up starts it again`() {
        watch(80, 5); watch(70, 60); watch(80, 3)
        assertEquals(emptyList(), watch(70, 100), "only a new first fall, not the 63 minutes before it")
        assertEquals(listOf(BatteryUse(10, 100)), watch(60, 1))
    }

    @Test
    fun `hours asleep are not hours of listening`() {
        watch(90, 5); watch(80, 60)
        now += 8 * 3_600_000L
        assertNull(meter.next(70, false, now))
        assertEquals(emptyList(), watch(70, 100))
        assertEquals(emptyList(), watch(60, 100), "the clock starts at this fall")
        assertEquals(listOf(BatteryUse(10, 100)), watch(50, 1))
    }

    @Test
    fun `a number that jumps says nothing`() {
        watch(90, 5); watch(80, 1)
        assertEquals(emptyList(), watch(40, 1), "40 percent in a minute is not a battery going down")
        assertEquals(emptyList(), watch(40, 150))
        assertEquals(listOf(BatteryUse(10, 151)), watch(30, 1))
    }
}
