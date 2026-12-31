package io.github.langkurst.ruru.app.record

import io.github.langkurst.ruru.app.AppState
import io.github.langkurst.ruru.app.Phase
import io.github.langkurst.ruru.app.settings.todayText
import io.github.langkurst.ruru.core.FormFactor
import io.github.langkurst.ruru.core.HeadphoneState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.transformLatest
import kotlin.time.Clock

/**
 * Writes the record of the pair that is connected, for as long as Ruru runs. It only looks at what the app has read anyway: it asks the
 * headphones nothing extra and sends them nothing.
 */
class PairRecorder(
    private val records: PairRecords,
    /** The clock on the wall and not a steady one, so a computer that slept shows as a gap on every system. */
    private val nowMs: () -> Long = { Clock.System.now().toEpochMilliseconds() },
    private val today: () -> String = ::todayText,
) {
    private val meter = BatteryMeter()
    private var pair: String? = null
    private var connectedAt = 0L

    @OptIn(ExperimentalCoroutinesApi::class)
    suspend fun run(states: Flow<AppState>) {
        combine(states, records.on) { state, on -> state.takeIf { on } }
            .transformLatest { state ->
                // The same state again every minute: the battery meter has to know that time went by.
                while (true) {
                    emit(state)
                    delay(TICK_MS)
                }
            }
            .collect(::look)
    }

    private fun look(state: AppState?) {
        val now = nowMs()
        val key = state?.takeIf { it.phase == Phase.Connected && it.headset.isConnected }?.let(records::keyOf)
        if (key != pair) {
            pair = key
            connectedAt = now
            meter.next(null, null, now)
        }
        if (state == null || key == null) return
        val h = state.headset
        val firmware = h.info?.firmwareVersion?.trim()?.takeIf { it.isNotEmpty() }
        val use = meter.next(h.batteryPercent.takeIf { h.oneBattery }, h.isCharging, now)
        var record = records.records.value[key] ?: PairRecord(today())
        if (use != null && firmware != null) record = record.used(use, firmware, today().take(MONTH))
        // A moment after connecting, so a setting that is still being read isn't taken for one that is gone.
        if (now - connectedAt >= SETTLE_MS) PairLook.of(state)?.let { record = record.seen(it, today()) }
        records.keep(key, record)
    }

    /** Earbuds charge in their case and each has its own battery, so one figure for the two would mislead. */
    private val HeadphoneState.oneBattery: Boolean
        get() = capabilities.formFactor == FormFactor.HEADPHONES && battery?.left == null && battery?.right == null

    companion object {
        const val TICK_MS = 60_000L
        const val SETTLE_MS = 15_000L
        private const val MONTH = 7
    }
}
