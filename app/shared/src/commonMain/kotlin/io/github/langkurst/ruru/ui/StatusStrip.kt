package io.github.langkurst.ruru.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.langkurst.ruru.app.AppState
import io.github.langkurst.ruru.app.Phase
import io.github.langkurst.ruru.app.settings.SettingsChanges
import io.github.langkurst.ruru.ui.res.*
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource

/** What the status strip says. */
internal sealed interface StripKind {
    /** The app is reaching for the headphones (or reconnecting after they dropped). */
    data object Connecting : StripKind

    /** A mode was chosen and the headphones have not said they are in it yet. */
    data class Switching(val name: String) : StripKind

    /** The battery is under [LOW_BATTERY_PERCENT] and not charging. */
    data class LowBattery(val percent: Int) : StripKind

    /** The last save of the settings failed (the system refused the write). Said until a save works again. */
    data object SaveFailed : StripKind

    /** Just connected: shown for [CONNECTED_TICK_MS], then it goes. */
    data object Connected : StripKind
}

/** The battery is "low" under this many per cent. */
internal const val LOW_BATTERY_PERCENT = 15

/** How long the "Connected" tick stays. */
internal const val CONNECTED_TICK_MS = 3_000L

/**
 * The one thing the strip says now, or null for an empty strip. Only what the controller already knows: the connection phase, the battery, and the mode
 * change this screen is waiting on. The order is the order of what matters most: connecting, a mode change waiting, a low battery, then the connected tick.
 */
internal fun stripKind(phase: Phase, battery: Int?, charging: Boolean?, switchingTo: String?, justConnected: Boolean, saveFailed: Boolean = false): StripKind? = when {
    saveFailed -> StripKind.SaveFailed
    phase is Phase.Connecting -> StripKind.Connecting
    phase != Phase.Connected -> null
    switchingTo != null -> StripKind.Switching(switchingTo)
    battery != null && battery < LOW_BATTERY_PERCENT && charging != true -> StripKind.LowBattery(battery)
    justConnected -> StripKind.Connected
    else -> null
}

/**
 * A flat row at the top of the Headphones tab (phone) and the detail pane (computer): a small glyph and one plain line, over a hairline. Its height is
 * reserved for as long as it shows, so nothing below it moves while it comes and goes (one step when it first shows and one when it has faded out); inside
 * that height only its opacity and a 6dp lift move, in a graphics layer. With reduced motion it only fades, in under 120 ms. The "Connected" tick draws
 * itself and goes after 3 s; [connectedTick] is off where the screen already says "Connected" itself (the phone's header), so it is said once.
 */
@Composable
internal fun StatusStrip(
    state: AppState,
    switchingTo: String?,
    modifier: Modifier = Modifier,
    connectedMs: Long = CONNECTED_TICK_MS,
    connectedTick: Boolean = true,
) {
    val c = Ruru.colors
    val reduce = LocalReduceMotion.current
    val connected = state.phase == Phase.Connected
    // The tick is for the moment the connection comes up while this strip is on screen; opening a page that is connected already does not flash it.
    var justConnected by remember { mutableStateOf(false) }
    var wasConnected by remember { mutableStateOf(connected) }
    LaunchedEffect(connected) {
        if (connected && !wasConnected && connectedTick) {
            justConnected = true
            delay(connectedMs)
        }
        justConnected = false
        wasConnected = connected
    }
    val saveFailed by SettingsChanges.saveFailed.collectAsState()
    val kind = stripKind(state.phase, state.headset.batteryPercent, state.headset.isCharging, switchingTo, justConnected, saveFailed)
    // The last thing said stays on show while the strip fades out.
    var shown by remember { mutableStateOf(kind) }
    if (kind != null) shown = kind
    val visible = kind != null
    val opacity = remember { Animatable(if (visible) 1f else 0f) }
    // The row's place in the layout: from the moment it shows until it has faded out.
    var inLayout by remember { mutableStateOf(visible) }
    LaunchedEffect(visible, reduce) {
        if (visible) {
            inLayout = true
            opacity.animateTo(1f, if (reduce) tween(Motion.REDUCED_FADE_MS) else Motion.out(Motion.PANEL_IN_MS))
        } else {
            opacity.animateTo(0f, if (reduce) tween(Motion.REDUCED_FADE_MS) else tween(Motion.PANEL_OUT_MS, easing = Motion.Exit))
            inLayout = false
        }
    }
    val what = shown
    if ((visible || inLayout) && what != null) {
        Row(
            modifier
                .fillMaxWidth()
                .heightIn(min = 34.dp)
                .graphicsLayer {
                    alpha = opacity.value
                    if (!reduce) translationY = -(1f - opacity.value) * 6.dp.toPx()
                }
                .drawBehind { drawRect(c.lineSoft, Offset(0f, size.height - 1.dp.toPx()), Size(size.width, 1.dp.toPx())) }
                .padding(horizontal = 16.dp, vertical = 6.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(14.dp), contentAlignment = Alignment.Center) {
                when (what) {
                    StripKind.Connecting, is StripKind.Switching -> Spinner(size = 14.dp, colour = c.ink3)
                    is StripKind.LowBattery, StripKind.SaveFailed -> Box(Modifier.size(7.dp).clip(CircleShape).background(c.alarm))
                    StripKind.Connected -> DrawnTick(c.calm, size = 14.dp)
                }
            }
            Spacer(Modifier.width(10.dp))
            val text = when (what) {
                StripKind.Connecting -> stringResource(Res.string.header_connecting)
                is StripKind.Switching -> stringResource(Res.string.status_strip_switching, what.name)
                is StripKind.LowBattery -> stringResource(Res.string.status_strip_battery_low, what.percent)
                StripKind.SaveFailed -> stringResource(Res.string.status_strip_save_failed)
                StripKind.Connected -> stringResource(Res.string.header_connected)
            }
            Txt(text, Ruru.type.small, if (what is StripKind.LowBattery || what == StripKind.SaveFailed) c.alarm else c.ink2, maxLines = 1)
        }
    }
    if (RecomposeProbe.enabled) SideEffect { RecomposeProbe.note("StatusStrip") }
}

/**
 * The label and the value under it: "STATUS" over "Connected". A "LAST SEEN" label with the time the headphones were last connected is not here because
 * Ruru does not record that time; when it does, it goes beside this one in the same shape.
 */
@Composable
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
internal fun StatusStamp(state: AppState, modifier: Modifier = Modifier, trailing: @Composable () -> Unit = {}) {
    val c = Ruru.colors
    val dot = when (state.phase) {
        Phase.Connected -> c.calm
        is Phase.Failed -> c.alarm
        else -> c.ink4
    }
    val value = statusLine(state, stringResource(Res.string.header_connected))
    Column(modifier.semantics(mergeDescendants = true) { }) {
        Txt(stringResource(Res.string.status_label).uppercase(), Ruru.type.group, c.ink3, Modifier.semantics { heading() }, maxLines = 1)
        androidx.compose.foundation.layout.FlowRow(
            Modifier.padding(top = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(Modifier.heightIn(min = 22.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.size(7.dp).clip(CircleShape).background(dot))
                Txt(if (state.demo) stringResource(Res.string.header_with_demo, value) else value, Ruru.type.small, c.ink2, maxLines = 2)
            }
            trailing()
        }
    }
}
