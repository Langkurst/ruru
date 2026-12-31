package io.github.langkurst.ruru.app.record

import io.github.langkurst.ruru.app.AppState
import io.github.langkurst.ruru.app.Feature
import io.github.langkurst.ruru.app.SupportSummary
import kotlin.math.roundToInt

/** What was used up under one firmware version in one month ("2027-01"). */
data class MonthOfUse(val firmware: String, val month: String, val use: BatteryUse)

/**
 * What is different since the firmware changed. It is what Ruru can see from outside: a setting may also have been changed on a phone in
 * the meantime, so the app says "since", never "because".
 */
data class FirmwareChange(
    val day: String,
    val from: String,
    val to: String,
    /** Answered before the change and not since. One that answers later after all comes off the list. */
    val lost: Set<Feature>,
    val gained: Set<Feature>,
    /** There before and after, with another value. */
    val changed: Set<Feature>,
)

/** What the headphones have and how they are set, at one moment. */
data class PairLook(val firmware: String, val features: Set<Feature>, val settings: Map<Feature, String>) {
    companion object {
        /** Null while the headphones haven't said which firmware they run. */
        fun of(state: AppState): PairLook? {
            val h = state.headset
            val firmware = h.info?.firmwareVersion?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            val settings = buildMap {
                h.eq?.let { put(Feature.EQUALISER, "${it.bass} ${it.mid} ${it.treble}") }
                h.sidetone?.let { put(Feature.SELF_VOICE, it.name) }
                h.multipointEnabled?.let { put(Feature.MULTIPOINT, "$it") }
                h.autoOffMinutes?.let { put(Feature.AUTO_OFF, "$it") }
                h.autoPlayPause?.let { put(Feature.AUTO_PLAY, "$it") }
                h.autoAnswer?.let { put(Feature.AUTO_ANSWER, "$it") }
                h.voicePrompts?.let { put(Feature.VOICE_PROMPTS, "${it.enabled}") }
                h.touchControlsEnabled?.let { put(Feature.TOUCH, "$it") }
                h.allShortcutButtons.takeIf { it.isNotEmpty() }?.let { put(Feature.SHORTCUT, it.joinToString(" ") { b -> "${b.buttonId}:${b.eventType}:${b.action.name}" }) }
                h.modes.filter { it.isConfigured }.takeIf { it.isNotEmpty() }?.let { put(Feature.MODES, it.joinToString(" ") { m -> "${m.index}${if (m.isFavorite) "*" else ""}" }) }
            }
            return PairLook(firmware, SupportSummary.of(state).works.toSet(), settings)
        }
    }
}

/** What Ruru has noted about one pair of headphones. It holds no address, no serial number and nothing about what was played. */
data class PairRecord(
    val since: String,
    val look: PairLook? = null,
    val months: List<MonthOfUse> = emptyList(),
    val changes: List<FirmwareChange> = emptyList(),
) {
    /** Hours a full battery lasts on the firmware the headphones run now, or null when too little was seen. The newest months count first. */
    val hours: Int? get() = look?.let { hoursOn(it.firmware) }

    /** The firmware before this one and the hours it gave, when both are known well enough to put beside each other. */
    val earlier: Pair<String, Int>? get() {
        val now = look?.firmware ?: return null
        if (hours == null) return null
        val before = months.lastOrNull { it.firmware != now }?.firmware ?: return null
        return hoursOn(before)?.let { before to it }
    }

    /** How long was watched for the figure in [hours], in whole hours. */
    val watchedHours: Int get() = look?.let { l -> (lately(l.firmware).minutes / 60.0).roundToInt() } ?: 0

    private fun hoursOn(firmware: String): Int? = lately(firmware).takeIf { it.points >= ENOUGH_POINTS }?.hours?.roundToInt()

    /** The newest months on [firmware], going back until there is plenty, so a battery that wears shows it. */
    private fun lately(firmware: String): BatteryUse {
        var sum = BatteryUse(0, 0)
        for (m in months.asReversed()) {
            if (m.firmware != firmware) continue
            sum += m.use
            if (sum.points >= PLENTY_POINTS) break
        }
        return sum
    }

    fun used(use: BatteryUse, firmware: String, month: String): PairRecord {
        val i = months.indexOfLast { it.firmware == firmware && it.month == month }
        val next = if (i < 0) months + MonthOfUse(firmware, month, use) else months.toMutableList().also { it[i] = it[i].copy(use = it[i].use + use) }
        return copy(months = next.takeLast(MAX_MONTHS))
    }

    /** The headphones as they are [now]. Another firmware than last time puts a [FirmwareChange] on the record. */
    fun seen(now: PairLook, day: String): PairRecord {
        val before = look ?: return copy(look = now)
        if (before.firmware != now.firmware) {
            val change = FirmwareChange(
                day, before.firmware, now.firmware,
                lost = before.features - now.features,
                gained = now.features - before.features,
                changed = now.settings.filter { (k, v) -> before.settings[k]?.let { it != v } == true }.keys,
            )
            return copy(look = now, changes = (changes + change).takeLast(MAX_CHANGES))
        }
        // One read that failed isn't a feature gone, so what answered once on this firmware stays known.
        val known = now.copy(features = before.features + now.features, settings = before.settings + now.settings)
        val last = changes.lastOrNull()?.takeIf { it.to == now.firmware && it.lost.any(now.features::contains) } ?: return copy(look = known)
        return copy(look = known, changes = changes.dropLast(1) + last.copy(lost = last.lost - now.features))
    }

    companion object {
        /** Three steps of ten. With fewer, one odd day decides the figure. */
        const val ENOUGH_POINTS = 30
        const val PLENTY_POINTS = 200
        const val MAX_MONTHS = 48
        const val MAX_CHANGES = 20
    }
}

private operator fun BatteryUse.plus(o: BatteryUse) = BatteryUse(points + o.points, minutes + o.minutes)
