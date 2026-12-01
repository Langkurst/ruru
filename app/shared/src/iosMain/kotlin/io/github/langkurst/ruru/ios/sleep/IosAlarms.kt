package io.github.langkurst.ruru.ios.sleep

import io.github.langkurst.ruru.sleep.AlarmReliability
import io.github.langkurst.ruru.sleep.PhoneAlarmPlanner
import io.github.langkurst.ruru.sleep.SleepAlarm
import io.github.langkurst.ruru.sleep.SleepPlanner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import io.github.langkurst.ruru.ui.res.Res
import io.github.langkurst.ruru.ui.res.sleep_ios_alarm_title
import kotlinx.datetime.TimeZone
import org.jetbrains.compose.resources.getString

/**
 * One wake alarm as the iPhone's alarm schedulers take it. Kept to plain types so the Swift side
 * (the AlarmKit bridge in iosApp) can read it without the rest of the sleep module.
 *
 * [isoDays] are ISO weekdays (Monday = 1); empty rings once at [atMillis]. [title] is what the alarm
 * is called on screen: its own label, or the word for an alarm in the phone's language. [snoozeMinutes] is 0 for no snooze (AlarmKit's own alarm screen
 * does not use it yet).
 */
class IosAlarmRing(
    val id: String,
    val hour: Int,
    val minute: Int,
    val isoDays: List<Int>,
    val atMillis: Long,
    val title: String,
    val snoozeMinutes: Int,
)

/**
 * What the iPhone's alarm scheduling looks like from Kotlin. The Swift AlarmKit bridge
 * (iosApp/Ruru/AlarmKitScheduler.swift) implements it on iOS 26.1 and later and installs itself in
 * [IosSleepHooks]; on older systems the app uses [NotificationAlarmScheduler] instead.
 *
 * Callbacks may arrive on any thread.
 */
interface IosAlarmScheduler {
    /** True for the system's own alarm (AlarmKit): it rings through Silent mode and Focus. */
    fun ringsThroughSilent(): Boolean

    /** Asks for the permission this scheduler needs (once; the system remembers the answer). */
    fun requestPermission(done: (Boolean) -> Unit)

    /** Makes the system's alarms exactly [rings] (all earlier ones removed), then says whether it worked. */
    fun replaceAll(rings: List<IosAlarmRing>, done: (Boolean) -> Unit)

    fun cancelAll()
}

/** Where the Swift side plugs in. Set once at launch, before the first screen. */
object IosSleepHooks {
    var alarmScheduler: IosAlarmScheduler? = null
}

/**
 * The Sleep tab's way to set wake alarms on an iPhone: uses AlarmKit when the Swift bridge has
 * installed it, and the notification stand-in otherwise. A change of alarms (or of the system)
 * is always a full replace, so nothing stale is left behind.
 */
class IosSleepAlarms(
    private val scope: CoroutineScope,
    private val notifications: NotificationAlarmScheduler = NotificationAlarmScheduler(scope),
) {
    private val system: IosAlarmScheduler? get() = IosSleepHooks.alarmScheduler

    /** How firmly alarms ring on this iPhone; the Sleep tab says it in words. */
    val reliability: AlarmReliability
        get() = PhoneAlarmPlanner.reliability(system?.ringsThroughSilent() == true)

    fun requestPermission(done: (Boolean) -> Unit) = (system ?: notifications).requestPermission(done)

    /** Arms [alarms] (the enabled ones ring); each one's next ring is worked out from [nowMillis] in [zone]. */
    fun rearm(
        alarms: List<SleepAlarm>,
        nowMillis: Long,
        zone: TimeZone = TimeZone.currentSystemDefault(),
        done: (Boolean) -> Unit = {},
    ) {
        scope.launch {
            val fallback = getString(Res.string.sleep_ios_alarm_title)
            val rings = alarms.filter { it.enabled }.mapNotNull { alarm ->
                val next = SleepPlanner.nextRing(alarm, nowMillis, zone) ?: return@mapNotNull null
                IosAlarmRing(
                    id = alarm.id,
                    hour = alarm.hour,
                    minute = alarm.minute,
                    isoDays = alarm.days.filter { it in 1..7 }.sorted(),
                    atMillis = next,
                    title = PhoneAlarmPlanner.alarmTitle(alarm, fallback),
                    snoozeMinutes = alarm.snoozeMinutes ?: 0,
                )
            }
            val chosen = system
            if (chosen != null) {
                // The system's alarm rings; take any stand-in notifications away so it doesn't ring twice.
                notifications.cancelAlarms()
                chosen.replaceAll(rings, done)
            } else {
                notifications.replaceAll(rings, done)
            }
        }
    }

    fun cancelAll() {
        system?.cancelAll()
        scope.launch { notifications.cancelAlarms() }
    }
}
