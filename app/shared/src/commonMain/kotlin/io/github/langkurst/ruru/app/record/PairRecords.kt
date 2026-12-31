package io.github.langkurst.ruru.app.record

import io.github.langkurst.ruru.app.AppState
import io.github.langkurst.ruru.app.Feature
import io.github.langkurst.ruru.app.HeadphoneNames
import io.github.langkurst.ruru.app.settings.MemorySettingsStore
import io.github.langkurst.ruru.app.settings.SettingsJson
import io.github.langkurst.ruru.app.settings.SettingsStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The records of every pair this computer has kept one for. Off until the person turns it on, kept in Ruru's own settings on this device,
 * sent nowhere and left out of the settings backup. Turning it off deletes them all.
 */
class PairRecords(
    private val store: SettingsStore,
    /** True for the made-up records a picture of demo mode shows. A real record never shows in demo mode. */
    private val demo: Boolean = false,
) {
    private val names = HeadphoneNames(store)
    private val switch = MutableStateFlow(store.getBoolean(KEY_ON, false))
    val on: StateFlow<Boolean> = switch.asStateFlow()

    private val all = MutableStateFlow(if (switch.value) read(store.getString(KEY_PAIRS)) else emptyMap())
    val records: StateFlow<Map<String, PairRecord>> = all.asStateFlow()

    fun turn(on: Boolean) {
        store.putBoolean(KEY_ON, on)
        if (!on) {
            store.remove(KEY_PAIRS)
            all.value = emptyMap()
        }
        switch.value = on
    }

    /** What the record of these headphones is kept under, or null when they have no name or shouldn't be recorded here. */
    fun keyOf(state: AppState): String? = if (state.demo != demo) null else names.keyOf(state)

    /** Keeps [record], unless the person turned the switch off a moment ago. */
    internal fun keep(key: String, record: PairRecord) {
        if (!switch.value || all.value[key] == record) return
        // The pair used last goes to the end, and the oldest falls off.
        val next = (all.value - key + (key to record)).entries.toList().takeLast(MAX_PAIRS).associate { it.key to it.value }
        all.value = next
        store.putString(KEY_PAIRS, write(next))
    }

    companion object {
        const val KEY_ON = "record.on"
        const val KEY_PAIRS = "record.pairs"
        private const val MAX_PAIRS = 12
        private const val VERSION = 1

        internal fun write(pairs: Map<String, PairRecord>): String = SettingsJson.write(linkedMapOf("version" to VERSION, "pairs" to pairs.mapValues { (_, r) -> json(r) }))

        private fun json(r: PairRecord): Map<String, Any?> = linkedMapOf(
            "since" to r.since,
            "firmware" to r.look?.firmware,
            "features" to r.look?.features?.map { it.name },
            "settings" to r.look?.settings?.mapKeys { it.key.name },
            "months" to r.months.map { linkedMapOf("firmware" to it.firmware, "month" to it.month, "points" to it.use.points, "minutes" to it.use.minutes) },
            "changes" to r.changes.map { c ->
                linkedMapOf("day" to c.day, "from" to c.from, "to" to c.to, "lost" to c.lost.map { it.name }, "gained" to c.gained.map { it.name }, "changed" to c.changed.map { it.name })
            },
        )

        /** Whatever can't be read is left out. A damaged text gives no records, never an error. */
        internal fun read(text: String?): Map<String, PairRecord> {
            val root = text?.let { runCatching { SettingsJson.parse(it) }.getOrNull() } as? Map<*, *> ?: return emptyMap()
            if (root["version"] != VERSION.toDouble()) return emptyMap()
            val out = LinkedHashMap<String, PairRecord>()
            for ((k, v) in root["pairs"] as? Map<*, *> ?: return emptyMap()) out[k as? String ?: continue] = record(v as? Map<*, *> ?: continue) ?: continue
            return out
        }

        private fun record(m: Map<*, *>): PairRecord? = PairRecord(
            since = m["since"] as? String ?: return null,
            look = (m["firmware"] as? String)?.let { fw ->
                PairLook(fw, features(m["features"]), (m["settings"] as? Map<*, *>).orEmpty().entries.mapNotNull { (k, v) -> feature(k)?.let { f -> (v as? String)?.let { f to it } } }.toMap())
            },
            months = maps(m["months"]).mapNotNull { x ->
                val points = (x["points"] as? Double)?.toInt()?.takeIf { it > 0 } ?: return@mapNotNull null
                val minutes = (x["minutes"] as? Double)?.toInt()?.takeIf { it > 0 } ?: return@mapNotNull null
                MonthOfUse(x["firmware"] as? String ?: return@mapNotNull null, x["month"] as? String ?: return@mapNotNull null, BatteryUse(points, minutes))
            },
            changes = maps(m["changes"]).mapNotNull { x ->
                FirmwareChange(
                    x["day"] as? String ?: return@mapNotNull null, x["from"] as? String ?: return@mapNotNull null, x["to"] as? String ?: return@mapNotNull null,
                    features(x["lost"]), features(x["gained"]), features(x["changed"]),
                )
            },
        )

        private fun maps(v: Any?): List<Map<*, *>> = (v as? List<*>).orEmpty().filterIsInstance<Map<*, *>>()
        private fun features(v: Any?): Set<Feature> = (v as? List<*>).orEmpty().mapNotNull(::feature).toSet()

        /** A name this version doesn't know (from a newer one) is skipped. */
        private fun feature(v: Any?): Feature? = Feature.entries.firstOrNull { it.name == v }

        /** Records held in memory only, for pictures and tests. */
        fun inMemory(pairs: Map<String, PairRecord>, demo: Boolean = true): PairRecords {
            val store = MemorySettingsStore()
            store.putBoolean(KEY_ON, true)
            store.putString(KEY_PAIRS, write(pairs))
            return PairRecords(store, demo)
        }
    }
}
