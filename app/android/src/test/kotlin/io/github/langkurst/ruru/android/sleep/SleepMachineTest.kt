package io.github.langkurst.ruru.android.sleep

import io.github.langkurst.ruru.sleep.AlarmOutput
import io.github.langkurst.ruru.sleep.SleepAlarm
import io.github.langkurst.ruru.sleep.SleepEndAction
import io.github.langkurst.ruru.sleep.SleepLayer
import io.github.langkurst.ruru.sleep.SleepPlan
import io.github.langkurst.ruru.sleep.SleepSessionState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class SleepMachineTest {
    private var now = 1_000_000L
    private val machine = SleepMachine { now }
    private val minute = 60_000L
    private val plan = SleepPlan(durationMinutes = 30, layers = listOf(SleepLayer("rain")), noiseOffAfterMinutes = 15, endAction = SleepEndAction.DISCONNECT)

    @Test fun `a night begins once and says what to play`() {
        val fx = machine.start(plan)
        assertIs<SleepEffect.BeginNight>(fx.single())
        assertIs<SleepSessionState.Running>(machine.state.value)
        assertTrue(machine.start(plan).isEmpty(), "a second start while running does nothing")
    }

    @Test fun `noise cancelling goes off once at its minute and the night ends at the timer with the end action of the plan`() {
        machine.start(plan)
        now += 14 * minute
        assertTrue(machine.tick().isEmpty())
        now += 2 * minute
        assertEquals(listOf<SleepEffect>(SleepEffect.NoiseOff), machine.tick())
        assertTrue(machine.tick().isEmpty(), "only once")
        now += 14 * minute
        val end = machine.tick()
        assertEquals(SleepEffect.EndNight(SleepEndAction.DISCONNECT, byPerson = false), end[0])
        assertEquals(SleepEffect.Finished, end[1])
        assertIs<SleepSessionState.Idle>(machine.state.value)
    }

    @Test fun `stopping by hand never switches the headphones off or disconnects them`() {
        machine.start(plan)
        val fx = machine.stop()
        assertEquals(SleepEffect.EndNight(SleepEndAction.STOP_SOUNDS, byPerson = true), fx[0])
        assertIs<SleepSessionState.Idle>(machine.state.value)
        assertTrue(machine.stop().isEmpty())
    }

    @Test fun `plus minutes moves the end and says so`() {
        machine.start(plan)
        val moved = assertIs<SleepEffect.TimelineMoved>(machine.extend(15).single())
        assertEquals(1_000_000L + 45 * minute, moved.timeline.endsAtMillis)
        now += 40 * minute
        assertTrue(machine.tick().none { it is SleepEffect.EndNight })
    }

    @Test fun `a demo night can be one minute long`() {
        machine.start(plan, lengthMillis = minute)
        now += minute + 1
        assertTrue(machine.tick().any { it is SleepEffect.EndNight })
    }

    private val alarm = SleepAlarm("a", 7, 0, output = AlarmOutput.EARBUDS, snoozeMinutes = 10)

    @Test fun `an alarm during a night ends the night first and rings on the phone when the earbuds are away`() {
        machine.start(plan)
        val fx = machine.ring(alarm, earbudsReachable = false)
        assertIs<SleepEffect.EndNight>(fx[0])
        val ring = assertIs<SleepEffect.Ring>(fx[1])
        assertEquals(AlarmOutput.PHONE, ring.output)
        assertTrue(ring.phoneFallback)
    }

    @Test fun `an earbuds alarm nobody stops also rings on the phone after a minute`() {
        machine.ring(alarm, earbudsReachable = true)
        now += 59_000
        assertTrue(machine.tick().isEmpty())
        now += 1_500
        assertEquals(listOf<SleepEffect>(SleepEffect.AlsoRingOnPhone(alarm)), machine.tick())
        assertEquals(AlarmOutput.BOTH, (machine.state.value as SleepSessionState.Ringing).output)
    }

    @Test fun `snooze silences it and sets the next ring, stop clears it`() {
        machine.ring(alarm, true)
        val fx = machine.snooze()
        assertEquals(SleepEffect.StopRinging, fx[0])
        assertEquals(SleepEffect.ArmSnooze("a", now + 10 * minute), fx[1])
        assertIs<SleepSessionState.Snoozed>(machine.state.value)
        assertEquals(listOf<SleepEffect>(SleepEffect.StopRinging, SleepEffect.Finished), machine.dismiss())
        assertIs<SleepSessionState.Idle>(machine.state.value)
    }

    @Test fun `an alarm that cannot snooze ignores snooze`() {
        machine.ring(alarm.copy(snoozeMinutes = null), true)
        assertTrue(machine.snooze().isEmpty())
        assertIs<SleepSessionState.Ringing>(machine.state.value)
    }

    @Test fun `an alarm nobody answers gives up after ten minutes`() {
        machine.ring(alarm.copy(output = AlarmOutput.PHONE), true)
        now += SleepMachine.RING_LIMIT_MS
        assertTrue(SleepEffect.StopRinging in machine.tick())
        assertIs<SleepSessionState.Idle>(machine.state.value)
    }
}
