package io.github.langkurst.ruru.app

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Sends the values of one setting while a slider is dragged, so the headphones follow the finger.
 *
 * The first value is written at once. While a write is in flight a newer value overwrites one pending
 * slot (so values in between are skipped, never queued), and when the write finishes the newest pending
 * value is written. At most one write is in flight, the last value is always written, and nothing is
 * written once the value stops changing. A failed write is reported through [onFailure] and does not
 * stop later values.
 *
 * [onBusyChange] is called with true when a run of writes starts and with false when that run ends (one
 * pair per run, so a counter stays right even when a new run starts as the old one ends); a screen keeps
 * showing the dragged value until the count is back to zero and the headphones' own value has arrived.
 */
class LatestWinsSender<T : Any>(
    private val scope: CoroutineScope,
    private val onBusyChange: (Boolean) -> Unit = {},
    private val onFailure: (Throwable) -> Unit = {},
    private val write: suspend (T) -> Unit,
) {
    private class Slot<T>(val inFlight: Boolean = false, val pending: T? = null)

    private val slot = MutableStateFlow(Slot<T>())

    /** True while a write is in flight or one is waiting. */
    val busy: Boolean get() = slot.value.inFlight

    fun submit(value: T) {
        var start = false
        slot.update { s ->
            start = !s.inFlight
            if (start) Slot(inFlight = true) else Slot(inFlight = true, pending = value)
        }
        if (!start) return
        onBusyChange(true)
        scope.launch {
            try {
                var next: T = value
                while (true) {
                    try {
                        write(next)
                    } catch (e: CancellationException) {
                        slot.value = Slot() // stopped: leave the sender idle
                        throw e
                    } catch (e: Throwable) {
                        onFailure(e)
                    }
                    var after: T? = null
                    slot.update { s ->
                        after = s.pending
                        if (s.pending != null) Slot(inFlight = true) else Slot()
                    }
                    next = after ?: break
                }
            } finally {
                onBusyChange(false)
            }
        }
    }
}
