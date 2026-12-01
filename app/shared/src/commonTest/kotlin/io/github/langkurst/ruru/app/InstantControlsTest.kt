package io.github.langkurst.ruru.app

import io.github.langkurst.ruru.core.PlaybackState
import io.github.langkurst.ruru.core.TransportControl
import io.github.langkurst.ruru.link.ByteTransport
import io.github.langkurst.ruru.link.HeadsetCandidate
import io.github.langkurst.ruru.link.HeadsetPlatform
import io.github.langkurst.ruru.link.LinkRoute
import io.github.langkurst.ruru.link.LogRing
import io.github.langkurst.ruru.link.Logging
import io.github.langkurst.ruru.link.RouteKind
import io.github.langkurst.ruru.protocol.BmapOperator
import io.github.langkurst.ruru.protocol.bose.PlaybackStatus
import io.github.langkurst.ruru.protocol.bose.QcUltra2
import io.github.langkurst.ruru.virtual.VirtualQcUltra2
import io.github.langkurst.ruru.virtual.VirtualTransport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.concurrent.Volatile
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.TimeSource

/**
 * The headphones answer slowly (the link holds every reply back by [SlowLink.delayMs]), and the controls must
 * still feel immediate: a slider's first value is written at once and its last one always arrives, play and
 * pause show their new state before the answer comes, and a pause is not stuck behind a battery read.
 */
class InstantControlsTest {
    private lateinit var scope: CoroutineScope

    @BeforeTest
    fun setUp() {
        Logging.sink = { _, _, _, _ -> }
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }

    @AfterTest
    fun tearDown() = scope.cancel()

    /** The simulated headset's link, with every reply held back by [delayMs] once that is set. */
    private class SlowLink(val inner: VirtualTransport) : ByteTransport by inner {
        @Volatile var delayMs = 0L
        override val incoming: Flow<ByteArray> = inner.incoming.onEach { if (delayMs > 0) delay(delayMs) }
    }

    private class Rig(val device: VirtualQcUltra2 = VirtualQcUltra2()) : HeadsetPlatform {
        lateinit var link: SlowLink
        override val name = "Test"
        override val supported = true
        override val routes = setOf(RouteKind.BOSE_RFCOMM)
        override suspend fun headsets() = listOf(HeadsetCandidate("t", "Test QC Ultra", true))
        override suspend fun open(candidate: HeadsetCandidate, route: LinkRoute): ByteTransport {
            device.powerOn()
            return SlowLink(VirtualTransport(device)).also { link = it }
        }

        fun volumeWrites() = link.inner.sentRequests().count { it.address == QcUltra2.VOLUME && it.operator != BmapOperator.GET }
    }

    private suspend fun HeadsetController.await(predicate: (AppState) -> Boolean): AppState =
        withTimeout(15_000) { state.first(predicate) }

    private suspend fun until(timeoutMs: Long, what: String, condition: () -> Boolean) {
        val start = TimeSource.Monotonic.markNow()
        while (!condition()) {
            check(start.elapsedNow().inWholeMilliseconds < timeoutMs) { "not within $timeoutMs ms: $what" }
            delay(5)
        }
    }

    @Test
    fun `the first volume value is written at once, not after a pause`() = runBlocking {
        val rig = Rig()
        val c = HeadsetController(rig, scope).also { it.start() }
        c.await { it.phase == Phase.Connected }
        c.setVolume(10) // warm up the path
        until(3_000, "first write") { rig.device.volume == 10 }
        val start = TimeSource.Monotonic.markNow()
        c.setVolume(12)
        until(3_000, "second write") { rig.device.volume == 12 }
        assertTrue(start.elapsedNow().inWholeMilliseconds < 200, "took ${start.elapsedNow()}; a wait before sending would be 250 ms or more")
        c.stop()
    }

    @Test
    fun `a drag on a slow link sends a few writes, and the last value arrives`() = runBlocking {
        val rig = Rig()
        val c = HeadsetController(rig, scope).also { it.start() }
        c.await { it.phase == Phase.Connected }
        rig.link.delayMs = 300
        val before = rig.volumeWrites()
        for (v in 1..25) {
            c.setVolume(v)
            delay(20)
        }
        until(10_000, "the last value on the headset") { rig.device.volume == 25 }
        until(10_000, "all writes done") { c.writes.value == 0 }
        val writes = rig.volumeWrites() - before
        assertTrue(writes in 2..10, "$writes writes for 25 values")
        rig.link.delayMs = 0
        c.stop()
    }

    @Test
    fun `pause shows at once while the headphones are still answering, and the round trip is logged`() = runBlocking {
        val rig = Rig()
        val c = HeadsetController(rig, scope).also { it.start() }
        c.await { it.phase == Phase.Connected && it.headset.playback?.state == PlaybackState.PLAYING }
        rig.link.delayMs = 600
        LogRing.clear()
        val start = TimeSource.Monotonic.markNow()
        c.transport(TransportControl.PAUSE)
        c.await { it.headset.playback?.state == PlaybackState.PAUSED }
        assertTrue(start.elapsedNow().inWholeMilliseconds < 400, "the screen waited ${start.elapsedNow()} for the headphones")
        until(10_000, "the round trip in the log") { LogRing.tail().any { "playback" in it && "answered in" in it } }
        assertEquals(PlaybackStatus.PAUSED, rig.device.playback)
        rig.link.delayMs = 0
        c.stop()
    }

    @Test
    fun `a pause is not stuck behind a battery read that is waiting for a slow answer`() = runBlocking {
        val rig = Rig()
        val c = HeadsetController(rig, scope, batteryPollMs = 200).also { it.start() }
        c.await { it.phase == Phase.Connected && it.headset.playback?.state == PlaybackState.PLAYING }
        rig.link.delayMs = 2_000
        delay(500) // a battery read is now in flight and holds the link for about 2 s
        val start = TimeSource.Monotonic.markNow()
        c.transport(TransportControl.PAUSE)
        until(5_000, "the pause on the headphones") { rig.device.playback == PlaybackStatus.PAUSED }
        assertTrue(start.elapsedNow().inWholeMilliseconds < 800, "the pause reached the headphones after ${start.elapsedNow()}")
        rig.link.delayMs = 0
        c.stop()
    }

    @Test
    fun `a pause that cannot be sent puts the old state back`() = runBlocking {
        // Nothing is connected, so the command is refused; the state on screen must not stay on the guess.
        val nobody = object : HeadsetPlatform {
            override val name = "Test"
            override val supported = true
            override val routes = setOf(RouteKind.BOSE_RFCOMM)
            override suspend fun headsets() = emptyList<HeadsetCandidate>()
            override suspend fun open(candidate: HeadsetCandidate, route: LinkRoute): ByteTransport = error("never opened")
        }
        val c = HeadsetController(nobody, scope).also { it.start() }
        c.transport(TransportControl.PAUSE)
        c.await { it.message != null }
        delay(200)
        assertNull(c.state.value.headset.playback, "the guess was taken back")
        assertNotNull(c.state.value.message)
        c.stop()
    }
}
