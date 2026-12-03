package io.github.langkurst.ruru.app.settings

import io.github.langkurst.ruru.app.eq.EqFiles
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock

/** What the Backup panel shows. */
sealed interface BackupUi {
    data object Idle : BackupUi

    /** A backup was saved to the file the person chose. */
    data object Saved : BackupUi

    /** A valid file was chosen and waits for a yes: [count] settings would be put back; [ignored] are keys this version does not use. */
    class Preview(val count: Int, val ignored: List<String>, internal val text: String) : BackupUi

    /** The file is a Ruru backup but holds none of the settings this version keeps. */
    data object Empty : BackupUi

    /** The file cannot be restored; [errors] are the codec's words and nothing was changed. */
    class Invalid(val errors: List<String>) : BackupUi

    /** The settings were put back and the app shows them. */
    class Restored(val count: Int, val ownerKeyChanged: Boolean = false) : BackupUi
}

/**
 * Saving and restoring the person's settings from the Settings page (and the phone's More tab). The file
 * dialogs come from [files]; [reload] tells the parts that keep a copy of their settings (the equaliser, the
 * sleep tab) to read them again, so a restore shows at once with no restart. The night schedule already
 * watches the store. A file is checked whole before anything is written, and nothing is written until the
 * person says yes to the preview.
 */
class BackupModel(
    private val store: SettingsStore,
    private val files: EqFiles,
    private val scope: CoroutineScope,
    private val reload: () -> Unit,
    private val today: () -> String = ::todayText,
) {
    private val state = MutableStateFlow<BackupUi>(BackupUi.Idle)
    val ui: StateFlow<BackupUi> = state.asStateFlow()

    /** `ruru-backup-2026-12-01.json` for today. */
    fun suggestedName(): String = "ruru-backup-${today()}.json"

    /** Ask where to put the backup and write it. Cancelling the dialog changes nothing on screen. */
    fun save(title: String) {
        scope.launch {
            val text = Backup.export(store)
            // The dialogs say only whether the file was written, so a cancel and a failed write look the same: no message.
            state.value = if (files.saveText(title, suggestedName(), text)) BackupUi.Saved else BackupUi.Idle
        }
    }

    /** Ask for a file and show what restoring it would do. */
    fun chooseRestore(title: String) {
        scope.launch {
            val picked = files.pickText(title) ?: return@launch
            state.value = preview(picked.text)
        }
    }

    /** What a backup text would do, as the preview shows it. Nothing is written. */
    internal fun preview(text: String): BackupUi = when (val r = Backup.decode(text)) {
        is BackupImport.Invalid -> BackupUi.Invalid(r.errors)
        is BackupImport.Valid -> if (r.values.isEmpty()) BackupUi.Empty else BackupUi.Preview(r.values.size, r.ignored, text)
    }

    /** The person said yes to the preview: write the settings and have the app read them again. */
    fun confirm() {
        val p = state.value as? BackupUi.Preview ?: return
        state.value = when (val r = Backup.import(store, p.text)) {
            is BackupImport.Invalid -> BackupUi.Invalid(r.errors)
            is BackupImport.Valid -> {
                reload()
                BackupUi.Restored(r.values.size, r.ownerKeyChanged)
            }
        }
    }

    /** Close the preview or the message; nothing is changed. */
    fun dismiss() {
        state.value = BackupUi.Idle
    }
}

internal fun todayText(): String = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()).date.toString()
