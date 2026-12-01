package io.github.langkurst.ruru.vendors.logitech

import io.github.langkurst.ruru.link.ByteTransport
import io.github.langkurst.ruru.link.Logging
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** How the connection pairs replies with requests when a receiver answers late. */
@OptIn(ExperimentalCoroutinesApi::class)
class HidppConnectionTest {
    @BeforeTest
    fun quiet() {
        Logging.sink = { _, _, _, _ -> }
    }

    /**
     * A device that answers getFeatureId(i) with feature id 0x1000 + i, after [delayFor] (i): long enough
     * and the answer arrives after Ruru gave up, while the next read of the same shape is waiting.
     */
    private class LateDevice(private val scope: TestScope, private val delayFor: (Int) -> Long) : ByteTransport {
        private val inbound = Channel<ByteArray>(Channel.UNLIMITED)
        val sent = mutableListOf<ByteArray>()
        override val isConnected = true
        override val incoming: Flow<ByteArray> = inbound.receiveAsFlow()
        override suspend fun write(bytes: ByteArray) {
            sent += bytes
            val i = bytes[4].toInt() and 0xFF
            val reply = ByteArray(Hidpp.LONG_SIZE).also { r ->
                r[0] = Hidpp.LONG.toByte(); r[1] = bytes[1]; r[2] = bytes[2]; r[3] = bytes[3]
                val id = 0x1000 + i
                r[4] = (id shr 8).toByte(); r[5] = id.toByte()
            }
            scope.backgroundScope.launch {
                delay(delayFor(i))
                inbound.send(reply)
            }
        }
        override fun close() { inbound.close() }
    }

    private fun featureAt(i: Int) = LogitechCommands.featureAt(0xFF, 1, i)

    private fun conn(t: ByteTransport, scope: TestScope) = HidppConnection(t, scope.backgroundScope).apply {
        features = mapOf(1 to HidppFeatureEntry(1, HidppFeatures.FEATURE_SET, 0, 0))
    }

    @Test fun `a late reply to one feature-table read is never taken for the next one`() = runTest {
        // Entry 3 answers after 1.5 s (Ruru waits 1 s); entry 4 answers after 0.8 s, so entry 3's late reply
        // lands while entry 4's read is waiting. Both reads have the same feature, function and shape.
        val device = LateDevice(this) { i -> if (i == 3) 1_500L else 800L }
        val c = conn(device, this)
        assertNull(c.request(featureAt(3)), "entry 3 timed out")
        val four = assertNotNull(c.request(featureAt(4)))
        assertEquals(0x1004, (four.param(0) shl 8) or four.param(1), "entry 4's answer, not entry 3's late one")
        val ids = device.sent.map { it[3].toInt() and 0x0F }
        assertTrue(ids[0] != ids[1], "each send carries its own software id")
        assertTrue(ids.all { it in Hidpp.SOFTWARE_IDS })
        c.close()
    }

    @Test fun `software ids go round the range, never 0`() = runTest {
        val device = LateDevice(this) { 1L }
        val c = conn(device, this)
        repeat(20) { c.request(featureAt(1 + it % 5)) }
        val ids = device.sent.map { it[3].toInt() and 0x0F }
        assertEquals(Hidpp.SOFTWARE_IDS.toSet(), ids.toSet())
        assertTrue(0 !in ids)
        c.close()
    }
}
