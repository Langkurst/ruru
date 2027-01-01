package io.github.langkurst.ruru.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.langkurst.ruru.app.AppState
import io.github.langkurst.ruru.app.HeadphoneNaming
import io.github.langkurst.ruru.app.Phase
import io.github.langkurst.ruru.ui.pages.LocalOpenLibrary
import io.github.langkurst.ruru.ui.pages.LocalSystemKind
import io.github.langkurst.ruru.ui.pages.SystemKind
import io.github.langkurst.ruru.ui.res.*
import org.jetbrains.compose.resources.stringResource

/**
 * The three usual reasons Ruru can't see the headphones, as flat rows (docs/DESIGN.md, "Status glyphs and rows").
 * Ruru can't tell whether another app is holding the headphones, so that row is advice and never ticks.
 * The paired row ticks only when the system lists a paired headset Ruru knows; the last row waits (spinner) only then.
 */
@Composable
internal fun FirstRunChecklist(state: AppState, modifier: Modifier = Modifier) {
    val c = Ruru.colors
    val phone = state.platformName == "Android" || state.platformName == "iPhone"
    val paired = (state.phase as? Phase.NoHeadset)?.pairedName
    Column(modifier.fillMaxWidth()) {
        GroupLabel(stringResource(Res.string.firstrun_group))
        Spacer(Modifier.height(6.dp))
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.lineSoft))
        CheckRow(Glyph.Idle, stringResource(Res.string.firstrun_app_title), stringResource(Res.string.firstrun_app_hint))
        CheckRow(
            if (paired != null) Glyph.Done else Glyph.Idle,
            stringResource(Res.string.firstrun_paired_title),
            if (paired != null) stringResource(Res.string.firstrun_paired_found, HeadphoneNaming.sentenceName(paired))
            else stringResource(if (phone) Res.string.firstrun_paired_hint_phone else Res.string.firstrun_paired_hint_computer),
        )
        CheckRow(
            if (paired != null) Glyph.Pending else Glyph.Idle,
            stringResource(Res.string.firstrun_awake_title),
            stringResource(if (phone) Res.string.firstrun_awake_hint_phone else Res.string.firstrun_awake_hint_computer),
        )
    }
}

@Composable
private fun CheckRow(glyph: Glyph, title: String, hint: String) {
    val c = Ruru.colors
    Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatusGlyph(glyph, Modifier.padding(top = 3.dp))
            Column(Modifier.weight(1f)) {
                Txt(title, Ruru.type.bodyMedium, c.ink)
                Txt(hint, Ruru.type.small, c.ink3)
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.lineSoft))
    }
}

/**
 * For everyone whose headphones Ruru can't control, wired ones too: the Library's sounds still work with them. Shown where the
 * equaliser is this computer's or phone's own and needs no headphones from Ruru first (Windows and Android), while nothing is connected.
 */
@Composable
internal fun OtherHeadphones(state: AppState, modifier: Modifier = Modifier) {
    val openLibrary = LocalOpenLibrary.current ?: return
    if (!showsOtherHeadphones(state, LocalSystemKind.current)) return
    val c = Ruru.colors
    Column(modifier.fillMaxWidth()) {
        Txt(stringResource(Res.string.firstrun_any_title), Ruru.type.bodyMedium, c.ink, Modifier.semantics { heading() })
        Spacer(Modifier.height(2.dp))
        Txt(stringResource(Res.string.firstrun_any_body), Ruru.type.small, c.ink3)
        Spacer(Modifier.height(10.dp))
        QuietButton(stringResource(Res.string.firstrun_any_open), openLibrary)
    }
}

internal fun showsOtherHeadphones(state: AppState, system: SystemKind): Boolean =
    (system == SystemKind.Windows || system == SystemKind.Android) &&
        (state.phase is Phase.NoHeadset || state.phase is Phase.Failed || state.phase is Phase.Unsupported)

/** True when the no-headphones page should show the checklist: nothing found yet, on a system that lists paired devices. */
internal fun showsFirstRunChecklist(state: AppState): Boolean {
    val p = state.phase
    return p is Phase.NoHeadset && p.blocked == null && state.platformName != "iPhone"
}
