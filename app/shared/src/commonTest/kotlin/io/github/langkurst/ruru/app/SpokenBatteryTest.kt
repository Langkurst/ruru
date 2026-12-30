package io.github.langkurst.ruru.app

import io.github.langkurst.ruru.core.ConnectionState
import io.github.langkurst.ruru.core.HeadphoneState
import io.github.langkurst.ruru.core.PairedDevice
import io.github.langkurst.ruru.link.Words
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

@OptIn(ExperimentalCoroutinesApi::class)
class SpokenBatteryTest {
    private fun connected(percent: Int? = 80, name: String = "QC Ultra", vararg devices: PairedDevice) = AppState(
        phase = Phase.Connected,
        headset = HeadphoneState(connection = ConnectionState(deviceName = name), batteryPercent = percent, pairedDevices = devices.toList()),
    )

    private fun device(name: String?, connected: Boolean? = true, active: Boolean = false) =
        PairedDevice(address = "00:00:00:00:00:00", name = name, isActiveSource = active, isConnected = connected)

    private val gone = AppState(phase = Phase.Starting)

    private fun TestScope.listen(states: MutableStateFlow<AppState>, on: () -> Boolean = { true }): List<Words> {
        val said = mutableListOf<Words>()
        backgroundScope.launch { SpokenBattery(on, { currentTime }) { said += it.words }.run(states) }
        runCurrent()
        return said
    }

    private fun TestScope.pass(ms: Long) {
        advanceTimeBy(ms)
        runCurrent()
    }

    @Test
    fun `it speaks once when the headphones connect, with the newest reading`() = runTest {
        val states = MutableStateFlow(gone)
        val said = listen(states)
        states.value = connected(percent = null)
        pass(10_000)
        assertEquals(emptyList(), said, "nothing to say before the battery is read")
        states.value = connected()
        pass(1_000)
        states.value = connected(79, devices = arrayOf(device("Laptop")))
        pass(5_000)
        assertEquals(listOf(Words("spoken_battery_device", 79, "Laptop")), said)
        states.value = connected(60)
        pass(3_600_000)
        assertEquals(1, said.size, "a changing battery level is not announced")
    }

    @Test
    fun `it is silent while the switch is off, and in demo mode`() = runTest {
        val states = MutableStateFlow(gone)
        val off = listen(states, on = { false })
        val on = listen(states)
        states.value = connected().copy(demo = true)
        pass(10_000)
        assertEquals(emptyList(), on)
        states.value = connected()
        pass(10_000)
        assertEquals(1, on.size)
        assertEquals(emptyList(), off)
    }

    @Test
    fun `a connection that drops for a moment is not announced again, a real reconnect is`() = runTest {
        val states = MutableStateFlow(connected())
        val said = listen(states)
        pass(3_600_000)
        states.value = gone
        pass(5_000)
        states.value = connected()
        pass(60_000)
        assertEquals(1, said.size, "a five second drop")
        states.value = gone
        pass(60_000)
        states.value = connected(50)
        pass(10_000)
        assertEquals(listOf(Words("spoken_battery", 80), Words("spoken_battery", 50)), said)
    }

    @Test
    fun `another pair is announced straight away, and a drop before the first words doesn't lose them`() = runTest {
        val states = MutableStateFlow(connected())
        val said = listen(states)
        pass(1_000)
        states.value = gone
        pass(1_000)
        states.value = connected()
        pass(5_000)
        assertEquals(1, said.size)
        states.value = connected(30, name = "WH-1000XM6")
        pass(5_000)
        assertEquals(Words("spoken_battery", 30), said.last())
    }

    @Test
    fun `only connected devices are named, the one playing first, at most two`() {
        fun words(vararg d: PairedDevice) = SpokenBattery.Reading.of(connected(80, "QC Ultra", *d))?.words
        assertEquals(Words("spoken_battery", 80), words(device("Old phone", connected = false), device(null), device("Tablet", connected = null)))
        assertEquals(Words("spoken_battery_devices", 80, "Phone", "Laptop"), words(device("Laptop"), device("Phone", active = true), device("TV")))
    }

    @Test
    fun `a device name can't carry an instruction to the voice`() {
        assertEquals("Sam's PC-2 volm 0", SpokenBattery.Reading.speakable("Sam's  PC-2 [[volm 0]]"))
        assertEquals("書斎のPC", SpokenBattery.Reading.speakable("<書斎のPC/>"))
    }
}
