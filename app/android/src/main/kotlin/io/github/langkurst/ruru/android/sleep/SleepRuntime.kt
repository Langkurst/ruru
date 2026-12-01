package io.github.langkurst.ruru.android.sleep

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import io.github.langkurst.ruru.app.AppModel
import io.github.langkurst.ruru.app.settings.SettingsStore
import io.github.langkurst.ruru.app.sleep.NightHeadset
import io.github.langkurst.ruru.app.sleep.SleepEngine
import io.github.langkurst.ruru.sleep.SleepAlarm
import io.github.langkurst.ruru.sleep.SleepNote
import io.github.langkurst.ruru.sleep.SleepPlan
import io.github.langkurst.ruru.sleep.SleepSessionState
import io.github.langkurst.ruru.sleep.SleepStorage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.datetime.TimeZone

/**
 * What the Sleep tab, the service and the receivers share inside Ruru's process: the machine, tonight's log,
 * the recorded sounds, the alarm setter and the headset's night steps. Built once by the application.
 */
class SleepRuntime(
    private val context: Context,
    private val settings: SettingsStore,
    private val model: () -> AppModel,
    val clock: () -> Long = { System.currentTimeMillis() },
) {
    val machine = SleepMachine(clock)
    val recordings = AndroidRecordings().also { it.install() }
    val armer = AlarmArmer(context, settings)

    private val headset = NightHeadset(settings, { model().controller.value }, clock, ::zone)

    val notes: StateFlow<List<SleepNote>> = headset.notes

    /** The saved alarms, read from the store each time so a change made anywhere is seen. */
    fun alarms(): List<SleepAlarm> = SleepStorage.decodeAlarms(settings.getString(SleepStorage.SLEEP_ALARMS_KEY))

    fun plan(): SleepPlan = SleepStorage.decodePlan(settings.getString(SleepStorage.SLEEP_PLAN_KEY))

    fun zone(): TimeZone = TimeZone.currentSystemDefault()

    /** Sets the wake-up alarms again from the saved ones (after an edit, a restart, a time change). */
    fun rearmWake() {
        armer.sync(setOf(ArmKind.WAKE), AlarmArming.wake(alarms(), clock(), emptyMap(), zone()))
    }

    fun clearNotes() = headset.clearNotes()

    // The headset's half of the night is shared with the iPhone (NightHeadset).

    suspend fun beginHeadset(plan: SleepPlan) = headset.begin(plan)

    suspend fun noiseOffNow() = headset.noiseOffNow()

    suspend fun endHeadset(plan: SleepPlan, byPerson: Boolean) = headset.end(plan, byPerson)

    /** Called whenever the headphones report: puts back what a night changed, once they are connected and read. */
    suspend fun restoreWhenReady() = headset.restoreWhenReady(machine.state.value is SleepSessionState.Running)
}

/** The Sleep tab's [SleepEngine] on Android: every verb is an intent to [SleepService]; the state is the machine's. */
class AndroidSleepEngine(private val context: Context, private val runtime: SleepRuntime) : SleepEngine {
    override val session: StateFlow<SleepSessionState> = runtime.machine.state
    override val notes: StateFlow<List<SleepNote>> = runtime.notes

    // Wake-up alarms are clock alarms, which Android allows without any permission, so they are always allowed.
    override val alarmsAllowed: StateFlow<Boolean> = MutableStateFlow(true).asStateFlow()

    override fun start(plan: SleepPlan) = SleepService.send(context, SleepService.ACTION_START)
    override fun stop() = SleepService.send(context, SleepService.ACTION_STOP)
    override fun extend(minutes: Int) = SleepService.send(context, SleepService.ACTION_EXTEND) { putExtra(SleepService.EXTRA_MINUTES, minutes) }
    override fun stopAlarm() = SleepService.send(context, SleepService.ACTION_STOP_ALARM)
    override fun snoozeAlarm() = SleepService.send(context, SleepService.ACTION_SNOOZE)
    override fun alarmsChanged(alarms: List<SleepAlarm>) = runtime.rearmWake()

    // The alarm screen opens over a locked phone through a full-screen notification: it needs notifications on, and on Android 14 and newer the "full-screen alerts" switch.
    private val screenBlocked = MutableStateFlow(false)
    override val alarmScreenBlocked: StateFlow<Boolean> = screenBlocked.asStateFlow()

    /** Looks again (the person may have changed the setting in Android's page); called when the app comes to the front. */
    fun refreshAlarmScreenAccess() {
        val manager = context.getSystemService(NotificationManager::class.java)
        val fullScreen = Build.VERSION.SDK_INT < 34 || runCatching { manager.canUseFullScreenIntent() }.getOrDefault(true)
        screenBlocked.value = AlarmScreenAccess.blocked(notificationsOn = manager.areNotificationsEnabled(), fullScreenAllowed = fullScreen)
    }

    override fun openAlarmScreenAccess() {
        val manager = context.getSystemService(NotificationManager::class.java)
        val intent = if (!manager.areNotificationsEnabled() || Build.VERSION.SDK_INT < 34) {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        } else {
            Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:" + context.packageName))
        }
        runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    override fun openAlarmAccess() {
        runCatching {
            context.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:" + context.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}

/** When the alarm screen cannot open over a locked phone. Pure, so the rule is tested. */
object AlarmScreenAccess {
    fun blocked(notificationsOn: Boolean, fullScreenAllowed: Boolean): Boolean = !notificationsOn || !fullScreenAllowed
}
