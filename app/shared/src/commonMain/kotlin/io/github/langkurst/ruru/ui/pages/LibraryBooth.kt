package io.github.langkurst.ruru.ui.pages

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import io.github.langkurst.ruru.app.AppState
import io.github.langkurst.ruru.app.HeadsetController
import io.github.langkurst.ruru.app.Phase
import io.github.langkurst.ruru.app.eq.EqBackendStatus
import io.github.langkurst.ruru.app.eq.LibraryHearing
import io.github.langkurst.ruru.app.eq.LibraryProfile
import io.github.langkurst.ruru.app.eq.ProEqModel
import io.github.langkurst.ruru.app.eq.ProEqUi
import io.github.langkurst.ruru.app.eq.ProfilePrompter
import io.github.langkurst.ruru.app.settings.createSettingsStore
import io.github.langkurst.ruru.core.HeadphoneEq
import io.github.langkurst.ruru.dsp.EqProfileCodec
import io.github.langkurst.ruru.dsp.EqProfileParse
import io.github.langkurst.ruru.dsp.EqProfiles
import io.github.langkurst.ruru.dsp.EqResponse
import io.github.langkurst.ruru.dsp.ParametricBand
import io.github.langkurst.ruru.dsp.ProEq
import io.github.langkurst.ruru.dsp.ProEqState
import io.github.langkurst.ruru.media.NowPlayingHub
import io.github.langkurst.ruru.media.PlayStatus
import io.github.langkurst.ruru.ui.ButtonRow
import io.github.langkurst.ruru.ui.LocalDesk
import io.github.langkurst.ruru.ui.LocalPanelStyle
import io.github.langkurst.ruru.ui.LocalReduceMotion
import io.github.langkurst.ruru.ui.Motion
import io.github.langkurst.ruru.ui.PanelStyle
import io.github.langkurst.ruru.ui.PrimaryButton
import io.github.langkurst.ruru.ui.QuietButton
import io.github.langkurst.ruru.ui.Ruru
import io.github.langkurst.ruru.ui.Shapes
import io.github.langkurst.ruru.ui.Txt
import io.github.langkurst.ruru.ui.VotePill
import io.github.langkurst.ruru.ui.demoNowPlaying
import io.github.langkurst.ruru.ui.deskCard
import io.github.langkurst.ruru.ui.drawHatch
import io.github.langkurst.ruru.ui.fillBehind
import io.github.langkurst.ruru.ui.focusRing
import io.github.langkurst.ruru.ui.hoverSpec
import io.github.langkurst.ruru.ui.minTouch
import io.github.langkurst.ruru.ui.pressSpring
import io.github.langkurst.ruru.ui.res.*
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource

// ---------------------------------------------------------------- what is playing

/** A library profile that is playing right now. */
internal class HearingNow(
    /** The row's code, so the list can mark the row that is playing. */
    val code: String,
    val title: String,
    val secondsLeft: Int,
    /** True when the full equaliser plays the profile's own curve; false when the headphones' own bass, mid and treble stand in for it. */
    val exact: Boolean,
    /** The curve that is playing. */
    val heard: List<ParametricBand>,
    /** The profile's own curve when something else stands in for it (the close match), else null. */
    val full: List<ParametricBand>?,
)

/** Where a kept profile went, for the one line that says so. */
internal enum class Kept { EQUALISER, HEADPHONES }

/**
 * Hearing a library profile from the Library page: what is playing, whether anything here can play one, and the three presses.
 * [play] on the row that is playing puts the person's own sound back, so a row's button is play and stop in one.
 */
internal class Hearing(
    val now: HearingNow?,
    /** Whether anything here can play a profile: the full equaliser when it is ready, else headphones with their own bass, mid and treble. */
    val possible: Boolean,
    /** Whether a profile plays exactly (the full equaliser is ready) or as the headphones' closest match, which needs a line to say so. */
    val exact: Boolean,
    /** The person's own sound as a curve (empty is flat), or null when it is not known. */
    val own: List<ParametricBand>?,
    /** The connected headphones' own bass, mid and treble as the person set them (not a trial's), or null when there are none. */
    val ownValues: HeadphoneEq?,
    /** True where the full equaliser exists and only waits to be set up, so the page can say how to get the exact sound, or any sound at all. */
    val canSetUpFull: Boolean,
    /** Whether headphones are connected. Ones with their own bass, mid and treble may only be waiting for that. */
    val connected: Boolean,
    val kept: Kept?,
    val play: (LibraryProfile) -> Unit,
    val keep: () -> Unit,
    val putBack: () -> Unit,
)

/** The play button's drawn size; on a phone its tappable area is 48 dp. */
internal val PlaySize = 34.dp

private const val KEPT_NOTE_MS = 6_000L
private const val HEAR_SECONDS = LibraryHearing.HEAR_MS / 1000f

internal fun bandsOf(code: String): List<ParametricBand>? = (EqProfileCodec.parse(code) as? EqProfileParse.Ok)?.profile?.bands()

private fun ownBands(eq: ProEqState): List<ParametricBand> = if (eq.enabled) eq.activeBands().filter { it.enabled } else emptyList()

/**
 * The Library page's way of playing a profile. Where the full equaliser is ready it plays the profile's own curve
 * ([ProEqModel.startPreview]); where it is not, connected headphones with their own bass, mid and treble are set to the closest match
 * ([LibraryHearing]). Either way the person's own sound comes back after 30 seconds, on Put mine back, and when the page is left.
 * Keep it saves the profile in the equaliser with no second question (the booth has drawn and played it), or leaves the three values
 * in the headphones.
 */
@Composable
internal fun rememberHearing(state: AppState, controller: HeadsetController, proEq: ProEqModel?, proUi: ProEqUi?, prompter: ProfilePrompter): Hearing {
    val scope = rememberCoroutineScope()
    val device = remember { LibraryHearing(createSettingsStore(), scope) }
    val deviceUi by device.ui.collectAsState()
    val returning by device.returning.collectAsState()
    val ownEq = if (state.phase == Phase.Connected) state.headset.eq else null
    val range = state.headset.eqRange ?: -10..10
    val full = proEq != null && proUi?.canPreview == true
    val preview = proUi?.preview
    // The sound from before a full-equaliser trial, for the plot: taken when the trial starts, because the page's sound is the trial's while it runs.
    var fullBefore by remember { mutableStateOf<List<ParametricBand>?>(null) }
    var kept by remember { mutableStateOf<Kept?>(null) }

    // Leaving the page puts the person's own sound back.
    DisposableEffect(device, proEq) {
        onDispose {
            device.stop()
            proEq?.stopPreview()
        }
    }
    // Headphones that drop part way cannot be sent anything; when they are back with the trial values still in, the old ones are returned.
    LaunchedEffect(ownEq == null) {
        if (ownEq == null) device.lost() else device.recover(ownEq) { controller.setEq(it) }
    }
    LaunchedEffect(preview == null) { if (preview == null) fullBefore = null }
    LaunchedEffect(kept) {
        if (kept != null) {
            delay(KEPT_NOTE_MS)
            kept = null
        }
    }

    // Add (the card) set the headphones' own bass, mid and treble: it is the person's sound now, so a trial still running must not put the
    // old one back over it, and the page says where it went. With the full equaliser, Add leaves for the Equaliser page instead.
    val added by prompter.added.collectAsState()
    var seen by remember { mutableIntStateOf(added) }
    LaunchedEffect(added) {
        if (added != seen && proEq == null) {
            device.keep()
            kept = Kept.HEADPHONES
        }
        seen = added
    }

    val d = deviceUi
    val now = when {
        preview != null -> HearingNow(preview.code, preview.title, preview.secondsLeft, true, remember(preview.code) { bandsOf(preview.code) } ?: emptyList(), null)
        d != null -> HearingNow(d.code, d.title, d.secondsLeft, false, EqProfiles.deviceBands(d.trial.bass, d.trial.mid, d.trial.treble), remember(d.code) { bandsOf(d.code) })
        else -> null
    }
    val ownValues = ownEq?.let { LibraryHearing.own(it, d, returning) }
    val own = when {
        full -> fullBefore ?: if (preview == null) ownBands(proUi.eq) else null
        ownValues != null -> EqProfiles.deviceBands(ownValues.bass, ownValues.mid, ownValues.treble)
        else -> null
    }
    val putBack: () -> Unit = {
        if (preview != null) proEq?.undoPreview()
        device.putBack()
    }
    val keep: () -> Unit = {
        if (preview != null && proEq != null) {
            proEq.keepPreview { code, title ->
                // A full list of saved sounds asks which one to replace, and that question is on the Equaliser page: the card leads there.
                if (proUi.presets.isFull) {
                    prompter.proposeText(code, source = title, title = title)
                } else {
                    prompter.kept(code, title)?.let {
                        proEq.addProfile(it)
                        kept = Kept.EQUALISER
                    }
                }
            }
        } else if (device.keep() != null) {
            prompter.keptOnHeadphones()
            kept = Kept.HEADPHONES
        }
    }
    val play: (LibraryProfile) -> Unit = { p ->
        kept = null
        when {
            now?.code == p.code -> putBack()
            full -> {
                device.putBack()
                if (proUi.preview == null) fullBefore = ownBands(proUi.eq)
                proEq.startPreview(p.code, p.title)
            }
            ownEq != null -> LibraryHearing.closestOwn(p.code, range)?.let { trial -> device.start(p.code, p.title, trial, ownEq) { controller.setEq(it) } }
            else -> Unit
        }
    }
    return Hearing(
        now = now,
        possible = full || ownEq != null,
        exact = full,
        own = own,
        ownValues = ownValues,
        canSetUpFull = proUi?.status is EqBackendStatus.NeedsSetup && LocalSystemKind.current == SystemKind.Windows,
        connected = state.phase == Phase.Connected,
        kept = kept,
        play = play,
        keep = keep,
        putBack = putBack,
    )
}

/** The title of what is playing on this device, for "Hearing now, on <song>", or null when nothing is. */
@Composable
internal fun playingTitle(controller: HeadsetController): String? {
    val source = if (controller.demo) NowPlayingHub.demoSource ?: remember { demoNowPlaying() } else NowPlayingHub.source
    val info = source?.info?.collectAsState()?.value ?: return null
    return info.title.takeIf { it.isNotBlank() && info.status == PlayStatus.PLAYING }
}

// ---------------------------------------------------------------- the row's button

/**
 * The round button at the start of a row: play, or (on the row that is playing) an ember stop with a ring that runs down with the
 * 30 seconds. One press plays the profile; a press on the playing row puts the person's own sound back.
 */
@Composable
internal fun PlayButton(title: String, playing: Boolean, secondsLeft: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = Ruru.colors
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val fill = animateColorAsState(if (playing) c.eye else if (hovered) c.bark else c.hover, hoverSpec())
    val label = stringResource(if (playing) Res.string.library_hear_stop else Res.string.library_hear, title)
    val touch = !LocalDesk.current
    val still = LocalReduceMotion.current || !playing
    val left by animateFloatAsState(if (playing) secondsLeft / HEAR_SECONDS else 1f, if (still) snap() else tween(1000, easing = LinearEasing))
    val act = Modifier
        .clickable(role = Role.Button, interactionSource = interaction, indication = null, onClick = onClick)
        .hoverable(interaction)
        .semantics { contentDescription = label }
    Box(
        // On a phone the tappable area is at least 48 dp each way; the button is drawn the same size.
        modifier
            .then(if (touch) act.minTouch() else Modifier)
            .pressSpring(interaction)
            .size(PlaySize)
            .focusRing(interaction, Shapes.Pill)
            .clip(Shapes.Pill)
            .fillBehind(fill)
            .then(if (playing) Modifier else Modifier.border(1.dp, c.line, Shapes.Pill))
            .then(if (touch) Modifier else act),
        contentAlignment = Alignment.Center,
    ) {
        val ink = if (playing) c.onEye else c.ink
        Canvas(Modifier.size(PlaySize)) {
            val cx = size.width / 2f
            val cy = size.height / 2f
            if (playing) {
                val inset = 3.dp.toPx()
                drawArc(ink, -90f, 360f * left.coerceIn(0f, 1f), false, Offset(inset, inset), Size(size.width - 2 * inset, size.height - 2 * inset), style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round))
                val w = 3.dp.toPx()
                val h = 10.dp.toPx()
                val gap = 3.dp.toPx()
                drawRoundRect(ink, Offset(cx - gap / 2 - w, cy - h / 2), Size(w, h), CornerRadius(1.dp.toPx()))
                drawRoundRect(ink, Offset(cx + gap / 2, cy - h / 2), Size(w, h), CornerRadius(1.dp.toPx()))
            } else {
                val s = 10.dp.toPx()
                val x = cx + 1.dp.toPx()
                drawPath(
                    Path().apply {
                        moveTo(x - s * 0.4f, cy - s / 2)
                        lineTo(x + s * 0.5f, cy)
                        lineTo(x - s * 0.4f, cy + s / 2)
                        close()
                    },
                    ink,
                )
            }
        }
    }
}

// ---------------------------------------------------------------- the booth

/** The dark ink on the ember panel: the person's own sound, and the words that need more contrast than white gives. */
private val BoothInk = Color(0xFF131112)
private const val BOOTH_POINTS = 96
private const val BOOTH_REACH_DB = 12f

/**
 * The card beside the list: what is playing from the library, drawn against the person's own sound on the ember panel, with Keep it and
 * Put mine back under it. With nothing playing it shows the person's own sound and says what a press on a row's play button does.
 * [row] is the playing profile when the list holds it (for its headphones, its credit and its upvote). Where nothing can play yet the card
 * says what to do about that, and the panel draws the settings in the list ([listed]) instead of a sound of the person's own.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BoothCard(hearing: Hearing, track: String?, row: LibraryProfile?, voted: Boolean, onVote: () -> Unit, listed: List<LibraryProfile> = emptyList(), modifier: Modifier = Modifier) {
    val c = Ruru.colors
    val now = hearing.now
    Column(modifier.deskCard(c).padding(8.dp)) {
        // The top and the foot keep one height whether or not something plays, so the plot between them does not jump when a profile starts.
        Column(Modifier.fillMaxWidth().heightIn(min = 98.dp).padding(start = 12.dp, top = 12.dp, end = 12.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val label = when {
                now != null && track != null -> stringResource(Res.string.booth_hearing_on, track)
                now != null -> stringResource(Res.string.booth_hearing)
                hearing.possible -> stringResource(Res.string.booth_idle_label)
                else -> null
            }
            if (label != null) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Txt(label, Ruru.type.small, c.ink3, Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }, maxLines = 1)
                    if (now != null) Txt(stringResource(Res.string.booth_returns, now.secondsLeft), Ruru.type.small, c.ink2, maxLines = 1)
                }
            }
            val title = when {
                now != null -> now.title
                hearing.possible -> stringResource(Res.string.booth_idle_title)
                hearing.canSetUpFull -> stringResource(Res.string.booth_apo_title)
                else -> stringResource(Res.string.booth_none_title)
            }
            Txt(title, Ruru.type.head, c.ink, Modifier.semantics { heading() }, maxLines = 2)
            if (now != null && row != null) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                    val made = row.headphones
                    val mark = when {
                        made == null -> stringResource(Res.string.library_group_any)
                        row.source == "autoeq" -> stringResource(Res.string.booth_measured_on, made)
                        else -> stringResource(Res.string.eq_profile_made_on, made)
                    }
                    Box(Modifier.clip(RoundedCornerShape(6.dp)).background(c.bark).padding(horizontal = 8.dp, vertical = 3.dp)) { Txt(mark, Ruru.type.small, c.ink2, maxLines = 1) }
                    Txt(creditText(row), Ruru.type.small, c.ink3, maxLines = 1)
                }
            }
        }
        Column(Modifier.fillMaxWidth().weight(1f).heightIn(min = 200.dp).clip(RoundedCornerShape(16.dp)).background(c.eye)) {
            FlowRow(
                Modifier.fillMaxWidth().padding(start = 12.dp, top = 12.dp, end = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                if (now != null) LegendPill(stringResource(if (now.exact) Res.string.booth_legend_this else Res.string.booth_legend_heard), LegendLook.HEARD)
                if (hearing.own != null) LegendPill(stringResource(Res.string.booth_legend_yours), LegendLook.OWN)
                if (now?.full != null) LegendPill(stringResource(Res.string.booth_legend_exact), LegendLook.EXACT)
            }
            val description = now?.let { stringResource(Res.string.booth_curve, it.title) } ?: if (hearing.own != null) stringResource(Res.string.booth_legend_yours) else null
            val lines = remember(listed) { listed.mapNotNull { bandsOf(it.code) } }
            BoothPlot(now?.heard, now?.full, hearing.own, lines, description, Modifier.fillMaxWidth().weight(1f))
            Box(Modifier.fillMaxWidth().height(1.dp).background(c.onEye.copy(alpha = 0.25f)))
            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
                for (name in listOf(Res.string.eq_bass, Res.string.eq_mid, Res.string.eq_treble)) {
                    Txt(stringResource(name), Ruru.type.section, c.onEye, Modifier.weight(1f).padding(horizontal = 4.dp), maxLines = 1, align = androidx.compose.ui.text.style.TextAlign.Center)
                }
            }
        }
        Column(Modifier.fillMaxWidth().heightIn(min = if (hearing.exact) 64.dp else 96.dp).padding(start = 4.dp, top = 12.dp, end = 4.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (now != null) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PrimaryButton(stringResource(Res.string.booth_keep), hearing.keep)
                    QuietButton(stringResource(Res.string.booth_put_back), hearing.putBack)
                    Spacer(Modifier.weight(1f))
                    if (row != null) VotePill(row.votes, voted, onVote)
                }
            }
            val note = hearingNote(hearing)
            val setUp = now == null && !hearing.possible && hearing.canSetUpFull
            val words = note ?: when {
                now != null -> null
                hearing.possible -> stringResource(Res.string.booth_idle_body)
                hearing.canSetUpFull -> setUpFullWords(hearing)
                else -> stringResource(Res.string.booth_none_body)
            }
            if (words != null) {
                Txt(
                    words, if (now == null) Ruru.type.body else Ruru.type.small, if (now == null) c.ink2 else c.ink3,
                    Modifier.widthIn(max = 460.dp).padding(horizontal = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
                    maxLines = if (setUp) 8 else 4,
                )
            }
            val open = LocalOpenEqualiser.current
            if (setUp && open != null) PrimaryButton(stringResource(Res.string.sound_open_eq), open, Modifier.padding(start = 8.dp, bottom = 8.dp))
        }
    }
}

/**
 * What to do where nothing can play yet and Equalizer APO would make any headphones play: how to get it and, with no headphones
 * connected, that some don't need it.
 */
@Composable
internal fun setUpFullWords(hearing: Hearing): String =
    stringResource(Res.string.booth_apo_body) + if (hearing.connected) "" else " " + stringResource(Res.string.booth_apo_own)

/** The one line under the buttons: that a kept profile was saved, or that what is playing is a close match and how to get the exact sound. */
@Composable
private fun hearingNote(hearing: Hearing): String? = when {
    hearing.kept == Kept.EQUALISER -> stringResource(Res.string.booth_kept)
    hearing.kept == Kept.HEADPHONES -> stringResource(Res.string.booth_kept_device)
    hearing.now?.exact == false && hearing.canSetUpFull -> stringResource(Res.string.booth_close_match) + " " + stringResource(Res.string.booth_close_match_apo)
    hearing.now?.exact == false -> stringResource(Res.string.booth_close_match)
    else -> null
}

private enum class LegendLook { HEARD, OWN, EXACT }

/** One name in the plot's legend, drawn the way its line is: white on dark for what plays, dark for the person's own sound, dashed for the exact curve. */
@Composable
private fun LegendPill(text: String, look: LegendLook) {
    val shape = Shapes.Pill
    val ink = if (look == LegendLook.OWN) BoothInk else Color.White
    Row(
        Modifier
            .clip(shape)
            .then(
                when (look) {
                    LegendLook.HEARD -> Modifier.background(BoothInk)
                    LegendLook.OWN -> Modifier.border(1.5.dp, BoothInk, shape)
                    LegendLook.EXACT -> Modifier.background(BoothInk.copy(alpha = 0.35f))
                },
            )
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Canvas(Modifier.size(width = if (look == LegendLook.EXACT) 14.dp else 7.dp, height = 7.dp)) {
            if (look == LegendLook.EXACT) {
                drawLine(ink, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())))
            } else {
                drawCircle(ink)
            }
        }
        Txt(text, Ruru.type.small, ink, maxLines = 1)
    }
}

/**
 * The plot on the ember panel, 20 Hz to 20 kHz across (so Bass, Mid and Treble under it are a third each) and 12 dB up and down:
 * the amber line is no change, the dark line the person's own sound, the white line over slanted lines what is playing, and the
 * dashed white line the profile's own curve when a close match plays in its place. A new profile eases in from the one before.
 * [listed] are thin white lines for the settings in the list, where there is no sound to draw; the plot then says nothing to a screen
 * reader ([description] is null), because the list does.
 */
@Composable
private fun BoothPlot(heard: List<ParametricBand>?, full: List<ParametricBand>?, own: List<ParametricBand>?, listed: List<List<ParametricBand>>, description: String?, modifier: Modifier) {
    val c = Ruru.colors
    val measurer = rememberTextMeasurer()
    val zeroLabel = stringResource(Res.string.booth_zero)
    val labelStyle = Ruru.type.small.copy(color = BoothInk)
    val freqs = remember { EqResponse.logSpaced(BOOTH_POINTS, ProEq.MIN_FREQUENCY_HZ, ProEq.MAX_FREQUENCY_HZ) }
    fun gains(bands: List<ParametricBand>?): FloatArray? = bands?.let { b -> EqResponse(b, 0.0).let { r -> FloatArray(freqs.size) { r.bandsOnlyDb(freqs[it]).toFloat() } } }
    val heardTo = remember(heard) { gains(heard) }
    val fullG = remember(full) { gains(full) }
    val ownG = remember(own) { gains(own) }
    val listedG = remember(listed) { listed.mapNotNull { gains(it) } }
    // What plays eases from the curve before it (from flat, the first time) to the new one.
    val reduce = LocalReduceMotion.current
    var from by remember { mutableStateOf<FloatArray?>(null) }
    var to by remember { mutableStateOf(heardTo) }
    val t = remember { Animatable(1f) }
    LaunchedEffect(heardTo) {
        if (heardTo === to) return@LaunchedEffect
        from = if (heardTo == null) null else to ?: FloatArray(freqs.size)
        to = heardTo
        if (reduce || heardTo == null) t.snapTo(1f) else {
            t.snapTo(0f)
            t.animateTo(1f, tween(Motion.PANEL_IN_MS, easing = Motion.EaseOut))
        }
    }
    Canvas(if (description == null) modifier.clearAndSetSemantics { } else modifier.semantics { contentDescription = description }) {
        val pad = 10.dp.toPx()
        val reach = (size.height / 2f - pad).coerceAtLeast(1f)
        val zero = size.height / 2f
        fun y(db: Float) = zero - (db.coerceIn(-BOOTH_REACH_DB, BOOTH_REACH_DB) / BOOTH_REACH_DB) * reach
        fun line(g: (Int) -> Float) = Path().apply {
            for (i in 0 until BOOTH_POINTS) {
                val x = size.width * i / (BOOTH_POINTS - 1)
                if (i == 0) moveTo(x, y(g(i))) else lineTo(x, y(g(i)))
            }
        }
        val dash = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))
        for (k in 1..2) drawLine(Color.White.copy(alpha = 0.3f), Offset(size.width * k / 3f, 0f), Offset(size.width * k / 3f, size.height), 1.dp.toPx(), pathEffect = dash)
        val a = from
        val b = to
        val k = t.value
        val heardLine = b?.let { target -> line { i -> if (a == null) target[i] else a[i] + (target[i] - a[i]) * k } }
        if (heardLine != null) {
            val under = Path().apply {
                addPath(heardLine)
                lineTo(size.width, size.height)
                lineTo(0f, size.height)
                close()
            }
            clipPath(under) { drawHatch(Color.White.copy(alpha = 0.42f)) }
        }
        drawLine(c.amber, Offset(0f, zero), Offset(size.width, zero), 2.dp.toPx())
        // The words for the amber line go where no curve runs through them: right or left, above the line or below it.
        val text = measurer.measure(zeroLabel, labelStyle, maxLines = 1)
        val side = 12.dp.toPx()
        val drawn = listOfNotNull(b, ownG, fullG) + listedG
        fun free(x: Float, top: Float): Boolean {
            val first = ((x - side) / size.width * (BOOTH_POINTS - 1)).toInt().coerceAtLeast(0)
            val last = ((x + text.size.width + side) / size.width * (BOOTH_POINTS - 1)).toInt().coerceAtMost(BOOTH_POINTS - 1)
            return drawn.none { g ->
                val ys = (first..last).map { y(g[it]) }
                // The curve's own height range over the words, with a hair of room, must miss the words altogether.
                ys.min() < top + text.size.height + 2.dp.toPx() && ys.max() > top - 2.dp.toPx()
            }
        }
        if (text.size.width + 2 * side < size.width) {
            val above = zero - text.size.height - 4.dp.toPx()
            val below = zero + 4.dp.toPx()
            val right = size.width - text.size.width - side
            listOf(Offset(right, above), Offset(right, below), Offset(side, above), Offset(side, below)).firstOrNull { free(it.x, it.y) }?.let { drawText(text, topLeft = it) }
        }
        val round = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        for (g in listedG) drawPath(line { g[it] }, Color.White.copy(alpha = 0.75f), style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        ownG?.let { g -> drawPath(line { g[it] }, BoothInk, style = round) }
        fullG?.let { g -> drawPath(line { g[it] }, Color.White.copy(alpha = 0.9f), style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx())))) }
        if (heardLine != null) drawPath(heardLine, Color.White, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

// ---------------------------------------------------------------- the bar, where there is no room for the booth

/**
 * What is playing, on a phone or a narrow window: its title and the seconds left, Keep it and Put mine back, and the close-match
 * note. It also says, for a few seconds, that a kept profile was saved. It sits under the list, so the row that was pressed stays under
 * the thumb. Nothing is drawn when there is nothing to say.
 */
@Composable
internal fun HearingBar(hearing: Hearing, modifier: Modifier = Modifier) {
    val now = hearing.now
    val note = hearingNote(hearing)
    if (now == null && note == null) return
    val c = Ruru.colors
    val shape = Shapes.Panel
    // In a flat pane section the bar has no box: a hairline above it and the pane's own side padding.
    val flat = LocalPanelStyle.current == PanelStyle.Section
    val soft = c.lineSoft
    Column(
        modifier
            .fillMaxWidth()
            .then(
                if (flat) Modifier.drawBehind { drawRect(soft, Offset.Zero, Size(size.width, 1.dp.toPx())) }.padding(horizontal = if (LocalDesk.current) 20.dp else 16.dp, vertical = 10.dp)
                else Modifier.clip(shape).background(c.bough).border(1.dp, c.line, shape).padding(horizontal = 14.dp, vertical = 10.dp),
            ),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (now != null) {
            val words: @Composable (Modifier) -> Unit = { m ->
                Column(m) {
                    Txt(now.title, Ruru.type.bodyMedium, c.ink, maxLines = 2)
                    Txt(stringResource(Res.string.booth_returns, now.secondsLeft), Ruru.type.small, c.ink3, maxLines = 1)
                }
            }
            val buttons: @Composable () -> Unit = {
                ButtonRow {
                    PrimaryButton(stringResource(Res.string.booth_keep), hearing.keep, small = true)
                    QuietButton(stringResource(Res.string.booth_put_back), hearing.putBack, small = true)
                }
            }
            if (LocalDesk.current) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    words(Modifier.weight(1f).widthIn(min = 80.dp))
                    buttons()
                }
            } else {
                // A phone has no room beside the buttons for the title and the seconds left, so they go above.
                words(Modifier.fillMaxWidth())
                buttons()
            }
        }
        if (note != null) Txt(note, Ruru.type.small, if (hearing.kept != null) c.ink2 else c.ink3, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, maxLines = 4)
    }
}
