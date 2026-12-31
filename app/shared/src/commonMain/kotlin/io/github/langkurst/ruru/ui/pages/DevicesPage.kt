package io.github.langkurst.ruru.ui.pages

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import io.github.langkurst.ruru.ui.Glyph
import io.github.langkurst.ruru.ui.LocalPanelStyle
import io.github.langkurst.ruru.ui.PanelStyle
import io.github.langkurst.ruru.ui.bleed
import io.github.langkurst.ruru.ui.GroupLabel
import io.github.langkurst.ruru.ui.ListRow
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.langkurst.ruru.app.AppState
import io.github.langkurst.ruru.app.HeadsetController
import io.github.langkurst.ruru.app.Phase
import io.github.langkurst.ruru.core.HeadphoneState
import io.github.langkurst.ruru.ui.HintMaxWidth
import io.github.langkurst.ruru.ui.Panel
import io.github.langkurst.ruru.ui.StatusStamp
import io.github.langkurst.ruru.ui.QuietButton
import io.github.langkurst.ruru.ui.Ruru
import io.github.langkurst.ruru.ui.Txt
import io.github.langkurst.ruru.ui.res.*
import org.jetbrains.compose.resources.stringResource

/** One paired device as the Devices page shows it. */
internal data class DeviceRow(
    val address: String,
    val name: String?,
    /** The sound is going to this device now. */
    val playing: Boolean,
    /** Null when the headphones don't say. */
    val connected: Boolean?,
    val thisDevice: Boolean,
    /** The page offers "Switch to this": only for a device that is connected and is not already playing. */
    val canSwitch: Boolean,
)

/** What the headphones report as paired. The page and its panel are shown only when this has something. */
internal fun deviceRows(h: HeadphoneState): List<DeviceRow> = h.pairedDevices.map {
    DeviceRow(
        address = it.address,
        name = it.name?.takeIf { n -> n.isNotBlank() },
        playing = it.isActiveSource,
        connected = it.isConnected,
        thisDevice = it.isThisPhone,
        canSwitch = !it.isActiveSource && it.isConnected != false,
    )
}

internal fun hasDevices(h: HeadphoneState) = h.pairedDevices.isNotEmpty()

/**
 * Devices: what the headphones are paired with, a button to move the sound to another connected
 * device, and the record of this pair. Nothing here removes or forgets a device: Ruru has no such command.
 */
@Composable
internal fun DevicesPage(state: AppState, controller: HeadsetController) {
    PageFrame(stringResource(Res.string.page_devices), state, controller) {
        Panel(null) { StatusStamp(state) }
        if (state.phase == Phase.Connected && hasDevices(state.headset)) DevicesPanel(state.headset, controller)
        if (state.phase == Phase.Connected) RecordPanel(state)
    }
}

/** How long a pressed "Switch to this" waits for the headphones to report the new device before the row goes back (docs/DESIGN.md, "Pending and confirmed"). */
internal const val SWITCH_PENDING_MS = 3_000L

@Composable
internal fun DevicesPanel(h: HeadphoneState, controller: HeadsetController, modifier: Modifier = Modifier) {
    val rows = deviceRows(h)
    if (rows.isEmpty()) return
    val c = Ruru.colors
    // The device the person asked to switch to, until the headphones report it playing or 3 s pass. Only what is drawn: the switch itself is sent as before.
    var pending by remember { mutableStateOf<String?>(null) }
    val arrived = pending != null && rows.any { it.address == pending && it.playing }
    LaunchedEffect(pending, arrived) {
        if (pending == null) return@LaunchedEffect
        if (arrived) {
            pending = null
        } else {
            delay(SWITCH_PENDING_MS)
            pending = null
        }
    }
    // A device whose connection is unknown goes with the connected ones.
    val (absent, here) = rows.partition { it.connected == false }
    if (LocalPanelStyle.current == PanelStyle.Section) {
        // A flat page: the two groups are one section (label with its count, then flat two-line rows), and the notes about switching are the next.
        Panel(null, modifier) {
            if (here.isNotEmpty()) {
                GroupLabel(stringResource(Res.string.header_connected), here.size, Modifier.padding(bottom = 6.dp))
                here.forEach { row -> DeviceListRow(row, pending == row.address && !row.playing) { pending = row.address; controller.switchDevice(row.address) } }
            }
            if (absent.isNotEmpty()) {
                GroupLabel(stringResource(Res.string.header_not_connected), absent.size, Modifier.padding(top = if (here.isNotEmpty()) 18.dp else 0.dp, bottom = 6.dp))
                absent.forEach { row -> DeviceListRow(row, false) {} }
            }
        }
        Panel(null, modifier) {
            Txt(stringResource(Res.string.devices_switch_hint), Ruru.type.small, c.ink3, Modifier.widthIn(max = HintMaxWidth))
            Spacer(Modifier.height(6.dp))
            Txt(stringResource(Res.string.devices_manage_note), Ruru.type.small, c.ink3, Modifier.widthIn(max = HintMaxWidth))
        }
        return
    }
    Panel(stringResource(Res.string.devices_panel_title), modifier) {
        if (here.isNotEmpty()) {
            GroupLabel(stringResource(Res.string.header_connected), here.size, Modifier.padding(start = 10.dp, top = 2.dp, bottom = 4.dp))
            here.forEach { row -> DeviceListRow(row, pending == row.address && !row.playing) { pending = row.address; controller.switchDevice(row.address) } }
        }
        if (absent.isNotEmpty()) {
            if (here.isNotEmpty()) Spacer(Modifier.height(10.dp))
            GroupLabel(stringResource(Res.string.header_not_connected), absent.size, Modifier.padding(start = 10.dp, top = 2.dp, bottom = 4.dp))
            absent.forEach { row -> DeviceListRow(row, false) {} }
        }
        Spacer(Modifier.height(8.dp))
        Txt(stringResource(Res.string.devices_switch_hint), Ruru.type.small, c.ink3, Modifier.widthIn(max = HintMaxWidth))
        Spacer(Modifier.height(6.dp))
        Txt(stringResource(Res.string.devices_manage_note), Ruru.type.small, c.ink3, Modifier.widthIn(max = HintMaxWidth))
    }
}

/** One paired device: a glyph (active dot for the one playing, a spinner while a switch to it is on its way), its name, its state, and "Switch to this" where that is offered. */
@Composable
private fun DeviceListRow(row: DeviceRow, pending: Boolean, onSwitch: () -> Unit) {
    val name = row.name ?: stringResource(Res.string.devices_unnamed)
    val flat = LocalPanelStyle.current == PanelStyle.Section
    ListRow(
        modifier = if (flat) Modifier.bleed(10.dp) else Modifier,
        flat = flat,
        title = name,
        subtitle = if (pending) stringResource(Res.string.status_switching) else statusText(row),
        glyph = when {
            pending -> Glyph.Pending
            row.playing -> Glyph.Active
            else -> Glyph.Idle
        },
        selected = row.playing,
        waiting = pending,
        end = if (row.canSwitch && !pending) {
            {
                val label = stringResource(Res.string.devices_switch_to, name)
                // The flat row lifts its end slot to sit level with the first line, which is made for a 32dp tall item: the pill is centred in one.
                Box(Modifier.heightIn(min = if (flat) 32.dp else 0.dp), contentAlignment = Alignment.Center) {
                    QuietButton(stringResource(Res.string.devices_switch), onSwitch, Modifier.semantics { contentDescription = label }, small = true)
                }
            }
        } else {
            null
        },
    )
}

@Composable
private fun statusText(row: DeviceRow): String {
    val base = stringResource(
        when {
            row.playing -> Res.string.devices_state_playing
            row.connected == true -> Res.string.devices_state_connected
            row.connected == false -> Res.string.devices_state_not_connected
            else -> Res.string.devices_state_paired
        },
    )
    return if (row.thisDevice) stringResource(Res.string.devices_state_this_device, base) else base
}
