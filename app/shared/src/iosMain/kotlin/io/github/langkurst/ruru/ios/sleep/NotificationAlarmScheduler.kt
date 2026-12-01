package io.github.langkurst.ruru.ios.sleep

import io.github.langkurst.ruru.sleep.NotificationSlot
import io.github.langkurst.ruru.sleep.PhoneAlarmPlanner
import io.github.langkurst.ruru.sleep.SleepAlarm
import io.github.langkurst.ruru.ui.res.Res
import io.github.langkurst.ruru.ui.res.sleep_ios_alarm_body
import io.github.langkurst.ruru.ui.res.sleep_ios_alarm_title
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.TimeZone
import kotlinx.datetime.number
import org.jetbrains.compose.resources.getString
import platform.Foundation.NSDateComponents
import platform.UserNotifications.UNAuthorizationOptionAlert
import platform.UserNotifications.UNAuthorizationOptionSound
import platform.UserNotifications.UNCalendarNotificationTrigger
import platform.UserNotifications.UNMutableNotificationContent
import platform.UserNotifications.UNNotificationRequest
import platform.UserNotifications.UNNotificationSound
import platform.UserNotifications.UNUserNotificationCenter
import kotlin.coroutines.resume

/**
 * The alarm stand-in for an iPhone without AlarmKit (older than iOS 26.1, or before the person
 * allows alarms): local notifications with a bundled sound of at most 30 seconds, [PhoneAlarmPlanner.BURST]
 * of them 30 seconds apart. Silent mode or a Focus can mute a notification, and the Sleep tab says so.
 */
class NotificationAlarmScheduler(private val scope: CoroutineScope) : IosAlarmScheduler {
    private val lock = Mutex()

    override fun ringsThroughSilent(): Boolean = false

    override fun requestPermission(done: (Boolean) -> Unit) {
        Notifications.requestPermission(done)
    }

    override fun replaceAll(rings: List<IosAlarmRing>, done: (Boolean) -> Unit) {
        scope.launch {
            val ok = lock.withLock {
                removePending(PhoneAlarmPlanner.ID_PREFIX)
                val alarms = rings.map { r ->
                    SleepAlarm(id = r.id, hour = r.hour, minute = r.minute, days = r.isoDays.toSet(), label = r.title)
                }
                val plan = PhoneAlarmPlanner.plan(alarms, nowMillis(), TimeZone.currentSystemDefault())
                val slots = plan.slots
                val byId = alarms.associateBy { it.id }
                val fallbackTitle = getString(Res.string.sleep_ios_alarm_title)
                val body = getString(Res.string.sleep_ios_alarm_body)
                // An alarm that did not fit in the system's limit of pending notifications is not reported as set.
                var all = plan.leftOut.isEmpty()
                for (slot in slots) {
                    val title = PhoneAlarmPlanner.alarmTitle(byId[slot.alarmId], fallbackTitle)
                    if (!Notifications.add(slot, title, body, ALARM_SOUND)) all = false
                }
                all
            }
            done(ok)
        }
    }

    override fun cancelAll() {
        scope.launch { cancelAlarms() }
    }

    /** Removes every alarm notification that is waiting. */
    suspend fun cancelAlarms() {
        lock.withLock { removePending(PhoneAlarmPlanner.ID_PREFIX) }
    }

    private suspend fun removePending(prefix: String) = Notifications.removePending(prefix)

    private fun nowMillis(): Long = kotlin.time.Clock.System.now().toEpochMilliseconds()

    companion object {
        /** The 25-second chime in the app bundle (tools/ios-alarm-sound makes it). */
        const val ALARM_SOUND = "ruru-alarm.caf"
    }
}

/** The few UserNotifications calls both the alarm stand-in and the night reminders use. */
internal object Notifications {
    private val center get() = UNUserNotificationCenter.currentNotificationCenter()

    fun requestPermission(done: (Boolean) -> Unit) {
        center.requestAuthorizationWithOptions(UNAuthorizationOptionAlert or UNAuthorizationOptionSound) { granted, _ ->
            done(granted)
        }
    }

    /** Adds one notification for [slot]; false when the system refused it. */
    suspend fun add(slot: NotificationSlot, title: String, body: String, soundFile: String?): Boolean {
        val content = UNMutableNotificationContent()
        content.setTitle(title)
        content.setBody(body)
        content.setSound(if (soundFile != null) UNNotificationSound.soundNamed(soundFile) else UNNotificationSound.defaultSound)

        val parts = NSDateComponents()
        parts.setHour((slot.secondOfDay / 3600).toLong())
        parts.setMinute(((slot.secondOfDay % 3600) / 60).toLong())
        parts.setSecond((slot.secondOfDay % 60).toLong())
        slot.isoDay?.let { parts.setWeekday(weekdayOf(it).toLong()) }
        slot.date?.let {
            parts.setYear(it.year.toLong())
            parts.setMonth(it.month.number.toLong())
            parts.setDay(it.day.toLong())
        }
        val trigger = UNCalendarNotificationTrigger.triggerWithDateMatchingComponents(parts, repeats = slot.isoDay != null)
        val request = UNNotificationRequest.requestWithIdentifier(slot.id, content, trigger)
        return suspendCancellableCoroutine { cont ->
            center.addNotificationRequest(request) { error -> if (cont.isActive) cont.resume(error == null) }
        }
    }

    /** Removes every waiting notification whose identifier starts with [prefix]. */
    suspend fun removePending(prefix: String) {
        val ids = suspendCancellableCoroutine<List<String>> { cont ->
            center.getPendingNotificationRequestsWithCompletionHandler { requests ->
                val found = requests.orEmpty().mapNotNull { (it as? UNNotificationRequest)?.identifier }
                if (cont.isActive) cont.resume(found)
            }
        }
        val mine = ids.filter { it.startsWith(prefix) }
        if (mine.isNotEmpty()) center.removePendingNotificationRequestsWithIdentifiers(mine)
    }

    /** ISO weekday (Monday = 1 .. Sunday = 7) to the calendar's weekday (Sunday = 1 .. Saturday = 7). */
    fun weekdayOf(iso: Int): Int = iso % 7 + 1
}
