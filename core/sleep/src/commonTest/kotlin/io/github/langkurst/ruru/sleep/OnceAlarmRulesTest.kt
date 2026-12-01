package io.github.langkurst.ruru.sleep

import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class OnceAlarmRulesTest {
    private val zone = TimeZone.of("Pacific/Auckland")
    private val evening = at(zone, 2025, 12, 1, 21, 0)
    private val alarm = SleepAlarm(id = "a", hour = 7, minute = 0)

    @Test
    fun `a once-only alarm that has rung is switched off, not armed for tomorrow`() {
        val armed = OnceAlarmRules.armedNow(listOf(alarm), evening, zone)
        assertEquals(listOf(OnceArmed("a", 7, 0, at(zone, 2025, 12, 2, 7, 0))), armed)
        // Ruru is opened after it rang at 07:00.
        val morning = at(zone, 2025, 12, 2, 8, 30)
        assertEquals(setOf("a"), OnceAlarmRules.expired(listOf(alarm), armed, morning))
        // The old behaviour: the planner alone hands back tomorrow, which is what re-armed the alarm.
        assertEquals(at(zone, 2025, 12, 3, 7, 0), SleepPlanner.nextRing(alarm, morning, zone))
    }

    @Test
    fun `an alarm that has not rung yet is left on`() {
        val armed = OnceAlarmRules.armedNow(listOf(alarm), evening, zone)
        assertTrue(OnceAlarmRules.expired(listOf(alarm), armed, at(zone, 2025, 12, 2, 6, 59)).isEmpty())
    }

    @Test
    fun `an edited time, a repeating alarm and an unknown alarm are never expired`() {
        val armed = OnceAlarmRules.armedNow(listOf(alarm), evening, zone)
        val morning = at(zone, 2025, 12, 2, 8, 30)
        assertTrue(OnceAlarmRules.expired(listOf(alarm.copy(hour = 9)), armed, morning).isEmpty(), "moved to 09:00, so a new time")
        assertTrue(OnceAlarmRules.expired(listOf(alarm.copy(days = setOf(2))), armed, morning).isEmpty())
        assertTrue(OnceAlarmRules.expired(listOf(alarm.copy(id = "b")), armed, morning).isEmpty())
        assertTrue(OnceAlarmRules.armedNow(listOf(alarm.copy(days = setOf(2)), alarm.copy(id = "off", enabled = false)), evening, zone).isEmpty())
    }

    @Test
    fun `the armed times survive being saved and damaged text reads as nothing`() {
        val armed = OnceAlarmRules.armedNow(listOf(alarm), evening, zone)
        assertEquals(armed, OnceAlarmRules.decode(OnceAlarmRules.encode(armed)))
        assertTrue(OnceAlarmRules.decode("{not json").isEmpty())
        assertTrue(OnceAlarmRules.decode(null).isEmpty())
    }
}
