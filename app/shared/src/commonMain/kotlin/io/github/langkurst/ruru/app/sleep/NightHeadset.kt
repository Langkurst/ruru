package io.github.langkurst.ruru.app.sleep

import io.github.langkurst.ruru.app.HeadsetController
import io.github.langkurst.ruru.app.settings.SettingsStore
import io.github.langkurst.ruru.sleep.EndActionRules
import io.github.langkurst.ruru.sleep.HeadsetCommandRunner
import io.github.langkurst.ruru.sleep.RestoreRecord
import io.github.langkurst.ruru.sleep.SleepAlarm
import io.github.langkurst.ruru.sleep.SleepEndAction
import io.github.langkurst.ruru.sleep.SleepHeadsetActions
import io.github.langkurst.ruru.sleep.SleepNote
import io.github.langkurst.ruru.sleep.SleepPlan
import io.github.langkurst.ruru.sleep.SleepPlanner
import io.github.langkurst.ruru.sleep.SleepStorage
import io.github.langkurst.ruru.sleep.StepNote
import io.github.langkurst.ruru.vendors.HeadsetCommand
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.datetime.TimeZone

/**
 * The headset's half of a night, the same on Android and the iPhone: the changes at the start (touch lock and
 * prompts off, noise cancelling off), the end action, and putting the settings back, with tonight's log in [notes].
 * What a night changed is kept in the settings store ([SleepStorage.SLEEP_RESTORE_KEY]) so it is put back even
 * after Ruru was closed. Neither phone can disconnect a Bluetooth audio device from an app, so there is no link.
 */
class NightHeadset(
    private val settings: SettingsStore,
    private val controller: () -> HeadsetController,
    private val clock: () -> Long,
    private val zone: () -> TimeZone,
) {
    private val notesFlow = MutableStateFlow<List<SleepNote>>(emptyList())
    val notes: StateFlow<List<SleepNote>> = notesFlow.asStateFlow()

    /** The saved alarms, read from the store each time so a change made anywhere is seen. */
    private fun alarms(): List<SleepAlarm> = SleepStorage.decodeAlarms(settings.getString(SleepStorage.SLEEP_ALARMS_KEY))

    fun clearNotes() {
        notesFlow.value = emptyList()
    }

    private fun note(n: StepNote) {
        notesFlow.update { it + SleepNote(clock(), n.code, n.isProblem, n.detail) }
    }

    private fun actions() = SleepHeadsetActions(
        HeadsetCommandRunner { command: HeadsetCommand ->
            // The controller says false when the headphones refused; the night turns that into a note.
            if (!controller().send(command)) throw IllegalStateException("The headphones did not take ${command::class.simpleName}")
        },
        link = null,
    )

    private fun record(): RestoreRecord = SleepStorage.decodeRestore(settings.getString(SleepStorage.SLEEP_RESTORE_KEY))

    private fun save(record: RestoreRecord) {
        if (record.isEmpty) settings.remove(SleepStorage.SLEEP_RESTORE_KEY)
        else settings.putString(SleepStorage.SLEEP_RESTORE_KEY, SleepStorage.encodeRestore(record))
    }

    /** The start of a night: touch lock and prompts off, noise cancelling off when the plan says "at the start". */
    suspend fun begin(plan: SleepPlan) {
        val a = actions()
        val notes = mutableListOf<StepNote>()
        val s = controller().state.value.headset
        var r = startRecord(s.connection.deviceAddress)
        if (plan.nightExtras.isNotEmpty()) r = a.applyNightExtras(plan, s, r, notes)
        if (plan.noiseOffAfterMinutes == 0) r = a.noiseOff(controller().state.value.headset, r, notes)
        save(r)
        notes.forEach(::note)
    }

    /**
     * Tonight's record starts from one still waiting to be put back (last night's end action sent the headphones
     * away and they have not connected since), so its "before" values are kept: starting empty would delete it,
     * and the listening mode and touch controls would never come back. A record for other headphones is replaced,
     * since its values can't be put back on these.
     */
    private fun startRecord(address: String?): RestoreRecord {
        val pending = record()
        val same = pending.address == null || address == null || pending.address.equals(address, ignoreCase = true)
        return if (!pending.isEmpty && same) pending.copy(address = pending.address ?: address)
        else RestoreRecord(address = address)
    }

    /** The plan's noise-cancelling moment has come. */
    suspend fun noiseOffNow() {
        val notes = mutableListOf<StepNote>()
        save(actions().noiseOff(controller().state.value.headset, record(), notes))
        notes.forEach(::note)
    }

    /**
     * The end of a night: the end action (unless the person stopped it themselves), then the settings put back.
     * When the headphones were sent away, putting back waits until they connect again ([restoreWhenReady]).
     */
    suspend fun end(plan: SleepPlan, byPerson: Boolean) {
        val a = actions()
        val notes = mutableListOf<StepNote>()
        var away = false
        if (!byPerson) {
            val next = SleepPlanner.nextAlarm(alarms(), clock(), zone())?.first
            val end = EndActionRules.resolve(plan, next, canReconnect = false)
            if (end.action != SleepEndAction.STOP_SOUNDS) away = a.endAction(end.action, controller().state.value.headset, notes)
        }
        var r = record()
        if (!away) r = a.restore(r, controller().state.value.headset, notes)
        save(r.copy(due = r.headsetPart))
        notes.forEach(::note)
    }

    /**
     * Called whenever the headphones report: puts back what a night changed, once they are connected and read.
     * [nightRunning] is true while a night is on, when nothing is put back yet.
     */
    suspend fun restoreWhenReady(nightRunning: Boolean) {
        if (nightRunning) return
        val r = record()
        if (!r.headsetPart || !r.due) return
        val a = actions()
        if (!a.readyToRestore(r, controller().state.value.headset)) return
        val notes = mutableListOf<StepNote>()
        save(a.restore(r, controller().state.value.headset, notes))
        notes.forEach(::note)
    }
}
