package io.github.langkurst.ruru.android.sleep

import io.github.langkurst.ruru.sleep.NightAction
import io.github.langkurst.ruru.sleep.NightWindow
import io.github.langkurst.ruru.sleep.SleepAlarm
import io.github.langkurst.ruru.sleep.SleepTimeline
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AlarmArmingTest {
    private val zone = TimeZone.of("Pacific/Auckland")
    private fun at(y: Int, mo: Int, d: Int, h: Int, mi: Int) = LocalDateTime(y, mo, d, h, mi).toInstant(zone).toEpochMilliseconds()

    @Test fun `a wake alarm rings at its next time, tomorrow when this minute has passed`() {
        val a = SleepAlarm("a", 7, 0)
        assertEquals(at(2026, 12, 2, 7, 0), AlarmArming.wake(listOf(a), at(2026, 12, 1, 23, 0), emptyMap(), zone).single().atMillis)
        assertEquals(at(2026, 12, 2, 7, 0), AlarmArming.wake(listOf(a), at(2026, 12, 1, 7, 0), emptyMap(), zone).single().atMillis)
    }

    @Test fun `repeat days are honoured and disabled alarms are not set`() {
        val weekdays = SleepAlarm("w", 6, 30, days = setOf(1, 2, 3, 4, 5))
        // 2026-12-05 is a Saturday: the next weekday is Monday the 7th.
        assertEquals(at(2026, 12, 7, 6, 30), AlarmArming.wake(listOf(weekdays), at(2026, 12, 5, 12, 0), emptyMap(), zone).single().atMillis)
        assertTrue(AlarmArming.wake(listOf(weekdays.copy(enabled = false)), 0, emptyMap(), zone).isEmpty())
    }

    @Test fun `the clock going forward for daylight saving keeps the wall time`() {
        // New Zealand springs forward on 2026-09-27: 7:00 that morning is still 7:00 on the clock.
        val a = SleepAlarm("a", 7, 0)
        assertEquals(at(2026, 9, 27, 7, 0), AlarmArming.wake(listOf(a), at(2026, 9, 26, 22, 0), emptyMap(), zone).single().atMillis)
    }

    @Test fun `after a restart the same alarms come out the same, so re-arming is repeatable`() {
        val list = listOf(SleepAlarm("a", 7, 0), SleepAlarm("b", 8, 15, days = setOf(6, 7)))
        val now = at(2026, 12, 1, 12, 0)
        assertEquals(AlarmArming.wake(list, now, emptyMap(), zone), AlarmArming.wake(list, now, emptyMap(), zone))
        assertEquals(2, AlarmArming.wake(list, now, emptyMap(), zone).size)
    }

    @Test fun `stale ids are the ones no longer wanted`() {
        val now = AlarmArming.wake(listOf(SleepAlarm("a", 7, 0)), 0, emptyMap(), zone)
        assertEquals(setOf("WAKE:gone"), AlarmArming.stale(setOf("WAKE:a", "WAKE:gone"), now))
    }

    @Test fun `a night has stages for noise-off and the end, none in the past`() {
        val line = SleepTimeline(1_000, 100_000, 90_000, 40_000)
        assertEquals(listOf("noise", "end"), AlarmArming.stages(line, 0).map { it.key })
        assertEquals(listOf("end"), AlarmArming.stages(line, 50_000).map { it.key })
        assertTrue(AlarmArming.stages(line, 200_000).isEmpty())
    }

    @Test fun `a night schedule step wakes Ruru two minutes early, or soon when that has passed`() {
        val action = NightAction.ApplyNight(10 * 60_000L, NightWindow(10 * 60_000L, 20 * 60_000L))
        assertEquals(8 * 60_000L, AlarmArming.night(action, 0)!!.atMillis)
        assertEquals(9 * 60_000L + AlarmArming.SOON_MS, AlarmArming.night(action, 9 * 60_000L)!!.atMillis)
        assertNull(AlarmArming.night(null, 0))
    }

    @Test fun `request codes are stable, positive and differ between alarms`() {
        val a = ArmedAlarm(ArmKind.WAKE, "a", 1)
        assertEquals(AlarmArming.requestCode(a), AlarmArming.requestCode(a.copy(atMillis = 99)))
        assertTrue(AlarmArming.requestCode(a) >= 0)
        assertTrue(AlarmArming.requestCode(a) != AlarmArming.requestCode(ArmedAlarm(ArmKind.WAKE, "b", 1)))
    }

    @Test fun `the night schedule keeps Ruru awake only near a step`() {
        val action = NightAction.ApplyNight(100 * 60_000L, NightWindow(100 * 60_000L, 200 * 60_000L))
        assertTrue(!NightKeepAwake.needed(action, 0))
        assertTrue(NightKeepAwake.needed(action, 98 * 60_000L))
        assertTrue(NightKeepAwake.needed(action, 110 * 60_000L), "overdue and waiting for the headphones")
        assertTrue(!NightKeepAwake.needed(action, 130 * 60_000L), "given up after twenty minutes")
        assertTrue(!NightKeepAwake.needed(null, 0))
    }

    @Test fun `broadcasts map to the right job`() {
        assertEquals(ReceiverJob.RING, ReceiverRules.jobFor(ArmKind.WAKE.action))
        assertEquals(ReceiverJob.RING, ReceiverRules.jobFor(ArmKind.SNOOZE.action))
        assertEquals(ReceiverJob.STAGE, ReceiverRules.jobFor(ArmKind.STAGE.action))
        assertEquals(ReceiverJob.NIGHT_STEP, ReceiverRules.jobFor(ArmKind.NIGHT.action))
        assertEquals(ReceiverJob.REARM_ALL, ReceiverRules.jobFor("android.intent.action.BOOT_COMPLETED"))
        assertEquals(ReceiverJob.REARM_ALL, ReceiverRules.jobFor("android.intent.action.TIMEZONE_CHANGED"))
        assertEquals(ReceiverJob.NONE, ReceiverRules.jobFor("something.else"))
    }
}

class ArmLedgerTest {
    private val ring = ArmedAlarm(ArmKind.WAKE, "a", 1_000L)

    @Test fun `an alarm already set at the same time is not set again`() {
        val ledger = ArmLedger()
        assertTrue(ledger.needsSetting(ring, true), "nothing has been set in this run")
        ledger.markSet(ring, true)
        assertTrue(!ledger.needsSetting(ring, true))
    }

    @Test fun `a new time, a change of exact access and a cancelled alarm are set again`() {
        val ledger = ArmLedger()
        ledger.markSet(ring, true)
        assertTrue(ledger.needsSetting(ring.copy(atMillis = 2_000L), true))
        assertTrue(ledger.needsSetting(ring, false))
        ledger.forget(ring.id)
        assertTrue(ledger.needsSetting(ring, true))
    }
}

class AlarmScreenAccessTest {
    @Test fun `the alarm screen is blocked when notifications are off or full-screen alerts are not allowed`() {
        assertTrue(!AlarmScreenAccess.blocked(notificationsOn = true, fullScreenAllowed = true))
        assertTrue(AlarmScreenAccess.blocked(notificationsOn = false, fullScreenAllowed = true))
        assertTrue(AlarmScreenAccess.blocked(notificationsOn = true, fullScreenAllowed = false))
    }
}
