package io.github.langkurst.ruru.vendors.bragi

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

/**
 * The pairing abort is best effort, but never at the cost of a cancellation: headphones that reflect our
 * own identity key make the pairing send an abort, and that call is where these tests cancel.
 */
class BragiAbortCancellationTest {

    private class Headphones(private val ownPoint: ByteArray, private val onAbort: suspend () -> BragiReply) : BragiRequester {
        override val isOpen = true
        override val unsolicited: SharedFlow<BosRpcPacket> = MutableSharedFlow()
        override suspend fun call(
            address: BragiServices.Address,
            body: ByteArray,
            timeoutMs: Long,
            streaming: Boolean,
            onSent: (() -> Unit)?,
        ): BragiReply = when (address) {
            BragiServices.AUTH_HELLO -> BragiReply(listOf(AuthMessages.serverHello(listOf(ByteArray(8) { 7 }))), null)
            // Our own key back: the session refuses it and aborts the pairing.
            BragiServices.AUTH_TRUST_START -> BragiReply(listOf(AuthMessages.trustStartResponse(listOf(ownPoint))), null)
            BragiServices.AUTH_TRUST_ABORT -> onAbort()
            else -> error("unexpected call $address")
        }
    }

    @Test
    fun `cancelling while the abort is on its way cancels the session setup`() = runTest {
        val trust = MemoryBragiTrustStore()
        val aborting = CompletableDeferred<Unit>()
        val headphones = Headphones(trust.identity().publicPoint) {
            aborting.complete(Unit)
            awaitCancellation()
        }
        var carriedOn = false
        val setup = launch {
            BragiSecureSession(trust, PairingPrompt.DECLINE).establish(headphones) { }
            carriedOn = true
        }
        aborting.await()
        setup.cancel()
        setup.join()
        assertFalse(carriedOn)
    }

    @Test
    fun `a cancellation thrown by the abort call is passed on, not taken for a failed abort`() = runTest {
        val trust = MemoryBragiTrustStore()
        val headphones = Headphones(trust.identity().publicPoint) { throw CancellationException("cancelled during the abort") }
        assertFailsWith<CancellationException> {
            BragiSecureSession(trust, PairingPrompt.DECLINE).establish(headphones) { }
        }
    }
}
