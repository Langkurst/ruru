package io.github.langkurst.ruru.app

import io.github.langkurst.ruru.app.night.NightHeadset
import io.github.langkurst.ruru.core.HeadphoneCommandException
import io.github.langkurst.ruru.core.HeadphoneEq
import io.github.langkurst.ruru.core.NoiseSettings
import io.github.langkurst.ruru.link.ByteTransport
import io.github.langkurst.ruru.link.ExplainedConnectException
import io.github.langkurst.ruru.link.HeadsetCandidate
import io.github.langkurst.ruru.link.HeadsetPlatform
import io.github.langkurst.ruru.link.LinkRoute
import io.github.langkurst.ruru.link.RouteKind
import io.github.langkurst.ruru.link.Logging
import io.github.langkurst.ruru.link.Words
import io.github.langkurst.ruru.protocol.BmapError
import io.github.langkurst.ruru.protocol.BmapException
import io.github.langkurst.ruru.protocol.BmapOperator
import io.github.langkurst.ruru.protocol.FunctionAddress
import io.github.langkurst.ruru.protocol.bose.QcUltra2
import io.github.langkurst.ruru.session.QcUltra2Protocol
import io.github.langkurst.ruru.virtual.VirtualProfile
import io.github.langkurst.ruru.virtual.VirtualQcUltra2
import io.github.langkurst.ruru.virtual.VirtualTransport
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlin.test.AfterTest
import io.github.langkurst.ruru.vendors.AdvertVendor
import io.github.langkurst.ruru.vendors.DeviceFamily
import io.github.langkurst.ruru.vendors.HeadsetCommand
import io.github.langkurst.ruru.vendors.VendorRegistry
import io.github.langkurst.ruru.vendors.jbl.VirtualJbl
import io.github.langkurst.ruru.vendors.jbl.VirtualJblTransport
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The app's controller against the simulated 1st Gen, in virtual time: the test scheduler drives the
 * controller's back-offs, the simulated headset's reply delays and pushes, the connection's
 * timeouts and every wait below, so a slow or stalled machine cannot make a reply late, time a
 * read out or push a reconnect past a wait. The whole class takes a fraction of a second.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HeadsetControllerTest {
    private companion object {
        // Any key will do here: the controller passes a platform's words through without opening them.
        val PAIR_MESSAGE = Words("problem_ios_not_paired", "Test QC Ultra")
        val NOT_THESE = Words("problem_ios_other_set", "Test QC Ultra")
    }

    private val scheduler = TestCoroutineScheduler()
    private lateinit var scope: CoroutineScope

    /** The simulated 1st Gen, its clock the test scheduler's. */
    private fun firstGen() = VirtualQcUltra2(clock = { scheduler.currentTime }, profile = VirtualProfile.QC_ULTRA_1)

    /**
     * Runs [body] in virtual time. The controller's scope is cancelled when the body ends, before
     * runTest drains the scheduler: a poll or back-off timer left running would never let it go idle.
     */
    private fun virtualTime(body: suspend TestScope.() -> Unit) = runTest(StandardTestDispatcher(scheduler)) {
        try {
            body()
        } finally {
            scope.cancel()
        }
    }

    @BeforeTest
    fun setUp() {
        Logging.sink = { _, _, _, _ -> }
        scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(scheduler))
    }

    @AfterTest
    fun tearDown() = scope.cancel()

    private class FlakyPlatform(val device: VirtualQcUltra2) : HeadsetPlatform {
        override val name = "Test"
        override val supported = true
        override val routes = setOf(RouteKind.BOSE_RFCOMM)
        var connected = true
        var opens = 0
        var last: VirtualTransport? = null
        override suspend fun headsets() = listOf(HeadsetCandidate("t", "Test QC Ultra", connected))
        override suspend fun open(candidate: HeadsetCandidate, route: LinkRoute): ByteTransport {
            opens++
            device.powerOn()
            return VirtualTransport(device).also { last = it }
        }
    }

    /** Fails the first open with the given explanation, then connects like FlakyPlatform. */
    private class ExplainedPlatform(
        val device: VirtualQcUltra2,
        private val explanation: Words,
        private val retry: Boolean,
    ) : HeadsetPlatform {
        override val name = "Test"
        override val supported = true
        override val routes = setOf(RouteKind.BOSE_RFCOMM)
        var opens = 0
        override suspend fun headsets() = listOf(HeadsetCandidate("t", "Test QC Ultra", true))
        override suspend fun open(candidate: HeadsetCandidate, route: LinkRoute): ByteTransport {
            opens++
            if (opens == 1) throw ExplainedConnectException(explanation, retry)
            device.powerOn()
            return VirtualTransport(device)
        }
    }

    /** Holds the first open() until the test lets it fail with the given explanation. */
    private class HeldOpenPlatform(
        val device: VirtualQcUltra2,
        private val explanation: Words,
    ) : HeadsetPlatform {
        override val name = "Test"
        override val supported = true
        override val routes = setOf(RouteKind.BOSE_RFCOMM)
        var opens = 0
        val holding = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        override suspend fun headsets() = listOf(HeadsetCandidate("t", "Test QC Ultra", true))
        override suspend fun open(candidate: HeadsetCandidate, route: LinkRoute): ByteTransport {
            opens++
            if (opens == 1) {
                holding.complete(Unit)
                release.await()
                throw ExplainedConnectException(explanation, retry = false)
            }
            device.powerOn()
            return VirtualTransport(device)
        }
    }

    /** Asks for an identity check and decides with [verdict]; records what confirm was given. */
    private class IdentityPlatform(
        val device: VirtualQcUltra2,
        private val checks: Boolean,
        private val verdict: (String?) -> Words?,
    ) : HeadsetPlatform {
        override val name = "Test"
        override val supported = true
        override val routes = setOf(RouteKind.BOSE_RFCOMM)
        override val checksIdentity = checks
        var confirms = 0
        var confirmedAddress: String? = null
        var last: VirtualTransport? = null
        override suspend fun headsets() = listOf(HeadsetCandidate("t", "Test QC Ultra", true))
        override suspend fun open(candidate: HeadsetCandidate, route: LinkRoute): ByteTransport {
            device.powerOn()
            return VirtualTransport(device).also { last = it }
        }
        override suspend fun confirm(candidate: HeadsetCandidate, address: String?): Words? {
            confirms++
            confirmedAddress = address
            return verdict(address)
        }
    }

    private fun controller(platform: HeadsetPlatform) = HeadsetController(platform, scope).also { it.start() }

    private suspend fun HeadsetController.await(timeoutMs: Long = 15_000, predicate: (AppState) -> Boolean): AppState =
        withTimeout(timeoutMs) { state.first(predicate) }

    @Test
    fun `connects to the demo headset and shows the 1st Gen as tested`() = virtualTime {
        val c = controller(DemoPlatform(clock = { scheduler.currentTime }))
        val s = c.await { it.phase == Phase.Connected }
        assertEquals("QuietComfort Ultra Headphones", s.headset.info?.modelName)
        assertFalse(s.headset.capabilities.liveNoiseControl)
        assertEquals(listOf("Quiet", "Aware", "Immersion", "Commute", "Focus"), s.headset.modes.filter { it.isPreset || it.isConfigured }.map { it.name })
        assertNotNull(s.headset.batteryPercent)
        c.stop()
    }

    @Test
    fun `a call changes the 1st Gen to Aware and back to the person's own mode`() = virtualTime {
        val c = controller(DemoPlatform(clock = { scheduler.currentTime }))
        c.await { it.phase == Phase.Connected }
        c.setMode(3) // Commute
        c.await { it.headset.currentModeIndex == 3 }
        val headset = object : NightHeadset {
            override val headset = c.state.map { it.headset }
            override suspend fun send(command: HeadsetCommand) = c.send(command)
        }
        val call = MutableStateFlow(true)
        scope.launch { CallVoices(headset).run(call) }
        assertEquals("Aware", c.await { it.headset.currentModeIndex != 3 }.headset.let { h -> h.modes.first { it.index == h.currentModeIndex }.name })
        call.value = false
        assertEquals(null, c.await { it.headset.currentModeIndex == 3 }.message)
        c.stop()
    }

    @Test
    fun `stop leaves no battery poll running`() = virtualTime {
        fun alive() = scope.coroutineContext[kotlinx.coroutines.Job]!!.children.filter { it.isActive }.toSet()
        // The state flow and the loop run for the controller's life; anything the session starts must end with it.
        val c = controller(FlakyPlatform(firstGen()))
        val before = alive()
        c.await { it.phase == Phase.Connected }
        c.stop()
        testScheduler.advanceTimeBy(1)
        val leftOver = alive() - before
        assertEquals(emptySet(), leftOver, "the session left coroutines running after stop()")
    }

    @Test
    fun `mode, noise and equaliser changes reach the headset`() = virtualTime {
        val c = controller(DemoPlatform(clock = { scheduler.currentTime }))
        c.await { it.phase == Phase.Connected }
        c.setMode(3) // Commute
        c.await { it.headset.currentModeIndex == 3 }
        c.setNoise(NoiseSettings(cancellingLevel = 2))
        val noisy = c.await { it.headset.noise?.cancellingLevel == 2 }
        assertEquals(null, noisy.message)
        c.setEq(HeadphoneEq(bass = 4))
        c.await { it.headset.eq == HeadphoneEq(bass = 4) }
        c.stop()
    }

    @Test
    fun `a built-in mode explains why its noise level cannot change`() = virtualTime {
        val c = controller(DemoPlatform(clock = { scheduler.currentTime }))
        c.await { it.phase == Phase.Connected && it.headset.currentModeIndex == 0 }
        c.setNoise(NoiseSettings(cancellingLevel = 3))
        val s = c.await { it.message != null }
        val message = s.message!!
        // A sentence of our own, not the protocol's text passed through as it came.
        assertNotEquals("message_verbatim", message.key, "protocol text reached the screen: $message")
        assertFalse("[" in message.toString(), "protocol text reached the screen: $message")
        assertFalse("slot" in message.toString().lowercase(), "the word slot reached the screen: $message")
        c.stop()
    }

    @Test
    fun `a play press the headphones refuse says nothing is playing`() {
        val refused = BmapException(FunctionAddress(5, 3), BmapError.INVALID_STATE, null)
        assertEquals(Words("message_nothing_playing"), HeadsetController.transportMessage(HeadphoneCommandException(refused.message!!, refused)))
        val noSupport = BmapException(FunctionAddress(5, 3), BmapError.OP_NOT_SUPPORTED, null)
        assertEquals(Words("message_firmware_unsupported"), HeadsetController.transportMessage(HeadphoneCommandException(HeadphoneCommandException.FIRMWARE_UNSUPPORTED_MESSAGE, noSupport)))
        assertEquals(Words("message_no_answer"), HeadsetController.transportMessage(HeadphoneCommandException("[5.3]: no reply from the headphones")))
    }

    @Test
    fun `refused changes are explained in plain words`() {
        assertEquals(Words("message_no_answer"), HeadsetController.plainMessage("[1.7]: no reply from the headphones"))
        assertEquals(Words("message_no_answer"), HeadsetController.plainMessage("[31.3]: no reply"))
        for (raw in listOf("[31.6]: Invalid length", "[1.7]: error code 9", "Unexpected reply from the headphones ([1.7]): short", "Command failed", null, "")) {
            assertEquals(Words("message_not_accepted"), HeadsetController.plainMessage(raw), "for $raw")
        }
        assertEquals(Words("message_disconnected"), HeadsetController.plainMessage("Connection to the headphones was lost"))
        assertEquals(Words("message_disconnected"), HeadsetController.plainMessage("The headphones stopped answering"))
        assertEquals(Words("message_mode_empty"), HeadsetController.plainMessage("Slot 7 is empty: save a custom mode there before selecting it"))
        assertEquals(Words("message_custom_only"), HeadsetController.plainMessage("Only custom slots (4-10) can be reset"))
        assertEquals(
            Words("message_built_in_mode", "Quiet"),
            HeadsetController.plainMessage("Quiet is a built-in mode and cannot be changed; save to a custom slot instead"),
        )
        assertEquals(Words("message_unsupported"), HeadsetController.plainMessage("Ruru can't control these headphones"))
        assertEquals(Words("message_noise_per_mode"), HeadsetController.plainMessage(QcUltra2Protocol.NOISE_PER_MODE_MESSAGE))
        // Words the shared code didn't expect to show are passed on as they came.
        assertEquals(Words("message_verbatim", "Auto-off must be 0 to 65535 minutes"), HeadsetController.plainMessage("Auto-off must be 0 to 65535 minutes"))
    }

    @Test
    fun `a platform that shows nothing says why, instead of saying nothing is paired`() = virtualTime {
        val blocked = object : HeadsetPlatform {
            override val name = "Android"
            override val supported = true
            override val routes = setOf(RouteKind.BOSE_RFCOMM)
            override val blocked = Words("problem_android_permission")
            override suspend fun headsets() = emptyList<HeadsetCandidate>()
            override suspend fun open(candidate: HeadsetCandidate, route: LinkRoute): ByteTransport = error("never opened")
        }
        val c = controller(blocked)
        val s = c.await { it.phase is Phase.NoHeadset }
        assertEquals(Words("problem_android_permission"), (s.phase as Phase.NoHeadset).blocked)
        c.stop()
    }

    @Test
    fun `an Error from the Bluetooth library shows a failure and later recovers`() = virtualTime {
        // JNA blocked by a security program: UnsatisfiedLinkError is an Error, not an Exception.
        class BlockedThenFine(val device: VirtualQcUltra2) : HeadsetPlatform {
            override val name = "Test"
            override val supported = true
            override val routes = setOf(RouteKind.BOSE_RFCOMM)
            var calls = 0
            override suspend fun headsets(): List<HeadsetCandidate> {
                if (++calls <= 2) throw UnsatisfiedLinkError("blocked")
                return listOf(HeadsetCandidate("t", "Test QC Ultra", true))
            }
            override suspend fun open(candidate: HeadsetCandidate, route: LinkRoute): ByteTransport {
                device.powerOn()
                return VirtualTransport(device)
            }
        }
        val platform = BlockedThenFine(firstGen())
        val c = controller(platform)
        val failed = c.await { it.phase is Phase.Failed }
        assertIs<Phase.Failed>(failed.phase)
        c.await { it.phase == Phase.Connected }
        assertTrue(platform.calls >= 3)
        c.stop()
    }

    @Test
    fun `an Error while opening shows a failure instead of ending the loop`() = virtualTime {
        class OpenBlocked(val device: VirtualQcUltra2) : HeadsetPlatform {
            override val name = "Test"
            override val supported = true
            override val routes = setOf(RouteKind.BOSE_RFCOMM)
            var opens = 0
            override suspend fun headsets() = listOf(HeadsetCandidate("t", "Test QC Ultra", true))
            override suspend fun open(candidate: HeadsetCandidate, route: LinkRoute): ByteTransport {
                if (++opens == 1) throw NoClassDefFoundError("com/sun/jna/Native")
                device.powerOn()
                return VirtualTransport(device)
            }
        }
        val platform = OpenBlocked(firstGen())
        val c = controller(platform)
        c.await { it.phase is Phase.Failed }
        c.await { it.phase == Phase.Connected }
        assertEquals(2, platform.opens)
        c.stop()
    }

    @Test
    fun `with no headset and the window hidden the search slows to 15 seconds after a minute`() = virtualTime {
        val times = mutableListOf<Long>()
        val platform = object : HeadsetPlatform {
            override val name = "Test"
            override val supported = true
            override val routes = setOf(RouteKind.BOSE_RFCOMM)
            override suspend fun headsets(): List<HeadsetCandidate> { times += scheduler.currentTime; return emptyList() }
            override suspend fun open(candidate: HeadsetCandidate, route: LinkRoute): ByteTransport = error("never opened")
        }
        val c = HeadsetController(platform, scope, nowMs = { scheduler.currentTime })
        c.setWindowVisible(false)
        c.start()
        testScheduler.advanceTimeBy(130_000)
        testScheduler.runCurrent()
        val gaps = times.zipWithNext { a, b -> b - a }
        assertEquals(List(15) { 4_000L }, gaps.take(15), "the first minute searches every 4 s")
        assertTrue(gaps.drop(15).isNotEmpty() && gaps.drop(15).all { it == 15_000L }, "then every 15 s: $gaps")
        // Showing the window searches at once and goes back to 4 s.
        val before = times.size
        c.setWindowVisible(true)
        testScheduler.advanceTimeBy(1)
        testScheduler.runCurrent()
        assertEquals(before + 1, times.size)
        c.stop()
    }

    @Test
    fun `the search schedule keeps 4 seconds while the window is visible`() {
        assertEquals(4_000L, SearchSchedule.delayMs(10 * 60_000L, windowVisible = true))
        assertEquals(4_000L, SearchSchedule.delayMs(59_999L, windowVisible = false))
        assertEquals(15_000L, SearchSchedule.delayMs(60_000L, windowVisible = false))
    }

    @Test
    fun `saving and removing a custom mode`() = virtualTime {
        val c = controller(DemoPlatform(clock = { scheduler.currentTime }))
        c.await { it.phase == Phase.Connected }
        c.saveMode(5, "Gym", NoiseSettings(cancellingLevel = 6))
        val saved = c.await { s -> s.headset.modes.any { it.index == 5 && it.name == "Gym" } }
        assertEquals(6, saved.headset.modes.first { it.index == 5 }.settings?.cancellingLevel)
        c.removeMode(5)
        c.await { s -> s.headset.modes.none { it.index == 5 && it.name == "Gym" } }
        c.stop()
    }

    @Test
    fun `reconnects by itself after the link drops`() = virtualTime {
        val platform = FlakyPlatform(firstGen())
        val c = controller(platform)
        c.await { it.phase == Phase.Connected }
        platform.last!!.close()
        c.await { it.phase != Phase.Connected }
        c.await { it.phase == Phase.Connected }
        assertTrue(platform.opens >= 2)
        c.stop()
    }

    @Test
    fun `a timeout inside open is a failed attempt, not the end of the loop`() = virtualTime {
        val device = firstGen()
        val platform = object : HeadsetPlatform {
            override val name = "Test"
            override val supported = true
            override val routes = setOf(RouteKind.BOSE_RFCOMM)
            var opens = 0
            override suspend fun headsets() = listOf(HeadsetCandidate("t", "Test QC Ultra", true))
            override suspend fun open(candidate: HeadsetCandidate, route: LinkRoute): ByteTransport {
                opens++
                if (opens == 1) withTimeout(10) { awaitCancellation() }
                device.powerOn()
                return VirtualTransport(device)
            }
        }
        val c = controller(platform)
        c.await { it.phase == Phase.Connected }
        assertTrue(platform.opens >= 2)
        c.stop()
    }

    @Test
    fun `stop still ends the loop`() = virtualTime {
        val platform = object : HeadsetPlatform {
            override val name = "Test"
            override val supported = true
            override val routes = setOf(RouteKind.BOSE_RFCOMM)
            var opens = 0
            override suspend fun headsets() = listOf(HeadsetCandidate("t", "Test QC Ultra", true))
            override suspend fun open(candidate: HeadsetCandidate, route: LinkRoute): ByteTransport {
                opens++
                awaitCancellation()
            }
        }
        val c = controller(platform)
        withTimeout(5_000) { while (platform.opens == 0) delay(10) }
        c.stop()
        delay(250)
        assertEquals(1, platform.opens)
        c.start()
        withTimeout(5_000) { while (platform.opens < 2) delay(10) }
        c.stop()
    }

    @Test
    fun `a pairing problem is shown as explained and waits for Try again`() = virtualTime {
        val platform = ExplainedPlatform(firstGen(), PAIR_MESSAGE, retry = false)
        val c = controller(platform)
        val failed = c.await { it.phase is Phase.Failed }
        assertEquals(PAIR_MESSAGE, (failed.phase as Phase.Failed).reason)
        delay(2_500) // longer than the first backoff, so a retry would already have happened
        assertEquals(1, platform.opens)
        c.retryNow()
        c.await { it.phase == Phase.Connected }
        assertTrue(platform.opens >= 2)
        c.stop()
    }

    @Test
    fun `a Try again tap made before a failure doesn't skip the wait`() = virtualTime {
        val platform = HeldOpenPlatform(firstGen(), PAIR_MESSAGE)
        val c = controller(platform)
        platform.holding.await()
        c.retryNow() // made while open() is still waiting, before the failure is known
        platform.release.complete(Unit)
        val failed = c.await { it.phase is Phase.Failed }
        assertEquals(PAIR_MESSAGE, (failed.phase as Phase.Failed).reason)
        delay(2_500) // longer than the first backoff, so a stale tap would have reopened by now
        assertEquals(1, platform.opens)
        c.retryNow()
        c.await { it.phase == Phase.Connected }
        assertTrue(platform.opens >= 2)
        c.stop()
    }

    @Test
    fun `an explained retryable failure retries by itself`() = virtualTime {
        val platform = ExplainedPlatform(firstGen(), PAIR_MESSAGE, retry = true)
        val c = controller(platform)
        c.await { it.phase == Phase.Connected }
        assertTrue(platform.opens >= 2)
        c.stop()
    }

    @Test
    fun `a platform that asks for identity is only sent the address read before a mismatch ends the attempt`() = virtualTime {
        val platform = IdentityPlatform(firstGen(), checks = true) { NOT_THESE }
        val c = controller(platform)
        val failed = c.await { it.phase is Phase.Failed }
        assertEquals(NOT_THESE, (failed.phase as Phase.Failed).reason)
        assertEquals(1, platform.confirms)
        val sent = platform.last!!.sentRequests()
        assertEquals(listOf(QcUltra2.MAC_ADDRESS), sent.map { it.address })
        assertTrue(sent.all { it.operator == BmapOperator.GET })
        c.stop()
    }

    @Test
    fun `a platform that asks for identity connects when confirm accepts and gets the headphones' address`() = virtualTime {
        val device = firstGen()
        val platform = IdentityPlatform(device, checks = true) { null }
        val c = controller(platform)
        c.await { it.phase == Phase.Connected }
        assertEquals(device.macAddress, platform.confirmedAddress)
        assertEquals(1, platform.confirms)
        c.stop()
    }

    @Test
    fun `a platform that does not ask for identity never has confirm called`() = virtualTime {
        val platform = IdentityPlatform(firstGen(), checks = false) { NOT_THESE }
        val c = controller(platform)
        c.await { it.phase == Phase.Connected }
        assertEquals(0, platform.confirms)
        c.stop()
    }

    @Test
    fun `no connected headset is reported, then found when it connects`() = virtualTime {
        val platform = FlakyPlatform(firstGen()).apply { connected = false }
        val c = controller(platform)
        val none = c.await { it.phase is Phase.NoHeadset }
        assertIs<Phase.NoHeadset>(none.phase)
        assertEquals("Test QC Ultra", (none.phase as Phase.NoHeadset).pairedName)
        platform.connected = true
        c.retryNow()
        c.await { it.phase == Phase.Connected }
        c.stop()
    }

    @Test
    fun `connection report masks Bluetooth addresses`() {
        val text = ConnectionReport.build(AppState(platformName = "Test"), "0.0.0")
        assertFalse(Regex("(?i)\\b[0-9a-f]{2}(:[0-9a-f]{2}){5}\\b").containsMatchIn(text.replace("xx:xx:xx:xx:xx:xx", "")))
        assertTrue(text.startsWith("Ruru 0.0.0 on Test"))
    }

    @Test
    fun `connection report after connecting holds no address of the headphones in any form`() = virtualTime {
        val device = firstGen()
        val c = controller(FlakyPlatform(device))
        val s = c.await { it.phase == Phase.Connected }
        val text = ConnectionReport.build(s, "0.0.0")
        c.stop()
        val colons = device.macAddress.lowercase()
        val bare = colons.replace(":", "")
        assertTrue(text.contains("Recent log:"), text)
        assertFalse(text.lowercase().contains(colons), "the headphones' address with colons is in the report")
        assertFalse(text.lowercase().contains(bare), "the headphones' address as bare hex is in the report")
    }

    /**
     * Lists [candidates] and counts every open and every byte written. Offers every route kind, so
     * a refusal can only come from the vendor layer, never from a missing route.
     */
    private class CountingPlatform(private val candidates: List<HeadsetCandidate>, private val device: VirtualQcUltra2? = null) : HeadsetPlatform {
        override val name = "Test"
        override val supported = true
        override val routes = RouteKind.entries.toSet()
        val opened = ArrayList<String>()
        val transports = ArrayList<VirtualTransport>()
        override suspend fun headsets() = candidates
        override suspend fun open(candidate: HeadsetCandidate, route: LinkRoute): ByteTransport {
            opened += candidate.name
            val d = device ?: error("nothing should be opened")
            d.powerOn()
            return VirtualTransport(d).also { transports += it }
        }
    }

    @Test
    fun `a headset of an unknown maker is never opened and never sent a byte`() = virtualTime {
        val platform = CountingPlatform(listOf(HeadsetCandidate("g", "Pixel Buds Pro", true)), VirtualQcUltra2(clock = { scheduler.currentTime }))
        val c = controller(platform)
        val failed = c.await { it.phase is Phase.Failed }
        assertEquals(Words("message_unsupported"), (failed.phase as Phase.Failed).reason)
        delay(2_500) // past the first back-off: the loop has looked again
        assertEquals(emptyList(), platform.opened)
        assertEquals(0, platform.transports.sumOf { it.sentRequests().size })
        c.stop()
    }

    @Test
    fun `makers whose session is still a stub are never opened, whatever routes the system has`() = virtualTime {
        val soundcoreUuid = "0cf12d31-fac3-4553-bd80-d6832e7b3947"
        val names = listOf(
            HeadsetCandidate("1", "WH-1000XM5", true, uuids = listOf("956c7b26-d49a-4ba8-b03f-b17d393cb6e2")),
            HeadsetCandidate("2", "MOMENTUM 4", true),
            HeadsetCandidate("3", "soundcore Liberty 4 NC", true, uuids = listOf(soundcoreUuid)),
            HeadsetCandidate("4", "JBL Tour One M2", true),
            // "Sound by Bose", yet Bragi: it must never get BMAP.
            HeadsetCandidate("5", "Crusher 1080 by Bose", true),
            HeadsetCandidate("6", "AirPods Pro", true),
        )
        for (candidate in names) {
            // A maker that has since got a real session is opened (its own end-to-end test covers it).
            val family = DeviceFamily.resolve(null, null, candidate.name, candidate.uuids)
            if (VendorRegistry.forFamily(family)?.sessionReady == true) continue
            val platform = CountingPlatform(listOf(candidate), VirtualQcUltra2(clock = { scheduler.currentTime }))
            val c = controller(platform)
            val failed = c.await { it.phase is Phase.Failed }
            // AirPods and Beats are only listened to: a system that cannot hear their adverts says so.
            val expected = (VendorRegistry.forFamily(family) as? AdvertVendor)?.let { Words(it.notPossibleKey) } ?: Words("message_unsupported")
            assertEquals(expected, (failed.phase as Phase.Failed).reason, candidate.name)
            assertEquals(emptyList(), platform.opened, candidate.name)
            c.stop()
        }
    }

    @Test
    fun `a Bose headset is chosen over a connected headset Ruru can't drive`() = virtualTime {
        val device = firstGen()
        val platform = CountingPlatform(
            listOf(HeadsetCandidate("s", "Pixel Buds Pro", true), HeadsetCandidate("b", "Bose QC Ultra Headphones", true)),
            device,
        )
        val c = controller(platform)
        c.await { it.phase == Phase.Connected }
        assertEquals(listOf("Bose QC Ultra Headphones"), platform.opened.distinct())
        c.stop()
    }

    @Test
    fun `a Bose headset on a system without a Bose route is not opened`() = virtualTime {
        val platform = object : HeadsetPlatform {
            override val name = "Test"
            override val supported = true
            override val routes = setOf(RouteKind.RFCOMM_SERVICE, RouteKind.GATT)
            var opens = 0
            override suspend fun headsets() = listOf(HeadsetCandidate("b", "Bose QC Ultra Headphones", true))
            override suspend fun open(candidate: HeadsetCandidate, route: LinkRoute): ByteTransport {
                opens++
                error("never opened")
            }
        }
        val c = controller(platform)
        c.await { it.phase is Phase.Failed }
        assertEquals(0, platform.opens)
        c.stop()
    }

    @Test
    fun `a headset the maker's session refuses shows the session's own words and waits for Try again`() = virtualTime {
        // A JBL model of the newer protocol: the device info it sends by itself names it, and the session says why Ruru stops.
        val unit = VirtualJbl(name = "JBL Tour One M3", productId = 0x2160)
        val platform = object : HeadsetPlatform {
            override val name = "Test"
            override val supported = true
            override val routes = setOf(RouteKind.GATT)
            var opens = 0
            override suspend fun headsets() = listOf(HeadsetCandidate("j", "JBL Wave Buds 2", true))
            override suspend fun open(candidate: HeadsetCandidate, route: LinkRoute): ByteTransport {
                opens++
                return VirtualJblTransport(unit)
            }
        }
        val c = controller(platform)
        val failed = c.await { it.phase is Phase.Failed }
        // Not "stopped answering" or "busy": the sentence the session gave.
        assertEquals(Words("jbl_newer_protocol"), (failed.phase as Phase.Failed).reason)
        delay(2_500) // longer than the first back-off: trying again cannot help, so it waits
        assertEquals(1, platform.opens)
        assertTrue(unit.received.isEmpty(), "nothing was written to it")
        c.retryNow()
        withTimeout(5_000) { while (platform.opens < 2) delay(10) }
        c.stop()
    }
}
