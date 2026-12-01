package io.github.langkurst.ruru.android.service

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.CopyOnWriteArrayList

/** Why Ruru needs to keep running in the background. */
enum class ServiceNeed {
    /** The Pro equaliser is on. */
    Eq,

    /** The night schedule has a step to run (the night schedule and alarm builders set this). */
    NightSchedule,
}

/**
 * The list of reasons [RuruService] should run. The service is started while the list has any reason and
 * stopped when it is empty, so a feature only says "I need it" and "I'm done":
 *
 *     serviceNeeds.set(ServiceNeed.NightSchedule, true)   // a night step is coming
 *     serviceNeeds.onStopRequested { nightSchedule.pause() }   // the person pressed Stop in the notification
 *
 * Pure, so the rules are tested without Android.
 */
class ServiceNeeds {
    private val current = MutableStateFlow<Set<ServiceNeed>>(emptySet())
    val needs: StateFlow<Set<ServiceNeed>> = current

    private val handlers = CopyOnWriteArrayList<() -> Unit>()

    /** Needs the person stopped from the notification. They stay off while their feature still asks (the night driver asks every half minute) and are let go once it stops asking. */
    private val stopped = MutableStateFlow<Set<ServiceNeed>>(emptySet())

    fun set(need: ServiceNeed, on: Boolean) {
        if (!on) {
            stopped.update { it - need }
            current.update { it - need }
        } else if (need !in stopped.value) {
            current.update { it + need }
        }
    }

    /** Called when the person presses Stop in the notification, before the needs are cleared: each feature switches itself off. */
    fun onStopRequested(handler: () -> Unit) {
        handlers += handler
    }

    /**
     * Stop pressed: every feature is told, then nothing is needed any more. It sticks: a feature that goes on asking
     * for the service (the night schedule's step is still due) is ignored until it first stops asking, which is when
     * that step is over, so the next night or the next start of Ruru runs as usual.
     */
    fun requestStop() {
        for (handler in handlers) runCatching { handler() }
        stopped.update { it + current.value }
        current.value = emptySet()
    }
}
