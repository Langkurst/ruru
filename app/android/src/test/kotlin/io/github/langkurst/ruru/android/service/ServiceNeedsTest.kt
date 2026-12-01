package io.github.langkurst.ruru.android.service

import io.github.langkurst.ruru.app.AppState
import io.github.langkurst.ruru.app.Phase
import kotlin.test.Test
import kotlin.test.assertEquals

/** When the foreground service is wanted, and what its notification says. */
class ServiceNeedsTest {
    private val needs = ServiceNeeds()

    @Test
    fun `the service is wanted while any feature needs it`() {
        assertEquals(emptySet(), needs.needs.value)
        needs.set(ServiceNeed.Eq, true)
        needs.set(ServiceNeed.NightSchedule, true)
        needs.set(ServiceNeed.Eq, false)
        assertEquals(setOf(ServiceNeed.NightSchedule), needs.needs.value)
        needs.set(ServiceNeed.NightSchedule, false)
        assertEquals(emptySet(), needs.needs.value)
    }

    @Test
    fun `Stop tells every feature to let go and clears the list, even if one handler fails`() {
        val told = ArrayList<String>()
        needs.onStopRequested { told += "eq" }
        needs.onStopRequested { error("broken") }
        needs.onStopRequested { told += "night" }
        needs.set(ServiceNeed.Eq, true)
        needs.requestStop()
        assertEquals(listOf("eq", "night"), told)
        assertEquals(emptySet(), needs.needs.value)
    }

    @Test
    fun `Stop sticks while the feature keeps asking, and the next night is not held back`() {
        needs.set(ServiceNeed.NightSchedule, true)
        needs.requestStop()
        assertEquals(emptySet(), needs.needs.value)
        // The night driver looks again half a minute later and still sees a step due.
        needs.set(ServiceNeed.NightSchedule, true)
        assertEquals(emptySet(), needs.needs.value, "Stop must not be undone by the next look")
        // The step is over: the driver says it no longer needs the service, which lets go of the Stop.
        needs.set(ServiceNeed.NightSchedule, false)
        needs.set(ServiceNeed.NightSchedule, true)
        assertEquals(setOf(ServiceNeed.NightSchedule), needs.needs.value)
    }

    @Test
    fun `Stop on one need leaves another that was not running free to start`() {
        needs.set(ServiceNeed.Eq, true)
        needs.requestStop()
        needs.set(ServiceNeed.NightSchedule, true)
        assertEquals(setOf(ServiceNeed.NightSchedule), needs.needs.value)
    }

    @Test
    fun `the notification names the headphones only while they are connected`() {
        assertEquals(NotificationLine.Connected("Quiet Pair"), NotificationLine.of(Phase.Connected, "Quiet Pair"))
        assertEquals(NotificationLine.Waiting, NotificationLine.of(Phase.Connected, null))
        assertEquals(NotificationLine.Waiting, NotificationLine.of(Phase.Connected, "  "))
        assertEquals(NotificationLine.Waiting, NotificationLine.of(Phase.Starting, "Quiet Pair"))
        assertEquals(NotificationLine.Waiting, NotificationLine.of(AppState()))
    }
}
