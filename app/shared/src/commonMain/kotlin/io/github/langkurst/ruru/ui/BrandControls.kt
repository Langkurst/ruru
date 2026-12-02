package io.github.langkurst.ruru.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.langkurst.ruru.app.HeadsetController
import io.github.langkurst.ruru.core.ControlCategory
import io.github.langkurst.ruru.core.HeadphoneState
import io.github.langkurst.ruru.core.VendorControl
import io.github.langkurst.ruru.ui.res.*
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource

/*
 * The settings only one maker's headphones have (Sony, Sennheiser, Soundcore, JBL, Skullcandy), drawn
 * from [HeadphoneState.vendorControls] by one set of rows: a switch, a few choices side by side, a list
 * for many choices, a slider for a level, or a plain value for what Ruru may only read. The Sound page
 * shows the sound-shaping ones, the Settings page (More on a phone) the rest. Bose's own panels do not
 * use this and never get here: its list is empty.
 */

/** The controls of [category], in the order the maker's mapping gave them. */
internal fun brandControls(h: HeadphoneState, category: ControlCategory): List<VendorControl> = h.vendorControls.filter { it.category == category }

internal fun hasBrandSound(h: HeadphoneState) = brandControls(h, ControlCategory.SOUND).isNotEmpty()

/** Whether the Settings page has brand controls to show (buttons and touch, or the general ones). */
internal fun hasBrandSettings(h: HeadphoneState) = brandControls(h, ControlCategory.CONTROLS).isNotEmpty() || brandControls(h, ControlCategory.GENERAL).isNotEmpty()

/** One panel of the controls in [category], or nothing when there are none. */
@Composable
internal fun BrandControlsPanel(h: HeadphoneState, category: ControlCategory, controller: HeadsetController, modifier: Modifier = Modifier) {
    val controls = brandControls(h, category)
    if (controls.isEmpty()) return
    val title = when (category) {
        ControlCategory.SOUND -> stringResource(Res.string.panel_brand_sound)
        ControlCategory.CONTROLS -> stringResource(Res.string.panel_brand_controls)
        ControlCategory.GENERAL -> stringResource(Res.string.panel_headphones)
    }
    Panel(title, modifier) { BrandRows(controls, controller) }
}

/** Every drawn control carries this tag, so a test (or a screen reader's tree) can find each exactly once. */
internal fun tagOf(id: String) = "brand:$id"

/** How one control, or a run of them, is drawn. */
internal sealed interface BrandRow {
    val ids: List<String>

    data class Single(val control: VendorControl, val kind: Kind) : BrandRow {
        override val ids get() = listOf(control.id)
    }

    /** Three or more levels in a row with one range and unit (an equaliser's bands): drawn small, one line each. */
    data class Bands(val controls: List<VendorControl>) : BrandRow {
        override val ids get() = controls.map { it.id }
    }
}

internal enum class Kind { SWITCH, SEGMENTED, LIST, SLIDER, VALUE }

/** The rows for [controls]: every control is in exactly one of them. */
internal fun planBrandRows(controls: List<VendorControl>): List<BrandRow> {
    val rows = ArrayList<BrandRow>()
    var i = 0
    while (i < controls.size) {
        val c = controls[i]
        if (isLevel(c) && c.unit != null) {
            var j = i
            while (j < controls.size && isLevel(controls[j]) && controls[j].range == c.range && controls[j].unit == c.unit) j++
            if (j - i >= 3) {
                rows += BrandRow.Bands(controls.subList(i, j))
                i = j
                continue
            }
        }
        rows += BrandRow.Single(c, kindOf(c))
        i++
    }
    return rows
}

private fun isLevel(c: VendorControl) = c.options == null && c.range != null && !c.readOnly

/** A few short choices fit side by side; more, or longer ones, go in a list. */
private fun kindOf(c: VendorControl): Kind = when {
    c.readOnly -> Kind.VALUE
    c.options != null -> if (c.options!!.size in 2..4 && c.options!!.all { it.length <= 16 } && c.options!!.sumOf { it.length } <= 40) Kind.SEGMENTED else Kind.LIST
    c.range != null -> Kind.SLIDER
    else -> Kind.SWITCH
}

@Composable
internal fun BrandRows(controls: List<VendorControl>, controller: HeadsetController) {
    planBrandRows(controls).forEachIndexed { index, row ->
        if (index > 0) Spacer(Modifier.height(4.dp))
        when (row) {
            is BrandRow.Bands -> BandRows(row.controls, controller)
            is BrandRow.Single -> Box(Modifier.testTag(tagOf(row.control.id))) {
                when (row.kind) {
                    Kind.SWITCH -> SwitchRow(row.control, controller)
                    Kind.SEGMENTED -> SegmentedRow(row.control, controller)
                    Kind.LIST -> ListRow(row.control, controller)
                    Kind.SLIDER -> SliderRow(row.control, controller)
                    Kind.VALUE -> ValueRow(row.control)
                }
            }
        }
    }
}

// ---- Words: the control's title, hint and choices in the person's language, else the maker's English ----

/**
 * The strings of every maker's controls are `vendor_<id>` (the title), `vendor_<id>_hint` and, for the
 * hints that differ on earbuds, `vendor_<id>_earbuds_hint`; the choices are `<maker>_option_<words>`
 * ("sony_option_stable_connection"). A control with no key (an equaliser band, a setting the headset
 * names itself) keeps the English the mapping wrote.
 */
@Composable
private fun wording(key: String): String? = Res.allStringResources[key]?.let { stringResource(it) }

@Composable
internal fun controlTitle(c: VendorControl): String = wording("vendor_${c.id}") ?: c.title

@Composable
private fun controlHint(c: VendorControl): String? {
    val english = c.subtitle ?: return null
    return (if (isEarbudsHint(english)) wording("vendor_${c.id}_earbuds_hint") else null) ?: wording("vendor_${c.id}_hint") ?: english
}

private fun isEarbudsHint(text: String) = text == io.github.langkurst.ruru.vendors.sennheiser.SennheiserStateMapping.SMART_PAUSE_HINT_EARBUDS ||
    text == io.github.langkurst.ruru.vendors.sennheiser.SennheiserStateMapping.ANTI_WIND_HINT_EARBUDS

@Composable
private fun optionLabels(c: VendorControl): List<String> {
    val maker = c.id.substringBefore('_')
    return c.options.orEmpty().map { label ->
        val slug = label.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_')
        wording("${maker}_option_$slug") ?: label
    }
}

/** What sits under the title: the reason when the row is off, else the hint. */
@Composable
private fun hintOf(c: VendorControl): String? = if (!c.enabled) disabledWords(c) ?: controlHint(c) else controlHint(c)

/** The reason a control is off, in the person's language when the app has it under `vendor_<id>_off`, else the maker mapping's English. */
@Composable
internal fun disabledWords(c: VendorControl): String? = c.disabledReason?.let { wording("vendor_${c.id}_off") ?: it }

@Composable
private fun NotReported() {
    Txt(stringResource(Res.string.brand_not_reported), Ruru.type.small, Ruru.colors.ink3)
}

/** A row the headset did not answer for, or that the mapping switched off, is greyed out. */
private fun usable(c: VendorControl) = c.enabled && c.value != null

// ---- Rows --------------------------------------------------------------------------------------

@Composable
private fun SwitchRow(c: VendorControl, controller: HeadsetController) {
    val title = controlTitle(c)
    SettingRow(title, hintOf(c), enabled = c.enabled) {
        if (c.value == null) NotReported()
        else Toggle(c.value == 1, { controller.setVendorControl(c.id, if (it) 1 else 0) }, title, enabled = c.enabled)
    }
}

@Composable
private fun SegmentedRow(c: VendorControl, controller: HeadsetController) {
    val title = controlTitle(c)
    val hint = hintOf(c)
    val labels = optionLabels(c)
    val ink = Ruru.colors
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Txt(title, Ruru.type.body, if (c.enabled) ink.ink else ink.ink3)
        if (hint != null) Txt(hint, Ruru.type.small, ink.ink3, Modifier.widthIn(max = HintMaxWidth))
        Spacer(Modifier.height(6.dp))
        Box(Modifier.widthIn(max = ControlMaxWidth)) {
            Segmented(labels.indices.map { it to labels[it] }, c.value, { controller.setVendorControl(c.id, it) }, title, enabled = usable(c))
        }
        if (c.value == null) {
            Spacer(Modifier.height(4.dp))
            NotReported()
        }
    }
}

@Composable
private fun ListRow(c: VendorControl, controller: HeadsetController) {
    val labels = optionLabels(c)
    ChoiceRow(
        label = controlTitle(c),
        options = labels.indices.map { it to labels[it] },
        selected = c.value,
        onSelect = { controller.setVendorControl(c.id, it) },
        hint = hintOf(c),
        enabled = usable(c),
    )
}

@Composable
private fun SliderRow(c: VendorControl, controller: HeadsetController) {
    val range = c.range ?: return
    val title = controlTitle(c)
    val hint = hintOf(c)
    val shown = shownLevel(c, controller)
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Txt(title, Ruru.type.body, if (c.enabled) Ruru.colors.ink else Ruru.colors.ink3)
        if (hint != null) Txt(hint, Ruru.type.small, Ruru.colors.ink3, Modifier.widthIn(max = HintMaxWidth))
        Row(Modifier.widthIn(max = ControlMaxWidth).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                LevelSlider(shown.level ?: range.first, range, shown.commit(controller), title, enabled = usable(c), onPreview = shown.preview, live = true, holdWhile = shown.writing)
            }
            Txt(levelText(shown.level, range, c.unit), Ruru.type.figureMedium, Ruru.colors.ink, Modifier.width(LevelSlot), align = TextAlign.End, maxLines = 1)
        }
        if (c.value == null) NotReported()
    }
}

/** The bands of an equaliser: the name, the slider and the value in a fixed slot, one line each. */
@Composable
private fun BandRows(controls: List<VendorControl>, controller: HeadsetController) {
    Spacer(Modifier.height(4.dp))
    Column(Modifier.widthIn(max = ControlMaxWidth)) {
        controls.forEach { c ->
            val range = c.range ?: return@forEach
            val title = controlTitle(c)
            val shown = shownLevel(c, controller)
            Row(Modifier.fillMaxWidth().heightIn(min = 32.dp).testTag(tagOf(c.id)), verticalAlignment = Alignment.CenterVertically) {
                Txt(title, Ruru.type.body, if (c.enabled) Ruru.colors.ink2 else Ruru.colors.ink3, Modifier.width(BandNameSlot), maxLines = 1)
                Box(Modifier.weight(1f)) {
                    LevelSlider(shown.level ?: range.first, range, shown.commit(controller), title, enabled = usable(c), onPreview = shown.preview, live = true, holdWhile = shown.writing)
                }
                Txt(levelText(shown.level, range, c.unit), Ruru.type.figureMedium, Ruru.colors.ink, Modifier.width(LevelSlot), align = TextAlign.End, maxLines = 1)
            }
        }
    }
    Spacer(Modifier.height(4.dp))
}

@Composable
private fun ValueRow(c: VendorControl) {
    SettingRow(controlTitle(c), hintOf(c), enabled = false) {
        Txt(readOutValue(c), Ruru.type.figure, Ruru.colors.ink2, maxLines = 1)
    }
}

@Composable
private fun readOutValue(c: VendorControl): String {
    val v = c.value ?: return stringResource(Res.string.brand_not_reported)
    val options = c.options
    return when {
        options != null -> optionLabels(c).getOrNull(v) ?: v.toString()
        c.range != null -> levelText(v, c.range!!, c.unit)
        v == 1 -> stringResource(Res.string.brand_on)
        else -> stringResource(Res.string.option_off)
    }
}

// ---- Levels ------------------------------------------------------------------------------------

private val LevelSlot = 64.dp
private val BandNameSlot = 92.dp

/** Sliders stop at a comfortable length, as the equaliser's do. */
private val ControlMaxWidth = 480.dp

/**
 * What a slider shows while a change is on its way: the value the person just chose, until the
 * headset's own value (read back into [VendorControl.value]) arrives, and for no longer than a moment
 * if it never does. While a slider is dragged each change goes to the latest-wins sender (one write at a
 * time, the last value always sent); [writing] keeps the dragged value up until the last write is done.
 */
private class ShownLevel(val level: Int?, val commit: (HeadsetController) -> (Int) -> Unit, val preview: (Int) -> Unit, val writing: Boolean)

@Composable
private fun shownLevel(c: VendorControl, controller: HeadsetController): ShownLevel {
    val writing by controller.writes.collectAsState()
    var pending by remember(c.id, c.value) { mutableStateOf<Int?>(null) }
    var previewing by remember(c.id, c.value) { mutableStateOf<Int?>(null) }
    LaunchedEffect(pending) {
        if (pending != null) {
            delay(PENDING_MS)
            pending = null
        }
    }
    return ShownLevel(
        writing = writing > 0,
        level = previewing ?: pending ?: c.value,
        commit = { controller -> { v -> pending = v; previewing = null; controller.setVendorControl(c.id, v, debounce = true) } },
        preview = { previewing = it },
    )
}

private const val PENDING_MS = 2_500L

private fun levelText(value: Int?, range: IntRange, unit: String?): String {
    if (value == null) return "–"
    val signed = range.first < 0
    val number = when {
        value < 0 -> "−${-value}"
        value > 0 && signed -> "+$value"
        else -> value.toString()
    }
    return if (unit == null) number else "$number $unit"
}
