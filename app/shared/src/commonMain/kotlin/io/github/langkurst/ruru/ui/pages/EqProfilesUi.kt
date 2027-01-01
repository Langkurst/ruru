package io.github.langkurst.ruru.ui.pages

import io.github.langkurst.ruru.ui.Shapes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import io.github.langkurst.ruru.app.HeadsetController
import io.github.langkurst.ruru.app.RURU_VERSION
import io.github.langkurst.ruru.app.eq.ProEqModel
import io.github.langkurst.ruru.app.eq.ProEqUi
import io.github.langkurst.ruru.core.HeadphoneEq
import io.github.langkurst.ruru.core.HeadphoneState
import io.github.langkurst.ruru.dsp.EqLinks
import io.github.langkurst.ruru.dsp.EqMorph
import io.github.langkurst.ruru.dsp.EqProfile
import io.github.langkurst.ruru.dsp.EqProfileCodec
import io.github.langkurst.ruru.dsp.EqProfileCurve
import io.github.langkurst.ruru.dsp.EqProfileError
import io.github.langkurst.ruru.dsp.EqProfileParse
import io.github.langkurst.ruru.dsp.ProEqState
import io.github.langkurst.ruru.ui.HintMaxWidth
import io.github.langkurst.ruru.ui.LocalReduceMotion
import io.github.langkurst.ruru.ui.AppMark
import io.github.langkurst.ruru.ui.QuietButton
import io.github.langkurst.ruru.app.eq.OwnerIdentity
import io.github.langkurst.ruru.app.settings.createSettingsStore
import io.github.langkurst.ruru.ui.Ruru
import io.github.langkurst.ruru.ui.Txt
import io.github.langkurst.ruru.ui.hoverSpec
import io.github.langkurst.ruru.ui.res.*
import io.github.langkurst.ruru.vendors.DeviceFamily
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource

// ---------------------------------------------------------------- who made the profile

/** The maker and model of the connected headphones, for the "Made on" line of a profile. Never an address or a serial number. */
internal data class ProfileIdentity(val maker: String?, val model: String?)

/**
 * The maker (from the Bluetooth name) and the model (the product's own name where the headphones tell it, else the
 * Bluetooth name) of [h]. A name that starts with a person's name ("Sam's Sony WH-1000XM5") loses that part.
 */
internal fun profileIdentity(h: HeadphoneState): ProfileIdentity? {
    val bluetoothName = h.connection.deviceName
    val maker = when (DeviceFamily.forName(bluetoothName)) {
        DeviceFamily.BOSE -> "Bose"
        DeviceFamily.BRAGI -> "Skullcandy"
        DeviceFamily.SOUNDCORE -> "Soundcore"
        DeviceFamily.SONY -> "Sony"
        DeviceFamily.SENNHEISER -> "Sennheiser"
        DeviceFamily.JBL -> "JBL"
        DeviceFamily.APPLE_ADVERT -> "Apple"
        DeviceFamily.LOGITECH -> "Logitech"
        DeviceFamily.GENERIC -> null
    }
    val model = (h.info?.modelName ?: h.info?.productName ?: bluetoothName)?.let(::publicModelName)
    return if (maker == null && model == null) null else ProfileIdentity(maker, model)
}

private val possessive = Regex("^.{1,30}?['’]s\\s+")

/** The model name for a file that may be shared: a leading "Name's " is dropped, and it is cut to a sensible length. */
internal fun publicModelName(name: String): String? =
    name.trim().replace(possessive, "").trim().take(EqProfileCodec.MAX_MAKER_LENGTH).takeIf { it.isNotEmpty() }

// ---------------------------------------------------------------- the import animation

/**
 * The sound to draw. Normally [ProEqUi.eq]; for [EqMorph.DURATION_MS] after an import it is the old sound eased into the new one
 * (ease-out, on the page's own frame clock), so the curve and the sliders move together. With reduced motion it jumps straight there.
 * The sound itself is already the new one: only the picture eases.
 */
@Composable
internal fun rememberMorphedEq(ui: ProEqUi, model: ProEqModel): ProEqState {
    val anim = ui.importAnim
    val id = anim?.id
    val reduce = LocalReduceMotion.current
    // Resets to 0 in the same composition that sees a new import, so not even one frame shows the new shape early.
    var progress by remember(id) { mutableStateOf(if (id == null || reduce) 1.0 else 0.0) }
    LaunchedEffect(id, reduce) {
        if (id == null) return@LaunchedEffect
        if (!reduce) {
            val start = androidx.compose.runtime.withFrameNanos { it }
            while (true) {
                val ms = (androidx.compose.runtime.withFrameNanos { it } - start) / 1_000_000.0
                progress = EqMorph.ease(ms)
                if (ms >= EqMorph.DURATION_MS) break
            }
        }
        progress = 1.0
        model.animationDone(id)
    }
    return if (anim == null || progress >= 1.0) ui.eq else EqMorph.between(anim.from, ui.eq, progress)
}

// ---------------------------------------------------------------- the toast and its reserved slot

/** What the toast says: a [title] and, when it needs one, a short [note] under it. */
internal data class ToastText(val title: String, val note: String?)

private val SlotHeight = 52.dp
private val ToastShape = Shapes.Panel

/**
 * A slot of fixed height for the small message with the app's mark. It is always there, so showing or hiding the message moves nothing;
 * with no message it holds [idle] (a hint, or an error in [idleColor]). The message fades with the hover curve (nothing with reduced motion).
 */
@Composable
internal fun ToastSlot(toast: ToastText?, idle: String?, idleColor: Color, modifier: Modifier = Modifier) {
    var last by remember { mutableStateOf(toast) }
    LaunchedEffect(toast) { if (toast != null) last = toast }
    val shown = toast ?: last
    // Faded in a graphics layer: the fade repaints the slot and composes nothing per frame; the card is composed only while it is on or fading.
    val fade = animateFloatAsState(if (toast != null) 1f else 0f, hoverSpec<Float>())
    val fading by remember { derivedStateOf { fade.value > 0f } }
    Box(modifier.fillMaxWidth().height(SlotHeight).semantics { liveRegion = LiveRegionMode.Polite }, contentAlignment = Alignment.CenterStart) {
        if (idle != null) Txt(idle, Ruru.type.small, idleColor, Modifier.widthIn(max = HintMaxWidth).graphicsLayer { alpha = (1f - fade.value * 2f).coerceAtLeast(0f) }, maxLines = 3)
        if (shown != null && fading) ToastCard(shown, Modifier.graphicsLayer { alpha = fade.value })
    }
}

@Composable
private fun ToastCard(toast: ToastText, modifier: Modifier = Modifier) {
    val c = Ruru.colors
    Row(
        modifier.widthIn(max = 420.dp).clip(ToastShape).background(c.bark).border(1.dp, c.line, ToastShape).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppMark(24.dp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f, fill = false)) {
            Txt(toast.title, Ruru.type.bodyMedium, c.ink, maxLines = 1)
            toast.note?.let { Txt(it, Ruru.type.small, c.ink3, maxLines = 1) }
        }
    }
}

/** "Imported" or "Imported: Name", and "Made on ..." under it when the profile was made on other headphones. */
@Composable
internal fun importedToast(name: String?, madeOn: String?): ToastText = ToastText(
    title = if (name.isNullOrBlank()) stringResource(Res.string.eq_profile_imported) else stringResource(Res.string.eq_profile_imported_named, name),
    note = madeOn?.let { stringResource(Res.string.eq_profile_made_on, it) },
)

/** The "Code copied" message, which goes by itself after two seconds. */
@Composable
internal fun rememberCopiedToast(copied: Boolean): ToastText? =
    if (copied) ToastText(stringResource(Res.string.eq_profile_code_copied), null) else null

// ---------------------------------------------------------------- the buttons on the Equaliser page

/** Import file (where the system has file dialogs), Paste code, Export file and Copy code. Each leaves the page where it is. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProfileButtons(ui: ProEqUi, model: ProEqModel, onCopied: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    val prompter = LocalProfilePrompter.current
    val uri = LocalUriHandler.current
    val importTitle = stringResource(Res.string.eq_profile_import_file)
    val exportTitle = stringResource(Res.string.eq_profile_export)
    BrowseButton()
    // A file or a pasted code goes to the "Add this sound setting?" card, which shows the curve before anything changes.
    if (ui.canImportExport) QuietButton(importTitle, { model.pickProfile(importTitle) { name, text -> prompter.proposeText(text, name) } }, small = true)
    QuietButton(stringResource(Res.string.eq_profile_paste), {
        val text = clipboard.getText()?.text
        if (text.isNullOrBlank() || !EqProfileCodec.looksLikeProfile(text)) model.importClipboard(text) else prompter.proposeText(text)
    }, small = true)
    if (ui.canImportExport) QuietButton(exportTitle, { model.exportProfileToFile(exportTitle) }, small = true)
    QuietButton(stringResource(Res.string.eq_profile_copy), {
        clipboard.setText(AnnotatedString(model.exportCode()))
        onCopied()
    }, small = true)
    ShareButton { runCatching { uri.openUri(OwnerIdentity(createSettingsStore()).shareUrl(model.exportCode())) } }
}

/**
 * "Browse the shared library": opens the library page on the website, on a system with no Library page of its own. Where there is one, its tab
 * (or its card, on a phone) is already on screen and this button would only repeat it.
 */
@Composable
internal fun BrowseButton() {
    if (LocalOpenLibrary.current != null) return
    val uri = LocalUriHandler.current
    QuietButton(stringResource(Res.string.library_browse_page), { runCatching { uri.openUri(EqLinks.LIBRARY_URL) } }, small = true)
}

/** Share: opens the website's share page with the sound in the address after the # (so nothing is sent until the person presses Submit there). */
@Composable
internal fun ShareButton(onShare: () -> Unit) {
    QuietButton(stringResource(Res.string.library_share), onShare, small = true)
}

/** True for two seconds after [trigger] is called, for the "Code copied" message. */
@Composable
internal fun rememberCopiedFlag(): Pair<Boolean, () -> Unit> {
    var count by remember { mutableStateOf(0) }
    var on by remember { mutableStateOf(false) }
    LaunchedEffect(count) {
        if (count == 0) return@LaunchedEffect
        on = true
        delay(ProEqModel.TOAST_MS)
        on = false
    }
    return on to { count += 1 }
}

// ---------------------------------------------------------------- headphones with only their own equaliser (an iPhone, a Mac)

private sealed interface DeviceMsg {
    data object Copied : DeviceMsg
    /** [error] null means the clipboard held no Ruru code at all. */
    data class Failed(val error: EqProfileError?) : DeviceMsg
}

@Composable
private fun errorSentence(e: EqProfileError?): String = stringResource(
    when (e) {
        null -> Res.string.eq_profile_clipboard_none
        EqProfileError.NEWER_VERSION -> Res.string.eq_profile_newer
        EqProfileError.TOO_BIG -> Res.string.eq_profile_big
        EqProfileError.TOO_MANY_BANDS -> Res.string.eq_profile_bands
        EqProfileError.OUT_OF_RANGE -> Res.string.eq_profile_range
        EqProfileError.NOT_A_PROFILE, EqProfileError.DAMAGED -> Res.string.eq_profile_bad
    },
)

/**
 * Where there is no Pro EQ page: share the headphones' own Bass, Mid and Treble as a code. Copy code puts the three values on the
 * clipboard; Paste code reads a Ruru code and sets the headphones to it (a full Pro EQ curve is matched as closely as three values allow).
 * Anything unreadable changes nothing and says so in the reserved line.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DeviceProfileRow(eq: HeadphoneEq, range: IntRange, controller: HeadsetController, identity: ProfileIdentity?) {
    val c = Ruru.colors
    val clipboard = LocalClipboardManager.current
    var msg by remember { mutableStateOf<DeviceMsg?>(null) }
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(tick) {
        val m = msg
        if (tick == 0 || m !is DeviceMsg.Copied) return@LaunchedEffect
        delay(ProEqModel.TOAST_MS)
        if (msg === m) msg = null
    }
    val prompter = LocalProfilePrompter.current
    fun paste() {
        val text = clipboard.getText()?.text
        if (text.isNullOrBlank() || !EqProfileCodec.looksLikeProfile(text)) {
            msg = DeviceMsg.Failed(null)
            return
        }
        // A readable code goes to the "Add this sound setting?" card (its Add sets Bass, Mid and Treble); a refused one says why, here.
        when (val r = EqProfileCodec.parse(text)) {
            is EqProfileParse.Refused -> msg = DeviceMsg.Failed(r.error)
            is EqProfileParse.Ok -> {
                msg = null
                prompter.proposeText(text)
            }
        }
    }
    Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Txt(stringResource(Res.string.eq_profile_device_share), Ruru.type.section, c.ink2)
        val uri = LocalUriHandler.current
        fun here() = EqProfile(null, RURU_VERSION, identity?.maker, identity?.model, EqProfileCurve.Device(eq.bass, eq.mid, eq.treble))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            BrowseButton()
            QuietButton(stringResource(Res.string.eq_profile_copy), {
                clipboard.setText(AnnotatedString(here().toCode()))
                msg = DeviceMsg.Copied
                tick += 1
            }, small = true)
            QuietButton(stringResource(Res.string.eq_profile_paste), { paste() }, small = true)
            ShareButton { runCatching { uri.openUri(OwnerIdentity(createSettingsStore()).shareUrl(here().toCode())) } }
        }
        val m = msg
        val toast = when (m) {
            DeviceMsg.Copied -> rememberCopiedToast(true)
            else -> null
        }
        val failed = m as? DeviceMsg.Failed
        val idle = when {
            failed != null -> errorSentence(failed.error)
            else -> stringResource(Res.string.eq_profile_device_hint)
        }
        ToastSlot(toast, idle, if (failed != null) c.alarm else c.ink3)
    }
}
