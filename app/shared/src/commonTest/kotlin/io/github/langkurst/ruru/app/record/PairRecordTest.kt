package io.github.langkurst.ruru.app.record

import io.github.langkurst.ruru.app.AppState
import io.github.langkurst.ruru.app.Feature
import io.github.langkurst.ruru.app.Phase
import io.github.langkurst.ruru.app.settings.MemorySettingsStore
import io.github.langkurst.ruru.core.BatteryDetail
import io.github.langkurst.ruru.core.BatteryLevel
import io.github.langkurst.ruru.core.ConnectionState
import io.github.langkurst.ruru.core.ConnectionStatus
import io.github.langkurst.ruru.core.DeviceInfo
import io.github.langkurst.ruru.core.HeadphoneState
import io.github.langkurst.ruru.core.Sidetone
import io.github.langkurst.ruru.core.VoicePrompts
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class PairRecordTest {
    private val old = PairLook("1.0", setOf(Feature.BATTERY, Feature.VOICE_PROMPTS, Feature.AUTO_OFF), mapOf(Feature.AUTO_OFF to "20", Feature.VOICE_PROMPTS to "true"))

    @Test
    fun `an update shows what went, what came and what is set differently`() {
        val new = PairLook("2.0", setOf(Feature.BATTERY, Feature.AUTO_OFF, Feature.TOUCH), mapOf(Feature.AUTO_OFF to "5", Feature.TOUCH to "true"))
        val r = PairRecord("2027-01-01").seen(old, "2027-01-01").seen(new, "2027-02-03")
        assertEquals(listOf(FirmwareChange("2027-02-03", "1.0", "2.0", lost = setOf(Feature.VOICE_PROMPTS), gained = setOf(Feature.TOUCH), changed = setOf(Feature.AUTO_OFF))), r.changes)
    }

    @Test
    fun `a read that failed once is not a feature gone`() {
        val new = old.copy(firmware = "2.0")
        val half = PairLook("2.0", setOf(Feature.BATTERY), emptyMap())
        val afterHalf = PairRecord("d").seen(old, "d").seen(half, "e")
        assertEquals(setOf(Feature.VOICE_PROMPTS, Feature.AUTO_OFF), afterHalf.changes.single().lost)
        assertEquals(emptySet(), afterHalf.seen(new, "f").changes.single().lost, "it answered on a later day after all")

        val missedBefore = PairRecord("d").seen(old, "d").seen(PairLook("1.0", setOf(Feature.BATTERY), emptyMap()), "e").seen(new, "f")
        assertEquals(emptySet(), missedBefore.changes.single().gained, "what worked once on the old version isn't new")
    }

    @Test
    fun `the hours need three steps, and the newest months decide`() {
        val r = PairRecord("d", look = old).used(BatteryUse(20, 240), "1.0", "2027-01")
        assertNull(r.hours)
        assertEquals(20, r.used(BatteryUse(10, 120), "1.0", "2027-01").hours)
        val worn = r.used(BatteryUse(200, 2_400), "1.0", "2027-01").used(BatteryUse(200, 1_200), "1.0", "2027-09")
        assertEquals(10, worn.hours, "January's 20 hours don't hide what September shows")
        assertEquals(20, worn.watchedHours)
    }

    @Test
    fun `the version before is put beside it only when both are known`() {
        val r = PairRecord("d", look = old).used(BatteryUse(100, 1_260), "1.0", "2027-01").seen(old.copy(firmware = "2.0"), "e")
        assertNull(r.hours)
        assertNull(r.earlier)
        assertEquals("1.0" to 21, r.used(BatteryUse(30, 306), "2.0", "2027-02").earlier)
    }

    @Test
    fun `what is kept reads back the same, and a damaged text gives nothing`() {
        val r = PairRecord("2027-01-01", old, listOf(MonthOfUse("1.0", "2027-01", BatteryUse(30, 400))), listOf(FirmwareChange("2027-01-02", "0.9", "1.0", setOf(Feature.TOUCH), emptySet(), setOf(Feature.AUTO_OFF))))
        assertEquals(mapOf("my pair" to r), PairRecords.read(PairRecords.write(mapOf("my pair" to r))))
        for (bad in listOf(null, "", "{", "[]", "{\"version\": 2, \"pairs\": {}}", "{\"version\": 1, \"pairs\": {\"a\": 3, \"b\": {}}}")) assertEquals(emptyMap(), PairRecords.read(bad), "$bad")
    }

    // The recorder, on a made-up clock.

    private val store = MemorySettingsStore()
    private val records = PairRecords(store)
    private val name = "Bose QC Ultra Headphones"

    private fun connected(percent: Int? = 90, firmware: String = "1.0", prompts: Boolean = true) = AppState(
        phase = Phase.Connected,
        headset = HeadphoneState(
            connection = ConnectionState(ConnectionStatus.CONNECTED, name, "00:11:22:33:44:55"),
            batteryPercent = percent, isCharging = false, sidetone = Sidetone.LOW,
            voicePrompts = if (prompts) VoicePrompts(true, 0) else null,
            info = DeviceInfo(firmwareVersion = firmware, bluetoothAddress = "00:11:22:33:44:55", serialNumber = "123456789", modelName = "QC Ultra Headphones"),
        ),
    )

    private fun TestScope.record(state: MutableStateFlow<AppState>) {
        backgroundScope.launch { PairRecorder(records, nowMs = { currentTime }, today = { "2027-01-01" }).run(state) }
        runCurrent()
    }

    private fun TestScope.minutes(n: Int) { advanceTimeBy(n * 60_000L); runCurrent() }
    private val only get() = records.records.value.values.singleOrNull()

    @Test
    fun `nothing is kept until the person turns it on, and turning it off deletes it`() = runTest {
        val state = MutableStateFlow(connected())
        record(state); minutes(10)
        assertFalse(store.contains(PairRecords.KEY_PAIRS))
        records.turn(true); minutes(2)
        assertEquals("1.0", only?.look?.firmware)
        assertTrue(store.contains(PairRecords.KEY_PAIRS))
        records.turn(false); minutes(10)
        assertNull(only)
        assertFalse(store.contains(PairRecords.KEY_PAIRS))
    }

    @Test
    fun `a day of listening gives the hours, and an update what changed`() = runTest {
        records.turn(true)
        val state = MutableStateFlow(connected(90))
        record(state); minutes(30)
        for (p in listOf(80, 70, 60, 50)) { state.value = connected(p); minutes(120) }
        assertEquals(20, only?.hours)
        state.value = AppState(phase = Phase.NoHeadset(null, null)); minutes(5)
        state.value = connected(50, firmware = "2.0", prompts = false); runCurrent()
        assertEquals(emptyList(), only?.changes, "not before the headphones have settled")
        minutes(2)
        assertEquals("1.0" to "2.0", only?.changes?.single()?.let { it.from to it.to })
        assertEquals(setOf(Feature.VOICE_PROMPTS), only?.changes?.single()?.lost)
        assertEquals(only, PairRecords(store).records.value.values.single(), "and it is there after a restart")
    }

    @Test
    fun `no address and no serial number is ever kept`() = runTest {
        records.turn(true)
        record(MutableStateFlow(connected())); minutes(3)
        val kept = assertNotNull(store.getString(PairRecords.KEY_PAIRS))
        assertFalse("00:11" in kept || "123456789" in kept, kept)
    }

    @Test
    fun `demo mode is never recorded, and earbuds get no battery figure`() = runTest {
        records.turn(true)
        val state = MutableStateFlow(connected().copy(demo = true))
        record(state); minutes(5)
        assertNull(only)
        fun buds(p: Int) = connected(p).let { it.copy(headset = it.headset.copy(battery = BatteryDetail(left = BatteryLevel(p), right = BatteryLevel(p)))) }
        for (p in listOf(90, 80, 70, 60, 50)) { state.value = buds(p); minutes(120) }
        assertEquals(emptyList(), only?.months)
    }
}
