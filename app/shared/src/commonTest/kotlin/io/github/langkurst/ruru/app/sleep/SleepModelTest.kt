package io.github.langkurst.ruru.app.sleep

import io.github.langkurst.ruru.app.settings.MemorySettingsStore
import io.github.langkurst.ruru.sleep.AlarmOutput
import io.github.langkurst.ruru.sleep.EndOutcome
import io.github.langkurst.ruru.sleep.HeadsetAbilities
import io.github.langkurst.ruru.sleep.SleepAlarm
import io.github.langkurst.ruru.sleep.SleepNoteCode
import io.github.langkurst.ruru.sleep.SleepPlan
import io.github.langkurst.ruru.sleep.SleepSessionState
import io.github.langkurst.ruru.sleep.SleepStorage
import io.github.langkurst.ruru.ui.pages.sleepNoteText
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SleepModelTest {
    private val zone = TimeZone.UTC
    private var now = LocalDateTime(2026, 12, 1, 22, 0).toInstant(zone).toEpochMilliseconds()
    private val store = MemorySettingsStore()
    private val engine = FakeSleepEngine(clock = { now })
    private fun model() = SleepModel(store, engine, { now }, { zone })

    @Test fun `the plan is kept and read back, and held to what the tab allows`() {
        val m = model()
        m.setDuration(5)
        assertEquals(SleepPlan.MIN_MINUTES, m.plan.value.durationMinutes)
        m.setDuration(120)
        assertEquals(120, model().plan.value.durationMinutes, "a new model reads what was saved")
    }

    @Test fun `up to three sounds, each once`() {
        val m = model()
        m.updatePlan { it.copy(layers = emptyList()) }
        assertTrue(m.addSound("rain"))
        assertFalse(m.addSound("rain"))
        assertTrue(m.addSound("ocean"))
        assertTrue(m.addSound("fire"))
        assertFalse(m.addSound("fan"), "a fourth does not fit")
        m.setGain("rain", 0.2f)
        assertEquals(0.2f, m.plan.value.layers.first { it.soundId == "rain" }.gain)
        m.removeSound("ocean")
        assertEquals(listOf("rain", "fire"), m.plan.value.layers.map { it.soundId })
    }

    @Test fun `a mix is saved once, brought back with a tap and deleted`() {
        val m = model()
        m.updatePlan { it.copy(layers = emptyList()) }
        assertNull(m.saveMix("nothing"), "a mix with no sound is not kept")
        m.addSound("rain"); m.addSound("ocean")
        val id = assertNotNull(m.saveMix("Rain + Ocean"))
        assertEquals(id, m.saveMix("again"), "the same mix is not kept twice")
        m.removeSound("ocean")
        m.applyMix(id)
        assertEquals(listOf("rain", "ocean"), m.plan.value.layers.map { it.soundId })
        assertEquals(1, model().mixes.value.size)
        m.deleteMix(id)
        assertTrue(model().mixes.value.isEmpty())
    }

    @Test fun `alarms are kept, switched, deleted and each change is handed to the engine`() {
        val m = model()
        val a = m.newAlarm(6, 45)
        m.saveAlarm(a.copy(days = setOf(1, 9)))
        assertEquals(setOf(1), m.alarms.value.single().days, "a day that does not exist is dropped")
        assertEquals(1, engine.armed.size)
        m.setAlarmOn(a.id, false)
        assertFalse(engine.armed.single().enabled)
        assertFalse(model().alarms.value.single().enabled)
        m.deleteAlarm(a.id)
        assertTrue(engine.armed.isEmpty())
    }

    @Test fun `tonight names the next alarm and what happens to the headphones`() {
        val m = model()
        m.saveAlarm(SleepAlarm("a", 7, 0, output = AlarmOutput.EARBUDS))
        m.updatePlan { it.copy(endAction = io.github.langkurst.ruru.sleep.SleepEndAction.DISCONNECT) }
        val t = m.tonight(HeadsetAbilities())
        assertEquals("a", t.nextAlarm?.id)
        assertEquals(LocalDateTime(2026, 12, 2, 7, 0).toInstant(zone).toEpochMilliseconds(), t.nextAlarmAtMillis)
        // Disconnecting is not possible here and an earbuds alarm is set: the choice stands and the alarm moves to the phone.
        assertEquals(EndOutcome.STAYS_CONNECTED_CANT, t.endOutcome)
        assertTrue(t.alarmMovesToPhone)
    }

    @Test fun `start asks the engine once and does nothing while a night runs`() {
        val m = model()
        m.start()
        assertTrue(engine.session.value is SleepSessionState.Running)
        val before = engine.session.value
        m.start()
        assertEquals(before, engine.session.value)
    }

    @Test fun `the saved shapes are the ones the backup carries`() {
        val m = model()
        m.saveAlarm(m.newAlarm())
        assertNotNull(store.getString(SleepStorage.SLEEP_ALARMS_KEY))
        m.setDuration(90)
        assertNotNull(store.getString(SleepStorage.SLEEP_PLAN_KEY))
    }

    @Test fun `every night note has words except the one that is only a reason`() {
        for (code in SleepNoteCode.entries) {
            if (code == SleepNoteCode.POWER_OFF_FALLBACK) assertNull(sleepNoteText(code)) else assertNotNull(sleepNoteText(code), code.name)
        }
    }

    @Test fun `format helpers`() {
        assertEquals(DaysKind.ONCE, daysKind(emptySet()))
        assertEquals(DaysKind.WEEKDAYS, daysKind(setOf(1, 2, 3, 4, 5)))
        assertEquals(DaysKind.WEEKENDS, daysKind(setOf(7, 6)))
        assertEquals(DaysKind.EVERY_DAY, daysKind((1..7).toSet()))
        assertEquals(DaysKind.SOME, daysKind(setOf(2, 4)))
        assertEquals("1:30", countdownText(90 * 60_000L))
        assertEquals("0:01", countdownText(1))
        assertEquals("0:00", countdownText(-5))
        assertEquals(listOf(null, 0, 15, 30, 60, 120), noiseOffChoices(120))
        assertEquals(listOf(null, 0, 15, 30), noiseOffChoices(30))
        assertEquals(8, SleepDurationChoices.size)
    }
}
