package io.github.langkurst.ruru.sleep

import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The 48-notification budget of the iPhone's alarm stand-in: shorter bursts first, and a left-out alarm is reported. */
class PhoneAlarmBudgetTest {
    private val zone = TimeZone.of("Pacific/Auckland")
    private val now = at(zone, 2025, 12, 1, 21, 0)
    private fun weekly(id: String, h: Int) = SleepAlarm(id = id, hour = h, minute = 0, days = setOf(1, 2, 3, 4, 5, 6, 7))

    @Test
    fun `alarms that do not fit three bursts each get shorter bursts so all of them still ring`() {
        val plan = PhoneAlarmPlanner.plan((1..4).map { weekly("w$it", it) }, now, zone) // 4 x 21 = 84 and 4 x 14 = 56 are too many, 4 x 7 = 28 fits
        assertEquals(1, plan.burst)
        assertEquals(28, plan.slots.size)
        assertTrue(plan.leftOut.isEmpty(), "nothing is dropped while a shorter burst fits")
        assertEquals(setOf("w1", "w2", "w3", "w4"), plan.slots.map { it.alarmId }.toSet())
    }

    @Test
    fun `two bursts are used when three do not fit but two do`() {
        val plan = PhoneAlarmPlanner.plan(listOf(weekly("a", 5), weekly("b", 6)), now, zone) // 2 x 21 = 42 fits at three
        assertEquals(3, plan.burst)
        val three = PhoneAlarmPlanner.plan((1..3).map { weekly("w$it", it) }, now, zone) // 63 at three, 42 at two
        assertEquals(2, three.burst)
        assertEquals(42, three.slots.size)
        assertTrue(three.leftOut.isEmpty())
    }

    @Test
    fun `an alarm that cannot fit even one notification is reported, not silently dropped`() {
        val plan = PhoneAlarmPlanner.plan((1..8).map { weekly("w$it", it) }, now, zone) // 8 x 7 = 56 even at one burst
        assertEquals(1, plan.burst)
        assertEquals(listOf("w7", "w8"), plan.leftOut) // six fit in 42 notifications, the seventh would make 49
        assertTrue(plan.slots.size <= PhoneAlarmPlanner.ALARM_BUDGET)
    }

    @Test
    fun `a few alarms keep the full burst of three`() {
        val plan = PhoneAlarmPlanner.plan(listOf(weekly("a", 5)), now, zone)
        assertEquals(3, plan.burst)
        assertEquals(21, plan.slots.size)
        assertTrue(plan.leftOut.isEmpty())
    }
}
