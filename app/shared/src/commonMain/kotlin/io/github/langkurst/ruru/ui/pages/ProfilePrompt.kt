package io.github.langkurst.ruru.ui.pages

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.langkurst.ruru.app.eq.ProfilePrompt
import io.github.langkurst.ruru.dsp.EqProfileCurve
import io.github.langkurst.ruru.ui.PrimaryButton
import io.github.langkurst.ruru.ui.QuietButton
import io.github.langkurst.ruru.ui.Ruru
import io.github.langkurst.ruru.ui.Txt
import io.github.langkurst.ruru.ui.moveSpec
import io.github.langkurst.ruru.ui.res.*
import io.github.langkurst.ruru.ui.text
import org.jetbrains.compose.resources.stringResource

/**
 * "Add this profile?": drawn over the whole window whenever a profile arrives by any way (a file opened from the desktop, a code, a link,
 * a drop, the library). It shows the curve exactly as it will be played, says in a few plain lines if it had to be adjusted, and
 * changes nothing until Add is pressed. [onAdd] gets the prompt that was shown; [canAdd] is false when there is nothing to add it to
 * (an iPhone or a Mac with no headphones connected), and [deviceOnly] says the headphones only have their own three settings.
 */
@Composable
internal fun ProfilePromptOverlay(
    prompt: ProfilePrompt?,
    canAdd: Boolean,
    deviceOnly: Boolean,
    onAdd: (ProfilePrompt.Ready) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = prompt ?: return
    // One card at a time; a new profile starts its own fade.
    androidx.compose.runtime.key(p.id) {
        var appeared by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { appeared = true }
        val shown by animateFloatAsState(if (appeared) 1f else 0f, moveSpec())
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
        Box(
            modifier
                .fillMaxSize()
                .graphicsLayer { alpha = shown }
                .background(Color.Black.copy(alpha = 0.5f))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onCancel)
                .focusRequester(focus)
                .focusable()
                .onPreviewKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when {
                        e.key == Key.Escape -> { onCancel(); true }
                        (e.key == Key.Enter || e.key == Key.NumPadEnter) && p is ProfilePrompt.Ready && canAdd -> { onAdd(p); true }
                        else -> false
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            when (p) {
                is ProfilePrompt.Ready -> ProfileCard(p, canAdd, deviceOnly, { onAdd(p) }, onCancel, Modifier.graphicsLayer { translationY = (1f - shown) * 8.dp.toPx() })
                is ProfilePrompt.Unreadable -> UnreadableCard(p, onCancel, Modifier.graphicsLayer { translationY = (1f - shown) * 8.dp.toPx() })
            }
        }
    }
}

/** Where every way of adding a profile meets (see [ProfilePrompter]); the app's own unless a test gives another. */
internal val LocalProfilePrompter = androidx.compose.runtime.staticCompositionLocalOf { io.github.langkurst.ruru.app.eq.ProfilePrompter.shared }

private val CardShape = RoundedCornerShape(14.dp)

/** The card itself, so a test or a snapshot can draw it without the window. */
@Composable
internal fun ProfileCard(
    prompt: ProfilePrompt.Ready,
    canAdd: Boolean,
    deviceOnly: Boolean,
    onAdd: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Ruru.colors
    val safe = prompt.safe
    val response = remember(safe) { safe.response() }
    val name = prompt.original.name?.takeIf { it.isNotBlank() }
    val madeOn = prompt.original.madeOn
    Column(
        modifier
            .padding(24.dp)
            .widthIn(max = 460.dp)
            .fillMaxWidth()
            // Taps on the card do not reach the dimmed window behind it.
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {})
            .background(c.bough, CardShape)
            .border(1.dp, c.line, CardShape)
            .padding(20.dp)
            .semantics { liveRegion = LiveRegionMode.Assertive },
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Txt(stringResource(Res.string.prompt_title), Ruru.type.title, c.ink, Modifier.semantics { heading() })
        if (name != null) Txt(name, Ruru.type.bodyMedium, c.ink, maxLines = 2)
        val lines = listOfNotNull(
            madeOn?.let { stringResource(Res.string.eq_profile_made_on, it) },
            prompt.source?.takeIf { it != name }?.let { stringResource(Res.string.prompt_source, it) },
        )
        for (line in lines) Txt(line, Ruru.type.small, c.ink3, maxLines = 2)
        ProEqCurve(response, Modifier.fillMaxWidth().height(132.dp))
        if (safe.adjusted) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Txt(stringResource(Res.string.prompt_adjusted), Ruru.type.section, c.ink2)
                if (safe.gainsLimited) Txt(stringResource(Res.string.prompt_note_gain), Ruru.type.small, c.ink3)
                if (safe.bandsTrimmed) Txt(stringResource(Res.string.prompt_note_bands), Ruru.type.small, c.ink3)
                if (safe.preampLowered) Txt(stringResource(Res.string.prompt_note_preamp, fixed(safe.preampDb, 1)), Ruru.type.small, c.ink3)
            }
        }
        // Headphones with only Bass, Mid and Treble: a full curve is matched to the three values as closely as they allow.
        if (deviceOnly && canAdd && prompt.original.curve is EqProfileCurve.Parametric) Txt(stringResource(Res.string.eq_profile_device_matched), Ruru.type.small, c.ink3)
        if (!canAdd) Txt(stringResource(Res.string.prompt_connect_first), Ruru.type.small, c.ink2)
        Spacer(Modifier.height(2.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
            QuietButton(stringResource(Res.string.action_cancel), onCancel)
            PrimaryButton(stringResource(Res.string.library_add), onAdd, enabled = canAdd)
        }
    }
}

@Composable
private fun UnreadableCard(prompt: ProfilePrompt.Unreadable, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val c = Ruru.colors
    Column(
        modifier
            .padding(24.dp)
            .widthIn(max = 420.dp)
            .fillMaxWidth()
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {})
            .background(c.bough, CardShape)
            .border(1.dp, c.line, CardShape)
            .padding(20.dp)
            .semantics { liveRegion = LiveRegionMode.Assertive },
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Txt(stringResource(Res.string.prompt_cannot_title), Ruru.type.title, c.ink, Modifier.semantics { heading() })
        Txt(prompt.words.text(), Ruru.type.body, c.ink2)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            PrimaryButton(stringResource(Res.string.action_ok), onClose)
        }
    }
}
