package io.github.langkurst.ruru.vendors

import io.github.langkurst.ruru.core.HeadphoneCommandException
import io.github.langkurst.ruru.link.ByteTransport
import io.github.langkurst.ruru.link.ManagedLink
import io.github.langkurst.ruru.link.WRITE_TIMEOUT_MS
import io.github.langkurst.ruru.vendors.gaia.GaiaDiscovery
import io.github.langkurst.ruru.vendors.gaia.GaiaFrame
import io.github.langkurst.ruru.vendors.gaia.GaiaVendor
import io.github.langkurst.ruru.vendors.jbl.JblCommands
import io.github.langkurst.ruru.vendors.jbl.JblConnection
import io.github.langkurst.ruru.vendors.logitech.HidppConnection
import io.github.langkurst.ruru.vendors.logitech.HidppFeatureEntry
import io.github.langkurst.ruru.vendors.logitech.HidppFeatures
import io.github.langkurst.ruru.vendors.logitech.LogitechCommands
import io.github.langkurst.ruru.vendors.sennheiser.SennheiserConnection
import io.github.langkurst.ruru.vendors.sony.SonyConnection
import io.github.langkurst.ruru.vendors.sony.SonyMessage
import io.github.langkurst.ruru.vendors.sony.SonyProtocolInfo
import io.github.langkurst.ruru.vendors.sony.SonyTable
import io.github.langkurst.ruru.vendors.sony.TandemDataType
import io.github.langkurst.ruru.vendors.sony.TandemFrame
import io.github.langkurst.ruru.vendors.soundcore.SoundcoreCommands
import io.github.langkurst.ruru.vendors.soundcore.SoundcoreConnection
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A socket write that never returns (the headset stopped reading) must not pin a connection's lock for
 * good: the request fails and the link is closed, so the controller reconnects.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class StalledWriteTest {

    /** Takes no bytes: every write waits until the link is closed under it, as a blocked socket write does. */
    private class StuckTransport : ByteTransport {
        val inbound = Channel<ByteArray>(Channel.UNLIMITED)
        var writes = 0
        var closed = false
        override val isConnected get() = !closed
        override val incoming: Flow<ByteArray> = inbound.receiveAsFlow()
        override suspend fun write(bytes: ByteArray) {
            writes++
            awaitCancellation()
        }
        override fun close() {
            closed = true
            inbound.close()
        }
    }

    /**
     * Runs [request] on a connection over a [StuckTransport]. Without the bound the call never returns, and
     * the outer limit (well past [WRITE_TIMEOUT_MS]) ends it with a timeout instead of the expected failure.
     */
    private suspend fun TestScope.stalls(link: ManagedLink, transport: StuckTransport, request: suspend () -> Unit) {
        assertFailsWith<HeadphoneCommandException> { withTimeout(10 * WRITE_TIMEOUT_MS) { request() } }
        assertTrue(transport.writes > 0, "the write was tried")
        assertFalse(link.isOpen, "the link is closed")
        assertTrue(transport.closed, "the socket is closed, which frees the stuck write")
        assertTrue(testScheduler.currentTime < 10 * WRITE_TIMEOUT_MS)
    }

    @Test fun `Sony`() = runTest {
        val t = StuckTransport()
        val conn = SonyConnection(t, backgroundScope)
        stalls(conn, t) { conn.send(SonyMessage(SonyTable.T1, SonyProtocolInfo.GET)) }
    }

    @Test fun `Sony, the ACK the reader writes`() = runTest {
        val t = StuckTransport()
        val conn = SonyConnection(t, backgroundScope)
        runCurrent()
        t.inbound.trySend(TandemFrame(TandemDataType.DATA_MDR, 0, byteArrayOf(0x23, 0x00, 0x46, 0x00)).encode())
        runCurrent()
        assertEquals(1, t.writes, "the ACK is being written")
        advanceTimeBy(WRITE_TIMEOUT_MS + 1)
        runCurrent()
        assertFalse(conn.isOpen, "a stuck ACK write closes the link instead of stopping the reader for good")
        assertTrue(t.closed)
    }

    @Test fun `JBL`() = runTest {
        val t = StuckTransport()
        val conn = JblConnection(t, backgroundScope, clock = { testScheduler.currentTime }).also { it.attach { } }
        stalls(conn, t) { conn.send(JblCommands.modeGet()) }
    }

    @Test fun `Sennheiser and the GAIA queue`() = runTest {
        val t = StuckTransport()
        val conn = SennheiserConnection(t, backgroundScope)
        stalls(conn, t) { conn.request(GaiaFrame(GaiaVendor.QUALCOMM, GaiaDiscovery.CORE_API_VERSION), 60_000) }
    }

    @Test fun `Soundcore`() = runTest {
        val t = StuckTransport()
        val conn = SoundcoreConnection(t, backgroundScope, minWriteGapMs = 0)
        stalls(conn, t) { conn.request(SoundcoreCommands.REQUEST_STATE) }
    }

    @Test fun `Logitech HID++`() = runTest {
        val t = StuckTransport()
        val conn = HidppConnection(t, backgroundScope).apply {
            features = mapOf(1 to HidppFeatureEntry(1, HidppFeatures.FEATURE_SET, 0, 0))
        }
        stalls(conn, t) { conn.request(LogitechCommands.featureAt(0xFF, 1, 3)) }
    }
}
