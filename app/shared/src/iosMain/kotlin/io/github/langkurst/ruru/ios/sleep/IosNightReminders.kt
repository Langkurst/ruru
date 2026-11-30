package io.github.langkurst.ruru.ios.sleep

import io.github.langkurst.ruru.sleep.AlarmTextKind
import io.github.langkurst.ruru.sleep.NightSchedule
import io.github.langkurst.ruru.sleep.PhoneAlarmPlanner
import io.github.langkurst.ruru.ui.res.Res
import io.github.langkurst.ruru.ui.res.sleep_ios_night_body_other
import io.github.langkurst.ruru.ui.res.sleep_ios_night_body_quiet
import io.github.langkurst.ruru.ui.res.sleep_ios_night_title
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString

/**
 * The night schedule on an iPhone. Ruru can only switch the headphones while it is running
 * (iOS gives a closed app no way to wake up and talk to Bluetooth at bedtime), so while it is
 * closed the schedule's bedtime is a weekly notification, "Tap to switch to Quiet". Tapping it
 * opens Ruru; connecting is the catch-up that applies the night mode (see NightScheduler).
 * While Ruru runs, the NightRunner does the switch itself.
 */
class IosNightReminders(
    private val scope: CoroutineScope,
    private val schedule: Flow<NightSchedule>,
) {
    private var job: Job? = null

    fun start() {
        if (job != null) return
        job = scope.launch {
            schedule.distinctUntilChanged().collect { apply(it) }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    private suspend fun apply(schedule: NightSchedule) {
        Notifications.removePending(PhoneAlarmPlanner.NIGHT_PREFIX)
        val slots = PhoneAlarmPlanner.nightReminders(schedule)
        if (slots.isEmpty()) return
        // Asking is harmless when the person already answered: the system doesn't ask twice.
        Notifications.requestPermission { }
        val title = getString(Res.string.sleep_ios_night_title)
        val body = when (PhoneAlarmPlanner.nightTextKind(schedule)) {
            AlarmTextKind.NIGHT_QUIET -> getString(Res.string.sleep_ios_night_body_quiet)
            else -> getString(Res.string.sleep_ios_night_body_other)
        }
        for (slot in slots) Notifications.add(slot, title, body, soundFile = null)
    }
}
