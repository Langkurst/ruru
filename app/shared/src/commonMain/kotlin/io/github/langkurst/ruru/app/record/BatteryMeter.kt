package io.github.langkurst.ruru.app.record

/** [points] of the battery (100 is a full one) used up in [minutes]. */
data class BatteryUse(val points: Int, val minutes: Int)

/**
 * Times how fast a battery goes down, from nothing but the number the headphones give.
 *
 * Many headphones only count in tens, so a number on its own says little: 90 can be nearly 100 or nearly 80. What is exact is the moment
 * it falls. So only the time between two falls counts, both seen in one go, and the part of a step that was already gone when Ruru
 * started watching is thrown away. Charging, a lost connection, a computer that slept and a number that goes up all start it again.
 */
class BatteryMeter {
    private var percent: Int? = null
    private var fellAt: Long? = null
    private var seenAt = 0L

    /** Call it often (once a minute at least) with the battery now. Gives the use between the last two falls when there is one. */
    fun next(percent: Int?, charging: Boolean?, nowMs: Long): BatteryUse? {
        val before = this.percent
        val gap = nowMs - seenAt
        seenAt = nowMs
        this.percent = percent.takeIf { charging != true }
        if (this.percent == null || before == null || percent == null || percent > before || gap !in 0..LONGEST_GAP_MS) {
            fellAt = null
            return null
        }
        if (percent == before) return null
        val from = fellAt
        fellAt = nowMs
        if (from == null) return null
        val use = BatteryUse(before - percent, ((nowMs - from + 30_000) / 60_000).toInt())
        return use.takeIf { it.hours in SHORTEST_HOURS..LONGEST_HOURS }
    }

    companion object {
        /** No reading for longer than this means the computer slept, so the time in between can't be used. */
        const val LONGEST_GAP_MS = 5 * 60_000L

        // Outside these a number jumped, and it says nothing about the battery.
        private const val SHORTEST_HOURS = 2.0
        private const val LONGEST_HOURS = 200.0
    }
}

/** How many hours a full battery would last at this pace. */
val BatteryUse.hours: Double get() = if (points <= 0) 0.0 else minutes / 60.0 * 100 / points
