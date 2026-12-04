package io.github.langkurst.ruru.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** How long a chosen mode waits for the headphones to say they are in it before the row goes back, in milliseconds. */
internal const val MODE_PENDING_MS = 3_000L

/** A mode change the headphones have confirmed: its [name] and how long it took, in whole milliseconds. */
internal class ConfirmedMode(val name: String, val millis: Long)

/**
 * What the person chose in the mode list and is still waiting for (docs/DESIGN.md, "Pending and confirmed"). This is only what the screen
 * remembers: nothing here sends anything, the list still calls the controller as it always did. While [pending] is set and differs from the
 * headphones' current mode, that row shows the spinner and "Switching". When the headphones report the chosen mode, [confirmed] holds
 * its name and the time it took; after [timeoutMs] (3 s) without an answer the pending state is dropped without a word.
 */
@Stable
internal class ModeChange(private val timeoutMs: Long = MODE_PENDING_MS) {
    /** The mode index asked for and not yet reported, or null. */
    var pending by mutableStateOf<Int?>(null)
        private set

    /** The last change confirmed in this session, or null before the first one. */
    var confirmed by mutableStateOf<ConfirmedMode?>(null)
        private set

    private var asked: TimeMark = TimeSource.Monotonic.markNow()

    /** The person chose [index] while the headphones are in [current]. */
    fun choose(index: Int, current: Int?) {
        if (index == current) {
            pending = null
            return
        }
        confirmed = null
        asked = TimeSource.Monotonic.markNow()
        pending = index
    }

    internal fun elapsedMs() = asked.elapsedNow().inWholeMilliseconds

    internal fun confirm(name: String) {
        confirmed = ConfirmedMode(name, elapsedMs())
        pending = null
    }

    internal fun giveUp(index: Int) {
        if (pending == index) pending = null
    }

    /**
     * Keeps watching while a mode is pending: confirms it when [current] becomes the chosen one ([pendingName] is its name), and gives up after
     * the timeout. Call it from the composable that draws the list.
     */
    @Composable
    fun Watch(current: Int?, pendingName: String?) {
        val chosen = pending
        LaunchedEffect(chosen, current) {
            if (chosen == null) return@LaunchedEffect
            if (current == chosen) {
                confirm(pendingName ?: "")
            } else {
                delay((timeoutMs - elapsedMs()).coerceAtLeast(0L))
                giveUp(chosen)
            }
        }
    }
}

/** Milliseconds as seconds with one decimal ("0.4"), the decimal mark from the language's own [decimal]. */
internal fun secondsText(millis: Long, decimal: String): String {
    val tenths = (millis + 50L) / 100L
    return "${tenths / 10}$decimal${tenths % 10}"
}
