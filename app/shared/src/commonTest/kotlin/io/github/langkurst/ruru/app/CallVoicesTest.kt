package io.github.langkurst.ruru.app

import io.github.langkurst.ruru.app.night.NightHeadset
import io.github.langkurst.ruru.core.ConnectionState
import io.github.langkurst.ruru.core.ConnectionStatus
import io.github.langkurst.ruru.core.HeadphoneState
import io.github.langkurst.ruru.core.ListeningMode
import io.github.langkurst.ruru.core.NoiseSettings
import io.github.langkurst.ruru.vendors.HeadsetCommand
import io.github.langkurst.ruru.vendors.HeadsetCommand.SetMode
import io.github.langkurst.ruru.vendors.HeadsetCommand.SetNoise
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class CallVoicesTest {
    private val quietest = NoiseSettings(cancellingLevel = 10)
    private val softer = NoiseSettings(cancellingLevel = 4)

    private inner class Fake(mode: Int? = QUIET, connected: Boolean = true, aware: Boolean = true) : NightHeadset {
        val state = MutableStateFlow(
            HeadphoneState(
                connection = link(connected),
                modes = listOf(
                    ListeningMode(QUIET, "Quiet", isPreset = true, isEditable = false, isConfigured = true, settings = quietest),
                    ListeningMode(AWARE, "Aware", isPreset = true, isEditable = false, isConfigured = aware),
                    ListeningMode(MINE, "Desk", isPreset = false, isEditable = true, isConfigured = true),
                ),
                currentModeIndex = mode,
                noise = quietest,
            ),
        )
        val sent = mutableListOf<HeadsetCommand>()
        var refusals = 0
        override val headset: Flow<HeadphoneState> = state

        override suspend fun send(command: HeadsetCommand): Boolean {
            sent += command
            if (refusals > 0) { refusals--; return false }
            when (command) {
                is SetMode -> state.update { it.copy(currentModeIndex = command.index, noise = quietest) } // a mode brings its own noise level
                is SetNoise -> state.update { it.copy(noise = command.settings) }
                else -> Unit
            }
            return true
        }

        fun link(on: Boolean, address: String = "00:11:22:33:44:55") = ConnectionState(if (on) ConnectionStatus.CONNECTED else ConnectionStatus.DISCONNECTED, "Buds", address)
        fun connect(on: Boolean, address: String = "00:11:22:33:44:55") = state.update { it.copy(connection = link(on, address)) }
        fun picks(mode: Int) = state.update { it.copy(currentModeIndex = mode) }
    }

    private fun TestScope.follow(fake: Fake) = MutableStateFlow(false).also { call ->
        backgroundScope.launch { CallVoices(fake).run(call) }
        pass(60_000)
    }

    private fun TestScope.pass(ms: Long) { advanceTimeBy(ms); runCurrent() }

    @Test
    fun `a call lets voices in, and its end brings the old mode back`() = runTest {
        val fake = Fake(MINE); val call = follow(fake)
        call.value = true; pass(1_900)
        assertEquals(emptyList(), fake.sent, "not in the first two seconds")
        pass(200)
        assertEquals(listOf<HeadsetCommand>(SetMode(AWARE)), fake.sent)
        pass(3_600_000)
        call.value = false; pass(5_900)
        assertEquals(1, fake.sent.size, "not in the first six seconds after")
        pass(200)
        assertEquals(listOf<HeadsetCommand>(SetMode(AWARE), SetMode(MINE)), fake.sent)
    }

    @Test
    fun `a noise level set by hand comes back too`() = runTest {
        val fake = Fake(); fake.state.update { it.copy(noise = softer) }
        val call = follow(fake)
        call.value = true; pass(10_000); call.value = false; pass(10_000)
        assertEquals(listOf(SetMode(AWARE), SetMode(QUIET), SetNoise(softer)), fake.sent)
    }

    @Test
    fun `a microphone used for a moment changes nothing`() = runTest {
        val fake = Fake(); val call = follow(fake)
        call.value = true; pass(1_500); call.value = false; pass(60_000)
        assertEquals(emptyList(), fake.sent)
    }

    @Test
    fun `a short gap in the call changes nothing`() = runTest {
        val fake = Fake(); val call = follow(fake)
        call.value = true; pass(30_000)
        call.value = false; pass(5_000); call.value = true; pass(30_000)
        assertEquals(1, fake.sent.size)
        call.value = false; pass(30_000)
        assertEquals(listOf<HeadsetCommand>(SetMode(AWARE), SetMode(QUIET)), fake.sent)
    }

    @Test
    fun `a mode picked during the call stays, also after a gap`() = runTest {
        val fake = Fake(); val call = follow(fake)
        call.value = true; pass(30_000)
        fake.picks(MINE)
        call.value = false; pass(5_000); call.value = true; pass(30_000); call.value = false; pass(30_000)
        assertEquals(listOf<HeadsetCommand>(SetMode(AWARE)), fake.sent)
    }

    @Test
    fun `headphones already in Aware, or without it, are left alone`() = runTest {
        for (fake in listOf(Fake(AWARE), Fake(aware = false))) {
            val call = follow(fake)
            call.value = true; pass(30_000); call.value = false; pass(30_000)
            assertEquals(emptyList(), fake.sent)
        }
    }

    @Test
    fun `headphones put on during a call follow it, and ones put on after it do not`() = runTest {
        val fake = Fake(connected = false); val call = follow(fake)
        call.value = true; pass(60_000)
        assertEquals(emptyList(), fake.sent)
        fake.connect(true); pass(10)
        assertEquals(listOf<HeadsetCommand>(SetMode(AWARE)), fake.sent)

        val late = Fake(connected = false); val other = follow(late)
        other.value = true; pass(60_000); other.value = false; pass(60_000)
        late.connect(true); pass(60_000)
        assertEquals(emptyList(), late.sent)
    }

    @Test
    fun `headphones away at the end get their mode back when they return soon, and not when others connect or it takes long`() = runTest {
        fun ends(back: Long, address: String): List<HeadsetCommand> {
            val fake = Fake(); val call = follow(fake)
            call.value = true; pass(10_000)
            fake.connect(false); call.value = false; pass(back)
            fake.connect(true, address); pass(10_000)
            return fake.sent
        }
        assertEquals(listOf(SetMode(AWARE), SetMode(QUIET)), ends(60_000, "00:11:22:33:44:55"))
        assertEquals(listOf(SetMode(AWARE)), ends(60_000, "AA:BB:CC:DD:EE:FF"))
        assertEquals(listOf(SetMode(AWARE)), ends(3_600_000, "00:11:22:33:44:55"))
    }

    @Test
    fun `a refused change is tried once more, and a call that never got through has nothing to put back`() = runTest {
        val once = Fake().apply { refusals = 1 }; val call = follow(once)
        call.value = true; pass(10_000)
        assertEquals(listOf<HeadsetCommand>(SetMode(AWARE), SetMode(AWARE)), once.sent)
        assertEquals(AWARE, once.state.value.currentModeIndex)

        val never = Fake().apply { refusals = 99 }; val other = follow(never)
        other.value = true; pass(10_000); other.value = false; pass(10_000)
        assertEquals(2, never.sent.size)
        assertEquals(QUIET, never.state.value.currentModeIndex)
    }

    private companion object {
        const val QUIET = 0
        const val AWARE = 1
        const val MINE = 4
    }
}
