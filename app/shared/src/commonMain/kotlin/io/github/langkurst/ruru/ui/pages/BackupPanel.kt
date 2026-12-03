package io.github.langkurst.ruru.ui.pages

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.langkurst.ruru.app.settings.BackupModel
import io.github.langkurst.ruru.app.settings.BackupUi
import io.github.langkurst.ruru.ui.HintMaxWidth
import io.github.langkurst.ruru.ui.Panel
import io.github.langkurst.ruru.ui.PrimaryButton
import io.github.langkurst.ruru.ui.QuietButton
import io.github.langkurst.ruru.ui.Ruru
import io.github.langkurst.ruru.ui.Txt
import io.github.langkurst.ruru.ui.res.*
import org.jetbrains.compose.resources.stringResource

/** Saving and restoring settings. Null where the system has no file dialogs (an iPhone, for now), and the panel is left out. */
val LocalBackup = staticCompositionLocalOf<BackupModel?> { null }

/** Whether there is a backup to show: Settings is listed on a computer for it even when no headphones are connected. */
@Composable
internal fun hasBackup(): Boolean = LocalBackup.current != null

/** "Backup": two buttons, and under them the preview of a chosen file (with a yes and a no) or the answer to the last try. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BackupPanel() {
    val model = LocalBackup.current ?: return
    val ui by model.ui.collectAsState()
    val c = Ruru.colors
    val saveTitle = stringResource(Res.string.backup_save)
    val restoreTitle = stringResource(Res.string.backup_restore)
    Panel(stringResource(Res.string.panel_backup)) {
        Txt(stringResource(Res.string.backup_hint), Ruru.type.small, c.ink3, Modifier.widthIn(max = HintMaxWidth))
        Txt(stringResource(Res.string.backup_key_note), Ruru.type.small, c.ink3, Modifier.widthIn(max = HintMaxWidth).padding(top = 4.dp))
        Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when (val u = ui) {
                BackupUi.Idle -> Unit
                BackupUi.Saved -> Note(stringResource(Res.string.backup_saved))
                BackupUi.Empty -> Note(stringResource(Res.string.backup_empty))
                is BackupUi.Restored -> {
                    Note(stringResource(Res.string.backup_restored, u.count))
                    if (u.ownerKeyChanged) Note(stringResource(Res.string.backup_key_changed))
                }
                is BackupUi.Invalid -> {
                    Note(stringResource(Res.string.backup_invalid))
                    for (e in u.errors) Note(e)
                }
                is BackupUi.Preview -> {
                    Note(stringResource(Res.string.backup_preview, u.count))
                    if (u.ignored.isNotEmpty()) Note(stringResource(Res.string.backup_ignored, u.ignored.joinToString(", ")))
                }
            }
        }
        FlowRow(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (ui is BackupUi.Preview) {
                PrimaryButton(stringResource(Res.string.backup_apply), { model.confirm() })
                QuietButton(stringResource(Res.string.action_cancel), { model.dismiss() })
            } else {
                QuietButton(saveTitle, { model.save(saveTitle) })
                QuietButton(restoreTitle, { model.chooseRestore(restoreTitle) })
            }
        }
    }
}

@Composable
private fun Note(text: String) {
    Txt(text, Ruru.type.body, Ruru.colors.ink, Modifier.widthIn(max = HintMaxWidth))
}
