package io.github.langkurst.ruru.link

import io.github.langkurst.ruru.core.HeadphoneCommandException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.io.IOException

/** A socket write that did not finish in time: the peer stopped reading, or the stack is stuck. */
class WriteStalledException(timeoutMs: Long) : IOException("write stalled (not taken within $timeoutMs ms)")

/** How long one frame's write may take before the link is taken for dead. Frames are a few dozen bytes. */
const val WRITE_TIMEOUT_MS = 3_000L

/**
 * Writes [bytes] without letting a stuck write pin a lock for good. A blocking socket write can't be
 * interrupted, so it runs on the connection's own [scope] and is awaited for at most [timeoutMs]
 * (as BmapConnection and BragiConnection do). A write that doesn't finish calls [onStall], which
 * closes the link (closing the socket is what frees the stuck write), and throws
 * [HeadphoneCommandException]. A write that fails throws what it threw.
 *
 * When [scope] is cancelled under a caller that is still alive (the link closed while it waited),
 * that is a lost link, never the caller's own cancellation.
 */
suspend fun ByteTransport.writeBounded(
    bytes: ByteArray,
    scope: CoroutineScope,
    timeoutMs: Long = WRITE_TIMEOUT_MS,
    onStall: (WriteStalledException) -> Unit,
) {
    // runCatching inside: a failed write must reach this caller, never fail the connection's scope.
    val write = scope.async { runCatching { write(bytes) } }
    val result = try {
        withTimeoutOrNull(timeoutMs) { write.await() }
    } catch (e: CancellationException) {
        if (currentCoroutineContext().isActive) throw HeadphoneCommandException("Connection to the headphones was lost", e)
        throw e
    }
    if (result == null) {
        val stalled = WriteStalledException(timeoutMs)
        write.cancel()
        onStall(stalled)
        throw HeadphoneCommandException("Connection to the headphones was lost", stalled)
    }
    result.exceptionOrNull()?.let { e ->
        if (e is CancellationException && currentCoroutineContext().isActive) {
            throw HeadphoneCommandException("Connection to the headphones was lost", e)
        }
        throw e
    }
}
