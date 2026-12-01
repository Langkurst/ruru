package io.github.langkurst.ruru.sleep

import io.github.langkurst.ruru.core.ModeMeaning
import io.github.langkurst.ruru.core.ModeRef
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PhoneAlarmPlannerTest {
    private val zone = TimeZone.of("Pacific/Auckland")
    // Monday 1 December 2025, 21:00.
    private val now = at(zone, 2025, 12, 1, 21, 0)

    private fun alarm(id: String, h: Int, m: Int, days: Set<Int> = emptySet(), enabled: Boolean = true, label: String? = null) =
        SleepAlarm(id = id, hour = h, minute = m, days = days, enabled = enabled, label = label)

    @Test
    fun `a one-off alarm is three notifications thirty seconds apart on its date`() {
        val slots = PhoneAlarmPlanner.slots(listOf(alarm("a", 7, 0)), now, zone)
        assertEquals(3, slots.size)
        assertEquals(listOf(7 * 3600, 7 * 3600 + 30, 7 * 3600 + 60), slots.map { it.secondOfDay })
        assertTrue(slots.all { it.isoDay == null && it.date == LocalDate(2025, 12, 2) })
        assertEquals(listOf(0, 1, 2), slots.map { it.burstIndex })
        assertEquals(slots[0].firstAtMillis + 30_000, slots[1].firstAtMillis)
        assertEquals(at(zone, 2025, 12, 2, 7, 0), slots[0].firstAtMillis)
        assertEquals(3, slots.map { it.id }.toSet().size, "every slot has its own id")
    }

    @Test
    fun `a repeating alarm is one weekly notification per day and burst`() {
        val slots = PhoneAlarmPlanner.slots(listOf(alarm("w", 6, 30, setOf(1, 3, 5))), now, zone)
        assertEquals(9, slots.size)
        assertTrue(slots.all { it.date == null })
        assertEquals(setOf(1, 3, 5), slots.map { it.isoDay }.toSet())
        assertEquals(9, slots.map { it.id }.toSet().size)
    }

    @Test
    fun `a burst that crosses midnight lands on the next weekday`() {
        val slots = PhoneAlarmPlanner.slots(listOf(alarm("m", 23, 59, setOf(7))), now, zone)
        val byBurst = slots.associateBy { it.burstIndex }
        assertEquals(7, byBurst.getValue(0).isoDay)
        assertEquals(23 * 3600 + 59 * 60, byBurst.getValue(0).secondOfDay)
        assertEquals(7, byBurst.getValue(1).isoDay, "Sunday 23:59:30 is still Sunday")
        assertEquals(1, byBurst.getValue(2).isoDay, "Monday 00:00:00 is the next weekday")
        assertEquals(0, byBurst.getValue(2).secondOfDay)
    }

    @Test
    fun `disabled alarms are left out and the soonest comes first`() {
        val slots = PhoneAlarmPlanner.slots(
            listOf(alarm("late", 9, 0), alarm("off", 5, 0, enabled = false), alarm("early", 6, 0)),
            now, zone,
        )
        assertEquals(listOf("early", "late"), slots.map { it.alarmId }.distinct())
    }

    @Test
    fun `the budget keeps whole alarms and drops later ones`() {
        val many = (0 until 10).map { alarm("a$it", 6, it, setOf(1, 2, 3, 4, 5, 6, 7)) }
        val slots = PhoneAlarmPlanner.slots(many, now, zone)
        // Daily alarms are 21 notifications each with three to a burst, so the bursts shrink to one (7 each): six fit in 48, a seventh would not.
        assertEquals(42, slots.size)
        assertEquals(6, slots.map { it.alarmId }.distinct().size)
        assertTrue(slots.size <= PhoneAlarmPlanner.ALARM_BUDGET)
        assertTrue(PhoneAlarmPlanner.ALARM_BUDGET < PhoneAlarmPlanner.MAX_PENDING)
    }

    @Test
    fun `night reminders are one weekly notification per night at bedtime`() {
        val schedule = NightSchedule(on = true, bedtime = LocalTime(22, 30), wake = LocalTime(7, 0), days = setOf(5, 6))
        val slots = PhoneAlarmPlanner.nightReminders(schedule)
        assertEquals(listOf(5, 6), slots.map { it.isoDay })
        assertTrue(slots.all { it.secondOfDay == 22 * 3600 + 30 * 60 })
        assertTrue(slots.all { it.id.startsWith(PhoneAlarmPlanner.NIGHT_PREFIX) })
        assertTrue(PhoneAlarmPlanner.nightReminders(schedule.copy(on = false)).isEmpty())
        assertTrue(PhoneAlarmPlanner.nightReminders(schedule.copy(days = emptySet())).isEmpty())
        assertTrue(PhoneAlarmPlanner.nightReminders(schedule.copy(wake = schedule.bedtime)).isEmpty())
    }

    @Test
    fun `the night text says Quiet only for the Quiet mode`() {
        assertEquals(AlarmTextKind.NIGHT_QUIET, PhoneAlarmPlanner.nightTextKind(NightSchedule()))
        assertEquals(
            AlarmTextKind.NIGHT_OTHER,
            PhoneAlarmPlanner.nightTextKind(NightSchedule(nightMode = ModeRef(ModeMeaning.OFF))),
        )
    }

    @Test
    fun `an alarm's own label is its title`() {
        assertEquals("Gym", PhoneAlarmPlanner.alarmTitle(alarm("g", 6, 0, label = "  Gym "), "Alarm"))
        assertEquals("Alarm", PhoneAlarmPlanner.alarmTitle(alarm("g", 6, 0, label = "  "), "Alarm"))
        assertEquals("Alarm", PhoneAlarmPlanner.alarmTitle(null, "Alarm"))
    }

    @Test
    fun `an iPhone can lock touch and silence prompts but not set Do Not Disturb or cap the volume`() {
        assertEquals(setOf(NightExtra.TOUCH_LOCK, NightExtra.PROMPTS_OFF), PhoneAlarmPlanner.supportedExtras())
    }

    @Test
    fun `only a system alarm rings through Silent`() {
        assertEquals(AlarmReliability.RINGS_THROUGH_SILENT, PhoneAlarmPlanner.reliability(true))
        assertEquals(AlarmReliability.CAN_BE_MUTED, PhoneAlarmPlanner.reliability(false))
        assertNull(PhoneAlarmPlanner.slots(listOf(alarm("x", 1, 0, enabled = false)), now, zone).firstOrNull())
    }
}
