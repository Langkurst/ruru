package io.github.langkurst.ruru.app.eq

import io.github.langkurst.ruru.link.Words
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Where "Download and install Equalizer APO" has got to. The Equaliser page draws one card from it. */
sealed interface EqInstallState {
    /** Nothing asked yet (or the card was put away). */
    data object Idle : EqInstallState

    /** [totalBytes] is -1 when the server did not say. */
    data class Downloading(val version: String, val doneBytes: Long, val totalBytes: Long) : EqInstallState {
        val fraction: Float get() = if (totalBytes > 0) (doneBytes.toFloat() / totalBytes).coerceIn(0f, 1f) else 0f
    }

    /** The downloaded file matched its checksum and Windows was asked to run it. Ruru waits for Equalizer APO to appear. */
    data class InstallerOpen(val version: String) : EqInstallState

    /** One plain sentence ([reason], a key in strings_eq.xml) and a Try again button. */
    data class Failed(val reason: Words) : EqInstallState
}

/**
 * Downloads and starts the installer of the filtering program, when the person presses the button and
 * not before. Nothing here runs until [start].
 */
interface EqInstaller {
    val state: StateFlow<EqInstallState>

    /** The person pressed Download and install (or Try again). */
    fun start()

    /** The person pressed Cancel while it downloads: stop and delete the partial file. */
    fun cancel()

    /** Put the card away (OK) so the page shows its first button again. */
    fun dismiss()

    /** The program is installed now: nothing more to show. */
    fun finished()
}

/**
 * A stand-in installer for demo mode, snapshots and tests. It never goes online: [start] makes a fake download of
 * [sizeBytes] at [bytesPerSecond] (a few seconds), then moves to [EqInstallState.InstallerOpen], and [onOpened]
 * runs (the fake backend uses it to look installed). With no [scope] it stays where [initial] put it.
 */
class FakeEqInstaller(
    private val scope: CoroutineScope? = null,
    initial: EqInstallState = EqInstallState.Idle,
    private val sizeBytes: Long = 11_980_366,
    private val bytesPerSecond: Long = 2_400_000,
    private val onOpened: () -> Unit = {},
) : EqInstaller {
    private val current = MutableStateFlow(initial)
    override val state: StateFlow<EqInstallState> = current.asStateFlow()
    private var job: Job? = null

    /** How many times each button was pressed, for tests. */
    var starts = 0
        private set
    var cancels = 0
        private set

    override fun start() {
        starts++
        val s = scope ?: return
        job?.cancel()
        job = s.launch {
            var done = 0L
            current.value = EqInstallState.Downloading(VERSION, 0, sizeBytes)
            while (done < sizeBytes) {
                delay(TICK_MS)
                done = minOf(sizeBytes, done + bytesPerSecond * TICK_MS / 1000)
                current.value = EqInstallState.Downloading(VERSION, done, sizeBytes)
            }
            current.value = EqInstallState.InstallerOpen(VERSION)
            onOpened()
        }
    }

    override fun cancel() {
        cancels++
        job?.cancel()
        current.value = EqInstallState.Failed(Words("eq_apo_fail_cancelled"))
    }

    override fun dismiss() {
        if (current.value !is EqInstallState.Downloading) current.value = EqInstallState.Idle
    }

    override fun finished() {
        current.value = EqInstallState.Idle
    }

    /** Test control: show any state. */
    fun set(state: EqInstallState) {
        current.value = state
    }

    private companion object {
        const val VERSION = "1.4.2"
        const val TICK_MS = 40L
    }
}
