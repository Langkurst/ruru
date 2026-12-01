package io.github.langkurst.ruru.session

import io.github.langkurst.ruru.core.HeadphoneState
import io.github.langkurst.ruru.link.BmapRequester
import io.github.langkurst.ruru.link.Logging
import io.github.langkurst.ruru.link.ReplyMode
import io.github.langkurst.ruru.protocol.BmapOperator
import io.github.langkurst.ruru.protocol.BmapPacket
import io.github.langkurst.ruru.protocol.bose.QcUltra2
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A best-effort read inside a command must never turn the caller's cancellation into "no value". */
class CancellationNotSwallowedTest {

    @Test
    fun `cancelling during the latency re-read cancels the command`() = runTest {
        Logging.sink = { _, _, _, _ -> }
        val reReading = CompletableDeferred<Unit>()
        val headphones = object : BmapRequester {
            override val isOpen = true
            override suspend fun request(packet: BmapPacket, mode: ReplyMode, timeoutMs: Long): List<BmapPacket> =
                if (packet.operator == BmapOperator.SET_GET) {
                    // An echo too short to read, so the protocol reads the latency again.
                    listOf(FakeRequester.statusFrame(QcUltra2.LATENCY, "0096"))
                } else {
                    reReading.complete(Unit)
                    awaitCancellation()
                }
            override suspend fun send(packet: BmapPacket) = Unit
        }
        var carriedOn = false
        val command = launch {
            QcUltra2Protocol(clock = { 0L }).setLatencyMs(headphones, HeadphoneState(latencyRangeMs = 0..520), 150)
            carriedOn = true
        }
        reReading.await()
        command.cancel()
        command.join()
        assertTrue(command.isCancelled)
        assertFalse(carriedOn, "a swallowed cancellation lets the command return and the caller carry on")
    }
}
