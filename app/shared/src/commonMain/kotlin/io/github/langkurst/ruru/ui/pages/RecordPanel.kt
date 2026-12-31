package io.github.langkurst.ruru.ui.pages

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import io.github.langkurst.ruru.app.AppState
import io.github.langkurst.ruru.app.Feature
import io.github.langkurst.ruru.app.record.FirmwareChange
import io.github.langkurst.ruru.app.record.PairRecord
import io.github.langkurst.ruru.app.record.PairRecords
import io.github.langkurst.ruru.ui.Panel
import io.github.langkurst.ruru.ui.Ruru
import io.github.langkurst.ruru.ui.SettingRow
import io.github.langkurst.ruru.ui.Toggle
import io.github.langkurst.ruru.ui.Txt
import io.github.langkurst.ruru.ui.featureWord
import io.github.langkurst.ruru.ui.res.*
import org.jetbrains.compose.resources.stringResource

/** The records this computer keeps, or null where Ruru doesn't keep any (phones, for now). */
val LocalPairRecords = staticCompositionLocalOf<PairRecords?> { null }

/** Whether there is anything to show about the pair in [state]. */
@Composable
internal fun hasRecord(state: AppState): Boolean = LocalPairRecords.current?.keyOf(state) != null

/** What Ruru has noted about the connected pair: how long its battery lasts and what the last firmware update changed. Off until it is turned on. */
@Composable
internal fun RecordPanel(state: AppState, modifier: Modifier = Modifier) {
    val records = LocalPairRecords.current ?: return
    val key = records.keyOf(state) ?: return
    val on by records.on.collectAsState()
    val all by records.records.collectAsState()
    Panel(stringResource(Res.string.record_title), modifier) {
        if (on) RecordRows(all[key])
        val label = stringResource(Res.string.record_keep)
        SettingRow(label, stringResource(Res.string.record_keep_hint)) { Toggle(on, records::turn, label) }
    }
}

@Composable
private fun RecordRows(record: PairRecord?) {
    val hours = record?.hours
    val measured = if (hours == null) stringResource(Res.string.record_battery_wait_hint) else stringResource(Res.string.record_battery_hint, record.watchedHours)
    val earlier = record?.earlier?.let { (version, before) -> " " + stringResource(Res.string.record_battery_earlier, plain(version), before) }.orEmpty()
    SettingRow(stringResource(Res.string.record_battery), measured + earlier) {
        Txt(if (hours == null) stringResource(Res.string.record_battery_wait) else stringResource(Res.string.record_battery_hours, hours), Ruru.type.body, Ruru.colors.ink)
    }
    record?.changes?.lastOrNull()?.let { ChangeRow(it) }
}

@Composable
private fun ChangeRow(change: FirmwareChange) {
    val lines = buildList {
        if (change.lost.isNotEmpty()) add(stringResource(Res.string.record_changed_lost, names(change.lost)))
        if (change.gained.isNotEmpty()) add(stringResource(Res.string.record_changed_gained, names(change.gained)))
        if (change.changed.isNotEmpty()) add(stringResource(Res.string.record_changed_set, names(change.changed)))
        if (isEmpty()) add(stringResource(Res.string.record_changed_none))
        add(stringResource(Res.string.record_update_day, change.day))
    }
    SettingRow(stringResource(Res.string.record_update, plain(change.from), plain(change.to)), lines.joinToString(" ")) {}
}

@Composable
private fun names(features: Set<Feature>): String = features.sorted().map { stringResource(featureWord(it)) }.joinToString(", ")

/** A firmware version without the build code some makers put after it. */
private fun plain(version: String) = version.substringBefore('+')
