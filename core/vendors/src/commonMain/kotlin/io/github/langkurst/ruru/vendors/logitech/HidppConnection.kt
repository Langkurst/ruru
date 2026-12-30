package io.github.langkurst.ruru.vendors.logitech

import io.github.langkurst.ruru.core.HeadphoneCommandException
import io.github.langkurst.ruru.link.ByteTransport
import io.github.langkurst.ruru.link.LogLevel
import io.github.langkurst.ruru.link.LogRing
import io.github.langkurst.ruru.link.Logging
import io.github.langkurst.ruru.link.ManagedLink
import io.github.langkurst.ruru.link.writeBounded
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.concurrent.Volatile
import kotlin.coroutines.ContinuationInterceptor

/**
 * One HID++ session over a USB HID collection (or the virtual headset in demo mode). Every chunk the
 * transport delivers is one whole report.
 *
 * One request is in flight at a time, and its reply is the report that echoes its device index,
 * feature index, function and software id ([HidppReport.answers]), or the error report naming them.
 * Everything else the device sends with software id 0 is an event and goes to [attach]'s callback in
 * arrival order. A receiver may also carry another program's traffic (G HUB, or Linux's own HID++
 * driver polling the battery): its replies carry another software id and are simply not Ruru's.
 *
 * Every request passes [guard] first, judged against the device's own feature table ([features],
 * filled in by the session as it reads it); a refused request never reaches the transport.
 */
class HidppConnection(
    private val transport: ByteTransport,
    parentScope: CoroutineScope,
    private val replyTimeoutMs: Long = REPLY_TIMEOUT_MS,
) : ManagedLink {
    private val scope = CoroutineScope(
        parentScope.coroutineContext +
            SupervisorJob(parentScope.coroutineContext[Job]) +
            (parentScope.coroutineContext[ContinuationInterceptor] ?: Dispatchers.Default),
    )
    private val closed = CompletableDeferred<Throwable?>()
    private val requestLock = Mutex()

    /** The device's features by index, as the session read them. The guard judges every request against it. */
    @Volatile
    var features: Map<Int, HidppFeatureEntry> = emptyMap()

    /** True once the session knows this is a model Ruru may change (the only write is the sidetone level). */
    @Volatile
    var writesAllowed: Boolean = false

    val guard = LogitechWriteGuard(featureAt = { features[it] }, writesAllowed = { writesAllowed })

    @Volatile
    private var onEvent: ((HidppReport) -> Unit)? = null

    @Volatile
    private var waiting: Pair<HidppRequest, CompletableDeferred<HidppReport>>? = null

    private var lastSoftwareId = Hidpp.SOFTWARE_IDS.first

    /** The next software id in [Hidpp.SOFTWARE_IDS], one per send (attempts included). Called under the request lock. */
    private fun nextSoftwareId(): Int {
        lastSoftwareId = if (lastSoftwareId >= Hidpp.SOFTWARE_IDS.last) Hidpp.SOFTWARE_IDS.first else lastSoftwareId + 1
        return lastSoftwareId
    }

    @Volatile
    override var isOpen: Boolean = true
        private set

    private val reader: Job = scope.launch(start = CoroutineStart.LAZY) {
        try {
            transport.incoming.collect { chunk -> HidppReport.decode(chunk)?.let { dispatch(it) } }
            finish(null)
        } catch (e: Throwable) {
            finish(e)
            if (e is CancellationException) throw e
        }
    }

    /** Hand every event (software id 0) to [callback], in arrival order, from now on (starts reading the link). */
    fun attach(callback: (HidppReport) -> Unit) {
        onEvent = callback
        reader.start()
    }

    private fun dispatch(report: HidppReport) {
        val w = waiting
        if (w != null && report.answers(w.first)) {
            w.second.complete(report)
            return
        }
        if (report.isNotification) {
            LogitechLog.d("<- $report")
            onEvent?.invoke(report)
        }
    }

    /**
     * Sends [request] and returns its reply, which may be an error report ([HidppReport.isError],
     * [HidppReport.isLegacyError]), or null when nothing answered within [timeoutMs] after each of
     * [attempts] sends. A "busy" error is tried again a moment later. Throws
     * [HeadphoneCommandException] when the guard refuses the request or the link is closed or lost.
     */
    suspend fun request(request: HidppRequest, timeoutMs: Long = replyTimeoutMs, attempts: Int = 1): HidppReport? =
        requestLock.withLock {
            reader.start()
            if (!guard.isAllowed(request)) {
                LogitechLog.w("refused -> $request")
                throw HeadphoneCommandException("Wubwob doesn't send that command to Logitech headsets ($request)")
            }
            var busyLeft = BUSY_RETRIES
            var tries = 0
            while (tries < attempts) {
                if (!isOpen) throw HeadphoneCommandException(NOT_CONNECTED)
                val sent = request.withSoftwareId(nextSoftwareId())
                if (!guard.isAllowed(sent)) throw HeadphoneCommandException("Wubwob doesn't send that command to Logitech headsets ($request)")
                val answer = CompletableDeferred<HidppReport>()
                waiting = sent to answer
                try {
                    LogitechLog.d("-> $sent")
                    try {
                        // Bounded: a write that never finishes closes the link instead of pinning the request lock.
                        transport.writeBounded(sent.encode(), scope) { finish(it) }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        finish(e)
                        throw HeadphoneCommandException("Connection to the headphones was lost", e)
                    }
                    val reply = withTimeoutOrNull(timeoutMs) { answer.await() }
                    if (reply != null) {
                        LogitechLog.d("<- $reply")
                        if (reply.isError && reply.errorCode == Hidpp.ERR_BUSY && busyLeft-- > 0) {
                            delay(BUSY_PAUSE_MS)
                            continue
                        }
                        return@withLock reply
                    }
                } finally {
                    waiting = null
                }
                tries++
            }
            null
        }

    override suspend fun awaitClosed(): Throwable? {
        reader.start() // an unread link would never be seen to end
        return closed.await()
    }

    override fun close() = finish(null)

    private fun finish(cause: Throwable?) {
        if (!isOpen) return
        isOpen = false
        try { transport.close() } catch (_: Exception) { }
        // Not cancel(): a waiting caller must hear "not connected", not a bare CancellationException.
        waiting?.second?.completeExceptionally(HeadphoneCommandException(NOT_CONNECTED))
        closed.complete(cause)
        scope.cancel()
    }

    companion object {
        const val NOT_CONNECTED = "Headphones not connected"

        /** A USB report comes back in milliseconds; a receiver relaying to a headset takes longer. */
        const val REPLY_TIMEOUT_MS = 1_000L

        private const val BUSY_RETRIES = 3
        private const val BUSY_PAUSE_MS = 60L
    }
}

/**
 * Log tag `Ruru/Logitech`. Lines carry device and feature indexes, function numbers and decoded
 * values, never raw payloads (a name chunk is harmless, but the rule is kept the same as every other
 * maker's: the connection report is what people paste into public bug reports).
 */
internal object LogitechLog {
    const val TAG = "Ruru/Logitech"
    fun d(msg: String) { LogRing.add('D', "Logitech", msg); Logging.sink(LogLevel.DEBUG, TAG, msg, null) }
    fun i(msg: String) { LogRing.add('I', "Logitech", msg); Logging.sink(LogLevel.INFO, TAG, msg, null) }
    fun w(msg: String, t: Throwable? = null) { LogRing.add('W', "Logitech", msg); Logging.sink(LogLevel.WARN, TAG, msg, t) }
}
