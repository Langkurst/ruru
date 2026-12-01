package io.github.langkurst.ruru.sleep

import kotlinx.datetime.TimeZone
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** The time a once-only alarm was last armed to ring at, kept so the phone can tell later that it has rung. */
@Serializable
data class OnceArmed(val id: String, val hour: Int, val minute: Int, val atMillis: Long)

/**
 * A once-only alarm (no days chosen) rings one time and then switches itself off. Android sees it ring and does
 * that itself; an iPhone's system rings the alarm while Ruru is closed, so Ruru remembers what it armed
 * ([armedNow]) and, the next time it looks at the alarms, switches off every once-only alarm whose armed time has
 * passed ([expired]). Without this the alarm would be armed again for the next day, every day.
 */
object OnceAlarmRules {
    /** Where the armed times are kept; deliberately not in the backup (they describe this phone's system alarms). */
    const val KEY = "sleep.onceArmed"

    private val json = Json { ignoreUnknownKeys = true }
    private val list = ListSerializer(OnceArmed.serializer())

    private fun isOnce(alarm: SleepAlarm) = alarm.days.none { it in 1..7 }

    /** The ids of enabled once-only alarms that were armed for a time that has now passed (and not changed since). */
    fun expired(alarms: List<SleepAlarm>, armed: List<OnceArmed>, nowMillis: Long): Set<String> {
        val byId = armed.associateBy { it.id }
        return alarms.filter { a ->
            val was = byId[a.id]
            a.enabled && isOnce(a) && was != null && was.hour == a.hour && was.minute == a.minute && was.atMillis <= nowMillis
        }.map { it.id }.toSet()
    }

    /** What to remember after arming [alarms] now: each enabled once-only alarm and the time it will ring. */
    fun armedNow(alarms: List<SleepAlarm>, nowMillis: Long, zone: TimeZone): List<OnceArmed> =
        alarms.filter { it.enabled && isOnce(it) }.mapNotNull { a ->
            SleepPlanner.nextRing(a, nowMillis, zone)?.let { OnceArmed(a.id, a.hour, a.minute, it) }
        }

    fun encode(armed: List<OnceArmed>): String = json.encodeToString(list, armed)

    fun decode(text: String?): List<OnceArmed> =
        text?.let { runCatching { json.decodeFromString(list, it) }.getOrNull() }.orEmpty()
}
