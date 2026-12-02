package io.github.langkurst.ruru.ui

import androidx.compose.runtime.withFrameNanos
import io.github.langkurst.ruru.link.LogRing
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.concurrent.Volatile

/**
 * An opt-in measure of how smoothly a slider drags. Off unless the desktop app is started with `RURU_FRAME_LOG=1` (or
 * `-Druru.frameLog=true`). While on, every slider drag records the time between drawn frames (so it asks for a frame each
 * refresh while the pointer is down) and, on release, adds one line to the log ring: frames, median, 95th percentile and
 * longest frame time, and how many frames were missed. [echo] also receives the line (the desktop app prints it).
 */
object FrameLog {
    @Volatile
    var enabled: Boolean = false

    @Volatile
    var echo: (String) -> Unit = {}

    internal fun report(line: String) {
        LogRing.add('I', "Frames", line)
        echo(line)
    }
}

/** What the frame intervals of one drag add up to. Times are milliseconds. */
data class FrameStats(val frames: Int, val medianMs: Double, val p95Ms: Double, val maxMs: Double, val dropped: Int) {
    fun line(label: String): String =
        "drag $label: $frames frames, median ${fmt(medianMs)} ms (${if (medianMs > 0) (1000.0 / medianMs).toInt() else 0} Hz), p95 ${fmt(p95Ms)} ms, max ${fmt(maxMs)} ms, dropped $dropped"

    companion object {
        private fun fmt(v: Double): String {
            val tenths = (v * 100).toLong()
            return "${tenths / 100}.${(tenths % 100).toString().padStart(2, '0')}"
        }

        /**
         * Median, 95th percentile and longest of [intervalsNs] (the time from one drawn frame to the next). A frame is dropped
         * when its interval is over one and a half display periods, taking the median as the display period; a long
         * interval counts as the whole frames it covered, less the one that was drawn. Null for no data.
         */
        fun of(intervalsNs: List<Long>): FrameStats? {
            if (intervalsNs.isEmpty()) return null
            val sorted = intervalsNs.sorted()
            val median = sorted[sorted.size / 2] / 1e6
            val p95 = sorted[((sorted.size - 1) * 95 + 50) / 100] / 1e6
            val period = median.coerceAtLeast(1.0)
            var dropped = 0
            for (ns in intervalsNs) {
                val ms = ns / 1e6
                if (ms > period * 1.5) dropped += (ms / period).toInt() - 1
            }
            return FrameStats(intervalsNs.size, median, p95, sorted.last() / 1e6, dropped)
        }
    }
}

/** Collects the frame intervals between [start] and [stop], then reports them through [FrameLog]. */
internal class FrameRecorder(private val label: String) {
    private val intervals = ArrayList<Long>(2048)
    private var job: Job? = null

    fun start(scope: CoroutineScope) {
        job = scope.launch {
            var last = -1L
            while (isActive) {
                val now = withFrameNanos { it }
                if (last >= 0) intervals += now - last
                last = now
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        // The first interval is the press itself waking the loop; it is not a frame the drag drew.
        val stats = FrameStats.of(if (intervals.size > 2) intervals.drop(1) else intervals) ?: return
        FrameLog.report(stats.line(label))
        intervals.clear()
    }
}
