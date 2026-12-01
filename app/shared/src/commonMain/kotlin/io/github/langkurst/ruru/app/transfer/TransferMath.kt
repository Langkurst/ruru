package io.github.langkurst.ruru.app.transfer

import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * The maths behind the download progress shown for Ruru's own update and for Equalizer APO. All of it is
 * plain arithmetic with no clock and no screen, so it is tested without either.
 */
object SmoothProgress {
    /** How quickly the shown bar closes on the real one: it covers about 63% of the gap every 120 ms. */
    const val TIME_CONSTANT_SECONDS = 0.12

    /** A bar this close to the real value is set to it, so the last sliver does not crawl for ever (half a pixel on a 1000 px bar). */
    private const val SNAP = 0.0005f

    /**
     * One frame of the bar. [shown] is what is drawn now, [target] the real fraction (0 to 1), [dtSeconds] the time
     * since the last frame. The bar moves toward the target by `1 - e^(-dt / tau)` of the gap, which gives the same
     * motion at 60 and at 240 frames a second. The result never goes below [shown] (a bar does not go backwards),
     * never passes [target] (no overshoot) and is always between 0 and 1.
     */
    fun step(shown: Float, target: Float, dtSeconds: Double, tau: Double = TIME_CONSTANT_SECONDS): Float {
        val from = if (shown.isNaN()) 0f else shown.coerceIn(0f, 1f)
        val to = if (target.isNaN()) from else target.coerceIn(0f, 1f)
        if (to <= from || !(dtSeconds > 0.0)) return from
        val k = if (tau <= 0.0) 1.0 else 1.0 - exp(-dtSeconds / tau)
        val next = (from + (to - from) * k).toFloat().coerceIn(from, to)
        return if (to - next < SNAP) to else next
    }
}

/**
 * Bytes per second, as an exponentially weighted average over about [windowSeconds]. Samples come in at any
 * rate (every frame is fine); one is only folded in when at least [minGapSeconds] have passed since the last,
 * so a burst of tiny gaps cannot make the figure jumpy. A pause in the data pulls the average down smoothly.
 */
class SpeedMeter(private val windowSeconds: Double = 1.0, private val minGapSeconds: Double = 0.1) {
    private var lastNanos = -1L
    private var lastBytes = 0L
    private var average = 0.0
    private var primed = false

    /** The smoothed speed, or null until there is a first measurement. */
    val bytesPerSecond: Double? get() = if (primed) average else null

    /** [bytes] is the total so far at [nowNanos] (any steady clock). */
    fun sample(nowNanos: Long, bytes: Long) {
        if (lastNanos < 0) {
            lastNanos = nowNanos
            lastBytes = bytes
            return
        }
        val dt = (nowNanos - lastNanos) / 1e9
        if (dt < minGapSeconds) return
        val instant = max(0L, bytes - lastBytes) / dt
        average = if (primed) average + (instant - average) * (1.0 - exp(-dt / windowSeconds)) else instant
        primed = true
        lastNanos = nowNanos
        lastBytes = max(bytes, lastBytes)
    }
}

enum class TimeUnitKind { SECONDS, MINUTES, HOURS }

/** A time left in the one unit the text uses: "about 6 s", "about 2 min", "about 1 h". */
data class TimeLeft(val value: Int, val unit: TimeUnitKind)

/** What the card says besides the bar: the speed and the time left, as numbers. */
data class Readout(val bytesPerSecond: Double?, val timeLeft: TimeLeft?)

/**
 * Turns byte counts into the speed and time-left text, at most [REFRESHES_PER_SECOND] times a second, so the
 * digits are readable. Call [update] as often as you like (on every frame, or on a timer).
 */
class TransferReadout(private val minIntervalNanos: Long = 1_000_000_000L / REFRESHES_PER_SECOND) {
    private val meter = SpeedMeter()
    private var shownAt = Long.MIN_VALUE
    private var shown = Readout(null, null)

    fun update(nowNanos: Long, doneBytes: Long, totalBytes: Long): Readout {
        meter.sample(nowNanos, doneBytes)
        if (shownAt == Long.MIN_VALUE || nowNanos - shownAt >= minIntervalNanos) {
            val speed = meter.bytesPerSecond
            val remaining = if (totalBytes > 0) totalBytes - doneBytes else -1L
            shown = Readout(speed, TransferText.timeLeft(remaining, speed))
            shownAt = nowNanos
        }
        return shown
    }

    companion object {
        const val REFRESHES_PER_SECOND = 4
    }
}

/** Sizes, speeds and times as short text, rounded so the last digit does not flicker. */
object TransferText {
    private const val KB = 1_000L
    private const val MB = 1_000_000L
    private const val GB = 1_000_000_000L

    /** The unit both sizes of "12.3 of 22.0 MB" are written in, chosen from the larger of the two. */
    fun unitFor(bytes: Long): String = when {
        bytes >= GB -> "GB"
        bytes >= MB -> "MB"
        else -> "KB"
    }

    /** [bytes] as a number in [unit], with [decimal] as the decimal mark: "12.3" (one decimal for MB and GB, none for KB). */
    fun number(bytes: Long, unit: String, decimal: String): String {
        val b = max(0L, bytes)
        if (unit == "KB") return ((b + KB / 2) / KB).toString()
        val divisor = if (unit == "GB") GB else MB
        val tenths = (b * 10 + divisor / 2) / divisor
        return "${tenths / 10}$decimal${tenths % 10}"
    }

    /** A speed such as "2.4 MB/s", "18 MB/s" or "850 KB/s". */
    fun speed(bytesPerSecond: Double, decimal: String): String {
        val v = max(0.0, bytesPerSecond)
        return when {
            v >= 10 * MB -> "${(v / MB).roundToInt()} MB/s"
            v >= MB -> {
                val tenths = (v / MB * 10).roundToInt()
                "${tenths / 10}$decimal${tenths % 10} MB/s"
            }
            v >= 100 * KB -> "${(v / KB / 10).roundToInt() * 10} KB/s"
            else -> "${(v / KB).roundToInt()} KB/s"
        }
    }

    /**
     * The time left for [remainingBytes] at [bytesPerSecond], or null when there is nothing sensible to say (no
     * speed yet, a stall below 1 KB/s, or nothing left). Rounded to what a person can read: whole seconds under
     * 10, steps of 5 seconds up to a minute, then whole minutes, then whole hours.
     */
    fun timeLeft(remainingBytes: Long, bytesPerSecond: Double?): TimeLeft? {
        if (bytesPerSecond == null || bytesPerSecond < KB || remainingBytes <= 0) return null
        val seconds = remainingBytes / bytesPerSecond
        val rounded = when {
            seconds < 10 -> max(1.0, seconds.roundToLong().toDouble())
            seconds < 60 -> (seconds / 5).roundToLong() * 5.0
            else -> seconds
        }
        return when {
            rounded < 60 -> TimeLeft(rounded.toInt(), TimeUnitKind.SECONDS)
            rounded < 3_600 -> TimeLeft(max(1L, (rounded / 60).roundToLong()).toInt(), TimeUnitKind.MINUTES).let {
                if (it.value >= 60) TimeLeft(1, TimeUnitKind.HOURS) else it
            }
            else -> TimeLeft(min(99L, max(1L, (rounded / 3_600).roundToLong())).toInt(), TimeUnitKind.HOURS)
        }
    }
}
