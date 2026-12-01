package io.github.langkurst.ruru.vendors.bose

import io.github.langkurst.ruru.core.ButtonAction
import io.github.langkurst.ruru.core.HeadphoneState
import io.github.langkurst.ruru.core.NoiseSettings
import io.github.langkurst.ruru.core.Sidetone
import io.github.langkurst.ruru.core.TransportControl
import io.github.langkurst.ruru.link.BmapConnection
import io.github.langkurst.ruru.link.Logging
import io.github.langkurst.ruru.link.WriteGuard
import io.github.langkurst.ruru.protocol.BmapOperator
import io.github.langkurst.ruru.protocol.BmapPacket
import io.github.langkurst.ruru.session.QcUltra2Protocol
import io.github.langkurst.ruru.vendors.HeadsetCommand
import io.github.langkurst.ruru.virtual.VirtualProfile
import io.github.langkurst.ruru.virtual.VirtualQcUltra2
import io.github.langkurst.ruru.virtual.VirtualTransport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The Bose write guard is an allow-list: every write the app's commands send on every simulated model
 * passes it, nothing it lists is unused, and a write anywhere else is refused.
 */
class BoseWriteAllowListTest {
    private class Run(val writes: Set<Triple<Int, Int, BmapOperator>>, val problems: List<String>)

    /** Every command the app can send a Bose headset, the night's power off last (it ends the link). */
    private suspend fun TestScope.driveEverything(profile: VirtualProfile): Run {
        val clock = { testScheduler.currentTime }
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        val problems = ArrayList<String>()
        try {
            val device = VirtualQcUltra2(profile = profile, clock = clock)
            device.powerOn()
            val transport = VirtualTransport(device, random = Random(3))
            val conn = BmapConnection(transport, scope, clock = clock)
            val protocol = QcUltra2Protocol(clock = clock)
            val session = BoseSession(conn, protocol)
            var s = session.start(HeadphoneState())
            val original = s.currentModeIndex ?: 0
            val other = s.modes.firstOrNull { it.isConfigured && it.index != original }?.index ?: original
            val eq = s.eq
            val custom = s.modes.firstOrNull { it.isEditable }?.index ?: 5
            val otherDevice = s.pairedDevices.firstOrNull { !it.isActiveSource }?.address ?: "AA:BB:CC:00:00:02"
            val commands = listOfNotNull(
                HeadsetCommand.SetMode(other),
                eq?.let { HeadsetCommand.SetEq(it.copy(bass = if (it.bass < 10) it.bass + 1 else it.bass - 1)) },
                HeadsetCommand.SetNoise(NoiseSettings(cancellingLevel = 6)),
                HeadsetCommand.SetNoise(NoiseSettings(cancellingLevel = 6, ancEnabled = false)),
                HeadsetCommand.SetSidetone(Sidetone.LOW),
                HeadsetCommand.SetMultipoint(s.multipointEnabled != true),
                HeadsetCommand.SetAutoPlayPause(s.autoPlayPause != true),
                HeadsetCommand.SetAutoAnswer(s.autoAnswer != true),
                HeadsetCommand.SetAutoOff(20),
                HeadsetCommand.SetShortcut(ButtonAction.BATTERY_LEVEL),
                HeadsetCommand.SetVoicePrompts(s.voicePrompts?.enabled != true),
                HeadsetCommand.SetTouchControls(s.touchControlsEnabled != true),
                HeadsetCommand.SetDeviceName("Test name"),
                HeadsetCommand.SetLatency(100),
                HeadsetCommand.SetVolume(5),
                HeadsetCommand.Transport(TransportControl.PAUSE),
                HeadsetCommand.SetFavorites(s.modes.filter { it.isConfigured }.map { it.index }.toSet()),
                HeadsetCommand.SaveMode(custom, "Gym", NoiseSettings(cancellingLevel = 4)),
                HeadsetCommand.RemoveMode(custom),
                HeadsetCommand.SwitchDevice(otherDevice),
                HeadsetCommand.SetLeAudio(s.leAudioEnabled != true),
                HeadsetCommand.SetMode(original),
            )
            for (command in commands) {
                s = try {
                    session.run(command, s)
                } catch (e: Exception) {
                    problems += "${command::class.simpleName}: ${e.message}"
                    s
                }
            }
            try { protocol.enterPairingMode(conn, s) } catch (e: Exception) { problems += "pairing: ${e.message}" }
            try { session.run(HeadsetCommand.PowerOff, s) } catch (e: Exception) { problems += "PowerOff: ${e.message}" }
            conn.close()
            val writes = transport.sentRequests().filter { it.operator != BmapOperator.GET }
                .map { Triple(it.block, it.function, it.operator) }.toSet()
            return Run(writes, problems)
        } finally {
            scope.cancel()
        }
    }

    private val profiles = listOf(
        VirtualProfile.QC_ULTRA_1, VirtualProfile.QC_ULTRA_2, VirtualProfile.QC_ULTRA_EARBUDS_2,
        VirtualProfile.QC_EARBUDS_2, VirtualProfile.QC_EARBUDS, VirtualProfile.QC45,
        VirtualProfile.NC700, VirtualProfile.ULTRA_OPEN, VirtualProfile.QC35_II,
    )

    @Test
    fun `every write the app sends on every simulated model is on the allow-list`() = runTest {
        Logging.sink = { _, _, _, _ -> }
        val sent = HashSet<Triple<Int, Int, BmapOperator>>()
        for (profile in profiles) {
            val run = driveEverything(profile)
            val blocked = run.problems.filter { "Blocked for safety" in it }
            assertTrue(blocked.isEmpty(), "the guard refused a write the app makes: $blocked")
            val unlisted = run.writes - WriteGuard.ALLOWED_WRITES
            assertTrue(unlisted.isEmpty(), "sent but not on the allow-list: $unlisted")
            sent += run.writes
        }
        // The list is exactly what is used: each entry is sent by some model, or is one of the few the
        // simulated models can't reach (named here so a new one can't slip in unnoticed).
        val unreachedOnTheSimulator = emptySet<Triple<Int, Int, BmapOperator>>()
        assertEquals(unreachedOnTheSimulator, WriteGuard.ALLOWED_WRITES - sent, "allowed but never sent")
    }

    @Test
    fun `writes outside the list are refused`() {
        fun packet(block: Int, function: Int, op: BmapOperator) = BmapPacket(block, function, op, byteArrayOf(1))
        // A START on the [8.x] block and a SET_GET on the [22.x] Print console: never sent by Ruru.
        for (function in 0..15) {
            assertTrue(WriteGuard.refusalReason(packet(8, function, BmapOperator.START)) != null, "[8.$function] START")
        }
        for (function in 0..8) {
            assertTrue(WriteGuard.refusalReason(packet(22, function, BmapOperator.SET_GET)) != null, "[22.$function] SET_GET")
        }
        // A known function with the wrong operator is refused too: [31.3] is written with START only.
        assertTrue(WriteGuard.refusalReason(packet(31, 3, BmapOperator.SET_GET)) != null)
        assertTrue(WriteGuard.refusalReason(packet(1, 7, BmapOperator.SET)) != null)
        // Reads still go anywhere.
        assertEquals(null, WriteGuard.refusalReason(BmapPacket(8, 1, BmapOperator.GET)))
    }
}
