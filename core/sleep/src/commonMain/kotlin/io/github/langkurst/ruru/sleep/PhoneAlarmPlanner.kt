package io.github.langkurst.ruru.sleep

import io.github.langkurst.ruru.core.ModeMeaning
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

/**
 * How firmly an alarm on this phone rings. The Sleep tab says so in words, because a phone that is
 * on Silent or in a Focus keeps a plain notification quiet.
 */
enum class AlarmReliability {
    /** The system's own alarm (iOS 26 AlarmKit, Android's alarm clock): rings through Silent and Focus. */
    RINGS_THROUGH_SILENT,

    /** A notification with a sound of up to 30 seconds: Silent mode or a Focus can mute it. */
    CAN_BE_MUTED,
}

/** One alarm notification to ask the system for: when it first fires and whether it repeats each week. */
data class NotificationSlot(
    val id: String,
    /** Local wall-clock time of day it fires, in whole seconds from midnight. */
    val secondOfDay: Int,
    /** ISO weekday 1..7 for a weekly repeat; null for a one-off on [date]. */
    val isoDay: Int?,
    /** The local date of a one-off; null for a weekly repeat. */
    val date: LocalDate?,
    /** The first time it fires, for ordering and for the tests (0 for the night reminders, which only repeat). */
    val firstAtMillis: Long,
    /** Which of the burst this is (0 = the alarm time itself). */
    val burstIndex: Int,
    val alarmId: String,
)

/** What a notification says, as a choice the app turns into words in the phone's language. */
enum class AlarmTextKind { ALARM, NIGHT_QUIET, NIGHT_OTHER }

/**
 * The phone alarms' rules as pure functions: which notifications stand in for an alarm when the
 * system has no real alarm, the night schedule's "tap to switch" reminders, and what the phone can
 * do for a night's extras.
 */
object PhoneAlarmPlanner {
    /** iOS plays at most 30 seconds of a notification sound, so a ring is a few notifications in a row. */
    const val SOUND_SECONDS = 30
    const val BURST = 3

    /** iOS keeps at most 64 pending notifications for an app; a few are left for the night reminders. */
    const val MAX_PENDING = 64
    const val ALARM_BUDGET = 48
    const val ID_PREFIX = "ruru.alarm."
    const val NIGHT_PREFIX = "ruru.night."

    /**
     * The notifications that stand in for [alarms]: for each enabled alarm, [BURST] notifications
     * [SOUND_SECONDS] apart starting at its time, repeating weekly on its days (or once at its next
     * time). Alarms are kept whole and in ring order. When the burst of three would push the total past
     * [budget], every alarm gets a shorter burst (two, then one) so that all of them still ring; only
     * when even one notification each does not fit is an alarm left out ([plan] says which).
     */
    fun slots(alarms: List<SleepAlarm>, nowMillis: Long, zone: TimeZone, budget: Int = ALARM_BUDGET): List<NotificationSlot> =
        plan(alarms, nowMillis, zone, budget).slots

    /** What [plan] decided: the notifications, how many are in each burst, and the alarms that did not fit at all. */
    data class SlotPlan(val slots: List<NotificationSlot>, val burst: Int, val leftOut: List<String>)

    fun plan(alarms: List<SleepAlarm>, nowMillis: Long, zone: TimeZone, budget: Int = ALARM_BUDGET): SlotPlan {
        val live = alarms.mapNotNull { alarm -> SleepPlanner.nextRing(alarm, nowMillis, zone)?.let { alarm to it } }.sortedBy { it.second }
        val burst = (BURST downTo 1).firstOrNull { b -> live.sumOf { (alarm, next) -> alarmSlots(alarm, next, zone, b).size } <= budget } ?: 1
        val out = ArrayList<NotificationSlot>()
        val leftOut = ArrayList<String>()
        for ((alarm, next) in live) {
            val group = alarmSlots(alarm, next, zone, burst)
            if (out.size + group.size > budget) leftOut += alarm.id else out += group
        }
        return SlotPlan(out, burst, leftOut)
    }

    private fun alarmSlots(alarm: SleepAlarm, firstRing: Long, zone: TimeZone, bursts: Int): List<NotificationSlot> {
        val days = alarm.days.filter { it in 1..7 }.distinct().sorted()
        val base = alarm.hour.coerceIn(0, 23) * 3600 + alarm.minute.coerceIn(0, 59) * 60
        val out = ArrayList<NotificationSlot>()
        for (burst in 0 until bursts) {
            val offset = burst * SOUND_SECONDS
            val seconds = base + offset
            val wraps = seconds >= 86_400
            val secondOfDay = seconds % 86_400
            val burstId = "$ID_PREFIX${alarm.id}.$burst"
            val at = firstRing + offset * 1000L
            if (days.isEmpty()) {
                val date = Instant.fromEpochMilliseconds(at).toLocalDateTime(zone).date
                out += NotificationSlot(burstId, secondOfDay, null, date, at, burst, alarm.id)
            } else {
                for (day in days) {
                    val fireDay = if (wraps) day % 7 + 1 else day
                    out += NotificationSlot("$burstId.d$day", secondOfDay, fireDay, null, at, burst, alarm.id)
                }
            }
        }
        return out
    }

    /**
     * The night schedule's reminders for an iPhone that is not running Ruru at bedtime: one weekly
     * notification at the bedtime of each night. Tapping it opens Ruru, and connecting is the
     * catch-up that switches the mode. Empty when the schedule does nothing.
     */
    fun nightReminders(schedule: NightSchedule): List<NotificationSlot> {
        if (!schedule.isActive) return emptyList()
        val second = schedule.bedtime.hour * 3600 + schedule.bedtime.minute * 60
        return schedule.days.filter { it in 1..7 }.sorted().map { day ->
            NotificationSlot("${NIGHT_PREFIX}d$day", second, day, null, 0L, 0, "night")
        }
    }

    fun nightTextKind(schedule: NightSchedule): AlarmTextKind =
        if (schedule.nightMode.meaning == ModeMeaning.QUIET) AlarmTextKind.NIGHT_QUIET else AlarmTextKind.NIGHT_OTHER

    /** The alarm's title: its own label when it has one, else the app's word for an alarm. */
    fun alarmTitle(alarm: SleepAlarm?, fallback: String): String = alarm?.label?.trim()?.takeIf { it.isNotEmpty() } ?: fallback

    /**
     * The night extras an iPhone can do. Do Not Disturb and a volume cap are not open to apps on
     * iOS (a Focus is the person's own; the volume buttons are theirs).
     */
    fun supportedExtras(): Set<NightExtra> = setOf(NightExtra.TOUCH_LOCK, NightExtra.PROMPTS_OFF)

    /** The system's alarm is used when the phone has one; otherwise the notification stand-in. */
    fun reliability(systemAlarmAvailable: Boolean): AlarmReliability =
        if (systemAlarmAvailable) AlarmReliability.RINGS_THROUGH_SILENT else AlarmReliability.CAN_BE_MUTED
}
