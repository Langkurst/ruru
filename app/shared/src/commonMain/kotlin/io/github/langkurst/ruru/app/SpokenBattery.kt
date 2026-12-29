package io.github.langkurst.ruru.app

import io.github.langkurst.ruru.link.Words
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlin.time.TimeSource

/**
 * Says the battery level and the connected devices once each time the headphones connect. Some headphones used to say this
 * themselves until an update took it out. Nothing is sent to the headphones: the words are spoken by the computer's own voice.
 *
 * It waits [SETTLE_MS] after the first battery reading, so the list of devices has been read and the computer has moved its
 * sound to the headphones. A connection that drops and comes back within [QUIET_MS] is not announced again.
 */
class SpokenBattery(
    private val isOn: () -> Boolean,
    private val nowMs: () -> Long = steadyClock(),
    private val say: suspend (Reading) -> Unit,
) {
    /** What is said: [headphones] tells one pair from another and finds their sound output, [devices] are the names they are connected to. */
    data class Reading(val headphones: String, val percent: Int, val devices: List<String>) {
        val words: Words
            get() = when (devices.size) {
                0 -> Words("spoken_battery", percent)
                1 -> Words("spoken_battery_device", percent, devices[0])
                else -> Words("spoken_battery_devices", percent, devices[0], devices[1])
            }

        companion object {
            /** Null while there is nothing to say: not connected, or no battery level read yet. */
            fun of(state: AppState): Reading? {
                val h = state.headset
                val percent = h.batteryPercent
                if (state.phase != Phase.Connected || percent == null) return null
                val names = h.pairedDevices
                    .filter { it.isConnected == true || it.isActiveSource }
                    .sortedByDescending { it.isActiveSource }
                    .mapNotNull { d -> d.name?.let(::speakable)?.takeIf { it.isNotEmpty() } }
                return Reading(h.connection.deviceName ?: h.info?.productName.orEmpty(), percent, names)
            }

            /** A device name without the brackets and signs some voices take for instructions, and not too long to listen to. */
            internal fun speakable(name: String): String =
                name.map { if (it in "[]<>{}/\\|\"`" || it.isISOControl()) ' ' else it }.joinToString("").trim().replace(Regex(" +"), " ").take(MAX_NAME)
        }
    }

    /** Runs for as long as Ruru does. Demo mode is never announced. */
    suspend fun run(states: Flow<AppState>) {
        var latest: Reading? = null
        var announced: String? = null
        var lostAt = 0L
        states
            .map { if (it.demo) null else Reading.of(it) }
            .onEach { latest = it }
            .map { it?.headphones }
            .distinctUntilChanged()
            .collectLatest { headphones ->
                if (headphones == null) {
                    lostAt = nowMs()
                    return@collectLatest
                }
                if (headphones == announced && nowMs() - lostAt < QUIET_MS) return@collectLatest
                delay(SETTLE_MS)
                val reading = latest ?: return@collectLatest
                announced = headphones
                if (isOn()) say(reading)
            }
    }

    companion object {
        const val SETTLE_MS = 3_000L
        const val QUIET_MS = 20_000L
        private const val MAX_NAME = 40

        private fun steadyClock(): () -> Long = TimeSource.Monotonic.markNow().let { start -> { start.elapsedNow().inWholeMilliseconds } }
    }
}
