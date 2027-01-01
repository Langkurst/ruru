package io.github.langkurst.ruru.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import io.github.langkurst.ruru.app.AppState
import io.github.langkurst.ruru.app.Feature
import io.github.langkurst.ruru.app.HeadphoneNames
import io.github.langkurst.ruru.app.Missing
import io.github.langkurst.ruru.app.Phase
import io.github.langkurst.ruru.app.SupportSummary
import io.github.langkurst.ruru.app.supportNoteKey
import io.github.langkurst.ruru.link.Words
import io.github.langkurst.ruru.app.Why
import io.github.langkurst.ruru.core.SupportTier
import io.github.langkurst.ruru.ui.pages.LocalSystemKind
import io.github.langkurst.ruru.ui.res.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** Where the names the person gave their headsets are kept. Tests and snapshots can provide their own. */
internal val LocalHeadphoneNames = staticCompositionLocalOf { HeadphoneNames.shared }

/**
 * What to call the headphones on screen: the naming rule ([io.github.langkurst.ruru.app.HeadphoneNaming]) with the
 * person's own name first, or "Ruru" while no headphones are known yet. Redraws when a name is set.
 */
@Composable
internal fun headphoneName(state: AppState): String {
    val names = LocalHeadphoneNames.current
    names.changes.collectAsState().value
    val known = state.headset.info != null || state.headset.connection.deviceName != null || state.phase is Phase.Connecting
    return if (known) names.displayName(state) else "Ruru"
}

/**
 * The headphones' short name for the sidebar ("Bose QC Ultra"): [io.github.langkurst.ruru.app.HeadphoneNaming.short] of the automatic name.
 * A name the person gave the headphones in Ruru is shown as they typed it. The full name stays in Settings and in the accessible name.
 */
@Composable
internal fun headphoneShortName(state: AppState): String {
    val names = LocalHeadphoneNames.current
    val full = headphoneName(state)
    return if (names.renameOf(names.keyOf(state)) != null) full else io.github.langkurst.ruru.app.HeadphoneNaming.short(full)
}

/** What the connected headphones are called, with a way to rename them in Ruru. */
@Composable
internal fun NamePanel(state: AppState, modifier: Modifier = Modifier) {
    if (state.phase != Phase.Connected) return
    val c = Ruru.colors
    val names = LocalHeadphoneNames.current
    names.changes.collectAsState().value
    val key = names.keyOf(state)
    val renamed = names.renameOf(key)
    var editing by remember { mutableStateOf(false) }
    Panel(null, modifier) {
        if (editing && key != null) {
            NameField(
                initial = renamed ?: names.displayName(state),
                onSave = { names.rename(key, it); editing = false },
                onCancel = { editing = false },
            )
            if (renamed != null) {
                Spacer(Modifier.height(4.dp))
                QuietButton(stringResource(Res.string.compat_use_usual), { names.rename(key, null); editing = false })
            }
        } else {
            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Txt(names.displayName(state), Ruru.type.bodyMedium, c.ink, Modifier.weight(1f).padding(end = 8.dp), maxLines = 2)
                if (key != null) QuietButton(stringResource(Res.string.compat_rename), { editing = true }, small = true)
            }
        }
    }
}

/**
 * "About these headphones", on About and the phone's More tab: the model, the firmware and the support tier, what works on the connected
 * headphones, and what a maker or model is known to have that these headphones don't, greyed out with a one-line reason. It reads
 * [SupportSummary], so every system draws the same facts.
 */
@Composable
internal fun AboutHeadphonesPanel(state: AppState, modifier: Modifier = Modifier) {
    if (state.phase != Phase.Connected) return
    val c = Ruru.colors
    val h = state.headset
    val platform = LocalSystemKind.current.platformName.ifEmpty { state.platformName }
    val summary = SupportSummary.of(state, platform)
    Panel(stringResource(Res.string.panel_about), modifier) {
        summary.model?.let { InfoLine(stringResource(Res.string.about_model), it) }
        // Firmware reads like "1.6.7+g6ebabd2"; the part after + is a build tag, kept for the report.
        h.info?.firmwareVersion?.substringBefore('+')?.takeIf { it.isNotBlank() }?.let { InfoLine(stringResource(Res.string.about_firmware), it) }
        summary.tier?.let { InfoLine(stringResource(Res.string.compat_support), stringResource(tierWord(it))) }
        if (summary.works.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Txt(stringResource(Res.string.compat_works), Ruru.type.small, c.ink3)
            Spacer(Modifier.height(2.dp))
            val separator = stringResource(Res.string.list_separator)
            Txt(summary.works.map { stringResource(featureWord(it)) }.joinToString(separator), Ruru.type.body, c.ink, Modifier.widthIn(max = HintMaxWidth))
        }
        if (summary.missing.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Txt(stringResource(Res.string.compat_missing), Ruru.type.small, c.ink3)
            Spacer(Modifier.height(2.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                summary.missing.forEach { MissingRow(it) }
            }
        }
        // "Tested" means the code has run on this model's real hardware; "verified" only that its
        // layout matches captures, which is not the same promise.
        h.capabilities.supportNote?.let {
            Spacer(Modifier.height(10.dp))
            Txt(supportNoteKey(it)?.let { key -> Words(key).text() } ?: it, Ruru.type.small, c.ink3, Modifier.widthIn(max = HintMaxWidth))
        }
        if (!h.capabilities.tested) {
            Spacer(Modifier.height(10.dp))
            Txt(stringResource(Res.string.about_untested), Ruru.type.small, c.ink3, Modifier.widthIn(max = HintMaxWidth))
        }
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    val c = Ruru.colors
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Txt(label, Ruru.type.body, c.ink2, Modifier.weight(1f).padding(end = 8.dp))
        Txt(value, Ruru.type.body, c.ink, Modifier.weight(2f), maxLines = 2, align = androidx.compose.ui.text.style.TextAlign.End)
    }
}

/** A setting these headphones don't have: its name and, under it, why, both dimmed. */
@Composable
private fun MissingRow(m: Missing) {
    val c = Ruru.colors
    val title = m.feature?.let { stringResource(featureWord(it)) } ?: m.title.orEmpty()
    val reason = m.reason?.let { it } ?: stringResource(whyWord(m.why))
    Column(Modifier.fillMaxWidth().semantics { contentDescription = "$title. $reason" }) {
        Txt(title, Ruru.type.body, c.ink3, maxLines = 2)
        Txt(reason, Ruru.type.small, c.ink4, Modifier.widthIn(max = HintMaxWidth))
    }
}

private fun tierWord(tier: SupportTier): StringResource = when (tier) {
    SupportTier.TESTED -> Res.string.support_chip_tested
    SupportTier.EXPERIMENTAL -> Res.string.support_chip_experimental
    SupportTier.BATTERY_ONLY -> Res.string.support_chip_battery
    SupportTier.ANY_HEADSET -> Res.string.compat_tier_any
}

internal fun featureWord(f: Feature): StringResource = when (f) {
    Feature.BATTERY -> Res.string.compat_feature_battery
    Feature.MODES -> Res.string.panel_modes
    Feature.NOISE -> Res.string.compat_feature_noise
    Feature.WIND_BLOCK -> Res.string.noise_wind_block
    Feature.IMMERSIVE -> Res.string.noise_immersive
    Feature.EQUALISER -> Res.string.panel_equaliser
    Feature.TOUCH -> Res.string.setting_touch_controls
    Feature.SHORTCUT -> Res.string.panel_shortcut
    Feature.MULTIPOINT -> Res.string.setting_multipoint
    Feature.SELF_VOICE -> Res.string.setting_self_voice
    Feature.AUTO_OFF -> Res.string.setting_auto_off
    Feature.AUTO_PLAY -> Res.string.setting_auto_play_pause
    Feature.AUTO_ANSWER -> Res.string.setting_auto_answer
    Feature.VOICE_PROMPTS -> Res.string.setting_voice_prompts
    Feature.PLAYBACK -> Res.string.compat_feature_playback
    Feature.DEVICES -> Res.string.page_devices
    Feature.MAKER_SETTINGS -> Res.string.compat_feature_maker
    Feature.SETTINGS -> Res.string.compat_feature_settings
}

internal fun whyWord(w: Why): StringResource = when (w) {
    Why.NOT_REPORTED -> Res.string.compat_why_not_reported
    Why.NO_MODES -> Res.string.compat_why_no_modes
    Why.NO_CANCELLING -> Res.string.compat_why_no_cancelling
    Why.NO_WIND_BLOCK -> Res.string.compat_why_no_wind
    Why.NO_IMMERSIVE -> Res.string.compat_why_no_immersive
    Why.BATTERY_ONLY -> Res.string.compat_why_battery_only
    Why.NO_LINK -> Res.string.compat_why_no_link
    Why.TURNED_OFF -> Res.string.compat_why_turned_off
}

private val FieldShape = Shapes.Row

/** A one-line name box; Enter saves, Escape cancels. */
@Composable
private fun NameField(initial: String, onSave: (String) -> Unit, onCancel: () -> Unit) {
    val c = Ruru.colors
    var name by remember { mutableStateOf(initial) }
    val focus = remember { FocusRequester() }
    val label = stringResource(Res.string.compat_rename_label)
    fun save() { if (name.isNotBlank()) onSave(name.trim()) }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        BasicTextField(
            value = name,
            onValueChange = { if (it.length <= io.github.langkurst.ruru.app.HeadphoneNaming.MAX_RENAME) name = it },
            singleLine = true,
            textStyle = Ruru.type.body.copy(color = c.ink),
            cursorBrush = SolidColor(c.ink),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { save() }),
            modifier = Modifier
                .widthIn(max = 360.dp)
                .fillMaxWidth()
                .focusRequester(focus)
                .onPreviewKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (e.key) {
                        Key.Enter, Key.NumPadEnter -> { save(); true }
                        Key.Escape -> { onCancel(); true }
                        else -> false
                    }
                }
                .semantics { contentDescription = label },
            decorationBox = { field ->
                Box(Modifier.fillMaxWidth().clip(FieldShape).background(c.night).border(1.dp, c.line, FieldShape).padding(horizontal = 12.dp, vertical = 9.dp)) {
                    if (name.isEmpty()) Txt(stringResource(Res.string.compat_rename_placeholder), Ruru.type.body, c.ink3)
                    field()
                }
            },
        )
        ButtonRow {
            QuietButton(stringResource(Res.string.action_save), { save() }, enabled = name.isNotBlank())
            QuietButton(stringResource(Res.string.action_cancel), onCancel)
        }
    }
}
