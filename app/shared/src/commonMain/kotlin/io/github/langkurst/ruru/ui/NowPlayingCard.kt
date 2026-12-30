@file:OptIn(ExperimentalFoundationApi::class, org.jetbrains.compose.resources.ExperimentalResourceApi::class)

package io.github.langkurst.ruru.ui

import androidx.compose.foundation.Canvas
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.focusable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.MarqueeSpacing
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.animation.animateColorAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.langkurst.ruru.app.HeadsetController
import io.github.langkurst.ruru.core.HeadphoneState
import io.github.langkurst.ruru.core.TransportControl
import io.github.langkurst.ruru.media.FakeNowPlaying
import io.github.langkurst.ruru.media.MediaAction
import io.github.langkurst.ruru.media.NowPlayingAvailability
import io.github.langkurst.ruru.media.NowPlayingClock
import io.github.langkurst.ruru.media.NowPlayingHub
import io.github.langkurst.ruru.media.NowPlayingInfo
import io.github.langkurst.ruru.media.NowPlayingMath
import io.github.langkurst.ruru.media.NowPlayingSource
import io.github.langkurst.ruru.media.PlayStatus
import io.github.langkurst.ruru.ui.pages.LocalSleep
import io.github.langkurst.ruru.ui.pages.LocalSystemKind
import io.github.langkurst.ruru.ui.pages.SystemKind
import io.github.langkurst.ruru.ui.res.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.decodeToImageBitmap
import org.jetbrains.compose.resources.stringResource

// The Now Playing card: the song on this device (title, artist, cover, how far along it is, and the buttons).
// Where the sound comes from is each system's own source (core/session media/NowPlaying.kt); this file only draws.

/** True below [NowPlayingSection] while its card is on screen, so the headphones' own transport row steps aside (QuickWins.kt). */
internal val LocalNowPlayingCardShown = staticCompositionLocalOf { false }

/** Which buttons the card draws: the playing app offers them, or the headphones do. */
internal class CardButtons(val previous: Boolean, val playPause: Boolean, val next: Boolean) {
    val any get() = previous || playPause || next
}

/** The buttons for [info]: those the playing app offers, plus those the headphones list. */
internal fun cardButtons(info: NowPlayingInfo, h: HeadphoneState): CardButtons {
    val s = h.supportedTransportControls
    return CardButtons(
        previous = info.canPrevious || TransportControl.PREVIOUS in s,
        playPause = info.canPlayPause || TransportControl.PLAY in s || TransportControl.PAUSE in s,
        next = info.canNext || TransportControl.NEXT in s,
    )
}

/** What a card button does: the playing app first (faster, and it works with no headphone buttons), the headphones when the app will not take it. */
internal fun pressCardButton(action: MediaAction, source: NowPlayingSource?, controller: HeadsetController) {
    if (source?.control(action) == true) return
    controller.transport(
        when (action) {
            MediaAction.PLAY -> TransportControl.PLAY
            MediaAction.PAUSE -> TransportControl.PAUSE
            MediaAction.NEXT -> TransportControl.NEXT
            MediaAction.PREVIOUS -> TransportControl.PREVIOUS
        },
    )
}

/**
 * Where the old now playing panel was drawn: the card for what plays on this device when there is something,
 * or the one line that says why not (Android wants access, an iPhone or Mac cannot see other apps), then the
 * headphones' own panel (volume, and buttons when there is no card).
 */
@Composable
internal fun NowPlayingSection(h: HeadphoneState, controller: HeadsetController, modifier: Modifier = Modifier, playerBar: Boolean = false, volume: Boolean = true) {
    val system = LocalSystemKind.current
    val demo = controller.demo
    val source: NowPlayingSource? = if (demo) NowPlayingHub.demoSource ?: remember { demoNowPlaying() } else NowPlayingHub.source
    LaunchedEffect(source) { source?.start() }
    val live = source?.info?.collectAsState()?.value
    val availability = source?.availability?.collectAsState()?.value ?: NowPlayingAvailability.NotPossible
    val sleepInfo = if (system == SystemKind.IPhone) sleepSoundInfo() else null
    val info = live ?: sleepInfo

    if (info != null && playerBar) {
        // The player bar along the bottom of the window shows the song and has the buttons, so the card steps aside.
    } else if (info != null) {
        NowPlayingCard(
            info, cardButtons(info, h), { pressCardButton(it, if (info === sleepInfo) null else source, controller) }, modifier,
            onSeek = if (info === sleepInfo || source == null || !info.canSeek) null else { ms -> source.seek(ms) },
        )
    } else if (availability == NowPlayingAvailability.NeedsAccess) {
        AccessPanel(onAllow = { source?.requestAccess() }, modifier)
    } else if (availability == NowPlayingAvailability.NotPossible && (system == SystemKind.IPhone || system == SystemKind.Mac)) {
        Txt(
            stringResource(if (system == SystemKind.IPhone) Res.string.np_note_ios else Res.string.np_note_mac),
            Ruru.type.small, Ruru.colors.ink3,
            if (LocalPanelStyle.current == PanelStyle.Section) modifier.padding(horizontal = sectionSide(), vertical = 12.dp) else modifier.padding(horizontal = 4.dp),
        )
    }
    // [volume] is off where the player bar has the volume and the page shows it on the dial.
    if (volume) CompositionLocalProvider(LocalNowPlayingCardShown provides (info != null || playerBar)) { NowPlayingPanel(h, controller) }
}

/** The track demo mode shows (and the snapshots): a made-up song, playing, 1:14 in. */
internal fun demoNowPlaying(): NowPlayingSource = FakeNowPlaying(
    NowPlayingInfo(
        title = "Evening Walk",
        artist = "Wubwob Demo",
        album = "Quiet Hours",
        status = PlayStatus.PLAYING,
        positionMs = 74_000,
        durationMs = 213_000,
        app = "demo",
        canSeek = true,
    ),
)

@Composable
private fun AccessPanel(onAllow: () -> Unit, modifier: Modifier) {
    val c = Ruru.colors
    Panel(null, modifier) {
        Txt(stringResource(Res.string.np_access_text), Ruru.type.body, c.ink2)
        Spacer(Modifier.height(10.dp))
        QuietButton(stringResource(Res.string.np_access_button), onAllow)
    }
}

/** Ruru's own sleep sounds, on the iPhone, where no other app's playback can be read: a night with sounds running. */
@Composable
private fun sleepSoundInfo(): NowPlayingInfo? {
    val sleep = LocalSleep.current ?: return null
    val session = sleep.engine.session.collectAsState().value
    val running = session as? io.github.langkurst.ruru.sleep.SleepSessionState.Running ?: return null
    val now = sleep.nowMillis()
    if (!running.hasSounds || running.phaseAt(now) == io.github.langkurst.ruru.sleep.SleepPhase.TIMER_ONLY || running.isOver(now)) return null
    val names = running.plan.layers.map { sleepSoundName(it.soundId) }
    return NowPlayingInfo(
        title = names.joinToString(" + "),
        artist = stringResource(Res.string.np_sleep_artist),
        status = PlayStatus.PLAYING,
        positionMs = (now - running.timeline.startedAtMillis).coerceAtLeast(0L),
        durationMs = running.timeline.durationMillis,
        app = "ruru-sleep",
        canPlayPause = false,
        canNext = false,
        canPrevious = false,
    )
}

@Composable
private fun sleepSoundName(id: String): String {
    val sound = io.github.langkurst.ruru.sleep.sound.SleepSound.fromStoredId(id) ?: return id
    return stringResource(
        when (sound) {
            io.github.langkurst.ruru.sleep.sound.SleepSound.WHITE_NOISE -> Res.string.sleep_sound_white
            io.github.langkurst.ruru.sleep.sound.SleepSound.PINK_NOISE -> Res.string.sleep_sound_pink
            io.github.langkurst.ruru.sleep.sound.SleepSound.BROWN_NOISE -> Res.string.sleep_sound_brown
            io.github.langkurst.ruru.sleep.sound.SleepSound.RAIN -> Res.string.sleep_sound_rain
            io.github.langkurst.ruru.sleep.sound.SleepSound.HEAVY_RAIN -> Res.string.sleep_sound_heavy_rain
            io.github.langkurst.ruru.sleep.sound.SleepSound.OCEAN -> Res.string.sleep_sound_ocean
            io.github.langkurst.ruru.sleep.sound.SleepSound.STREAM -> Res.string.sleep_sound_stream
            io.github.langkurst.ruru.sleep.sound.SleepSound.WIND -> Res.string.sleep_sound_wind
            io.github.langkurst.ruru.sleep.sound.SleepSound.FIRE -> Res.string.sleep_sound_fire
            io.github.langkurst.ruru.sleep.sound.SleepSound.FAN -> Res.string.sleep_sound_fan
        },
    )
}

// ---------------------------------------------------------------- the card

/** The card itself: cover, title and artist, the progress bar with the times, and the buttons. Draws what it is given; [onAction] does the work. */
@Composable
internal fun NowPlayingCard(
    info: NowPlayingInfo,
    buttons: CardButtons,
    onAction: (MediaAction) -> Unit,
    modifier: Modifier = Modifier,
    /** Asks the playing app for a new position (milliseconds); true when it was sent. Null (or an app that cannot seek) leaves the bar a plain line. */
    onSeek: ((Long) -> Boolean)? = null,
) {
    val c = Ruru.colors
    val desk = LocalDesk.current
    val art = rememberArt(info)
    // In a flat pane section (the wide Sound page) the card is a heading and a flat row: a 44dp cover, two lines, small square buttons.
    val flat = LocalPanelStyle.current == PanelStyle.Section
    Panel(if (flat) stringResource(Res.string.sound_np_heading) else null, modifier.testTag("now-playing-card")) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Cover(art, Modifier.size(if (flat) 44.dp else if (desk) 72.dp else 64.dp))
            Spacer(Modifier.width(if (flat) 12.dp else 14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                MarqueeText(info.title, Ruru.type.bodyMedium, c.ink, Modifier.fillMaxWidth().testTag("now-playing-title"))
                val line = listOf(info.artist, info.album).filter { it.isNotBlank() }.joinToString(if (flat) " · " else "  ·  ")
                if (line.isNotEmpty()) MarqueeText(line, if (flat) Ruru.type.small else Ruru.type.body, if (flat) c.ink3 else c.ink2, Modifier.fillMaxWidth())
            }
            if (desk && buttons.any) {
                Spacer(Modifier.width(16.dp))
                ButtonRow(info, buttons, onAction)
            }
        }
        if (info.positionMs != null) {
            // A scrubbable bar has a taller grip around its 4 dp line, so the gap above it is shorter by the same amount.
            Spacer(Modifier.height(if (onSeek != null && info.canSeek && (info.durationMs ?: 0L) > 0L) (if (flat) 6.dp else 5.dp) else 12.dp))
            Progress(info, onSeek)
        }
        if (!desk && buttons.any) {
            Spacer(Modifier.height(10.dp))
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { ButtonRow(info, buttons, onAction) }
        }
    }
}

/** A line that scrolls sideways only while it is too long for its space (a short one stays still). With reduced motion it is cut with an ellipsis instead. */
@Composable
internal fun MarqueeText(text: String, style: TextStyle, color: Color, modifier: Modifier = Modifier) {
    if (LocalReduceMotion.current) {
        Txt(text, style, color, modifier, maxLines = 1)
        return
    }
    BasicText(
        text = text,
        modifier = modifier.basicMarquee(iterations = Int.MAX_VALUE, initialDelayMillis = 1_500, repeatDelayMillis = 1_500, spacing = MarqueeSpacing(32.dp), velocity = 30.dp),
        style = style.copy(color = color),
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Clip,
    )
}

/** The cover decoded once for this track (off the UI thread) and dropped when the track changes. */
@Composable
internal fun rememberArt(info: NowPlayingInfo): ImageBitmap? {
    val key = info.artKey
    val bytes = info.art
    val shown = remember(key) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(key) {
        shown.value = if (key == null || bytes == null) null else withContext(Dispatchers.Default) { runCatching { bytes.decodeToImageBitmap() }.getOrNull() }
    }
    return shown.value
}

@Composable
internal fun Cover(art: ImageBitmap?, modifier: Modifier) {
    val c = Ruru.colors
    val shape = if (LocalPanelStyle.current == PanelStyle.Section) RoundedCornerShape(6.dp) else RoundedCornerShape(8.dp)
    Box(
        modifier.clip(shape)
            .then(if (LocalPanelStyle.current == PanelStyle.Section) Modifier.background(c.bark) else Modifier.background(Brush.linearGradient(listOf(c.bark, c.line))))
            .border(1.dp, c.line, shape),
        contentAlignment = Alignment.Center,
    ) {
        if (art != null) {
            Image(art, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop, filterQuality = FilterQuality.Medium)
        } else {
            Canvas(Modifier.size(if (LocalPanelStyle.current == PanelStyle.Section) 22.dp else 26.dp)) { drawNote(c.ink3) }
        }
    }
}

private fun DrawScope.drawNote(colour: Color) {
    val s = size.width / 16f
    val stroke = Stroke(1.6f * s, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val stem = Path().apply {
        moveTo(11f * s, 11.5f * s)
        lineTo(11f * s, 2.5f * s)
        lineTo(14f * s, 4.2f * s)
    }
    drawPath(stem, colour, style = stroke)
    drawOval(colour, Offset(4f * s, 10f * s), Size(7f * s, 5f * s))
}

// ---------------------------------------------------------------- progress

/**
 * The bar and the two times. One clock drives them, and only while the song is playing and the window draws frames.
 *
 * With [onSeek] (the playing app can take a new position) the bar can be grabbed like a slider: a press puts the playhead under
 * the finger at once, it follows the pointer exactly, the times show the time it points at, and letting go asks the app for that position
 * ([onSeek] answers false when it could not). A tap seeks too. The bar is read only while drawing, so none of this composes the card again.
 * Without it the bar is the plain 4 dp line it always was, and nothing says why.
 */
@Composable
internal fun Progress(info: NowPlayingInfo, onSeek: ((Long) -> Boolean)?) {
    val c = Ruru.colors
    var widthPx by remember { mutableIntStateOf(0) }
    val now = rememberNowMs(info, widthPx)
    val durationMs = info.durationMs ?: 0L
    val hasLength = durationMs > 0L
    val seekable = onSeek != null && info.canSeek && hasLength
    val scope = rememberCoroutineScope()
    val scrub = remember { Scrub(0f) }
    val dragMs = remember { mutableLongStateOf(0L) }
    // True from letting go until the app's new position arrives, so the bar stays where it was dropped.
    var holding by remember { mutableStateOf(false) }
    val seek by rememberUpdatedState(onSeek)
    LaunchedEffect(info) { holding = false }
    LaunchedEffect(holding) {
        if (holding) {
            delay(SEEK_HOLD_MS)
            holding = false
        }
    }
    fun msAt(f: Float) = (f.toDouble() * durationMs).toLong().coerceIn(0L, durationMs)
    scrub.onGrab = { f -> holding = false; dragMs.longValue = msAt(f) }
    scrub.onMove = { f -> dragMs.longValue = msAt(f) }
    scrub.onRelease = { f ->
        val ms = msAt(f)
        dragMs.longValue = ms
        holding = true
        if (seek?.invoke(ms) != true) holding = false
    }
    scrub.onAbort = { holding = false }
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val focused by interaction.collectIsFocusedAsState()
    val grabbed = scrub.grabbed.value
    val reduce = LocalReduceMotion.current
    val thumbAlpha = animateFloatAsState(
        if (seekable && (hovered || focused || grabbed)) 1f else 0f,
        if (reduce) snap() else tween(Motion.FAST_MS, easing = Motion.EaseOut),
    )
    val elapsed by remember(info) {
        derivedStateOf { NowPlayingMath.format(if (scrub.grabbed.value || holding) dragMs.longValue else NowPlayingMath.positionAt(info, now.value) ?: 0L) }
    }
    val remainingMs by remember(info) {
        derivedStateOf {
            if (scrub.grabbed.value || holding) (durationMs - dragMs.longValue).coerceAtLeast(0L) else NowPlayingMath.remainingAt(info, now.value)
        }
    }
    val remaining = remainingMs?.let(NowPlayingMath::formatRemaining).orEmpty()
    // Between a minute and an hour left, "11 min left" says it in words when the row has room for it (see the flat row below).
    val minutesLeft = remainingMs?.takeIf { it in 60_000L..3_599_999L }?.let { (it / 60_000L).toInt() }
    val minutesText = minutesLeft?.let { stringResource(Res.string.np_minutes_left, it) }
    val measurer = rememberTextMeasurer()
    val desk = LocalDesk.current
    val hoverX = remember { mutableFloatStateOf(-1f) }
    val tipStyle = Ruru.type.monoSmall.copy(color = c.night)
    val description = stringResource(Res.string.np_progress_description, elapsed, NowPlayingMath.format(durationMs))
    val flat = LocalPanelStyle.current == PanelStyle.Section
    // The bar itself; [m] says how wide it is.
    @Composable
    fun Bar(m: Modifier) {
        val track = c.line
        val fill = if (flat) c.ink2 else c.ink
        val thumbR = with(LocalDensity.current) { 6.dp.toPx() }
        fun jumpTo(ms: Long) {
            val to = ms.coerceIn(0L, durationMs)
            dragMs.longValue = to
            if (seek?.invoke(to) == true) holding = true
        }
        Box(
            m
                .height(if (seekable) (if (flat && desk) 32.dp else 18.dp) else if (flat) 10.dp else 4.dp)
                .onSizeChanged { widthPx = it.width }
                .then(
                    if (seekable) {
                        Modifier
                            .hoverable(interaction)
                            .then(
                                if (flat && desk) {
                                    // Where the pointer is over the bar, for the time tip.
                                    Modifier.pointerInput(Unit) {
                                        awaitPointerEventScope {
                                            while (true) {
                                                val e = awaitPointerEvent()
                                                hoverX.floatValue = if (e.type == PointerEventType.Exit) -1f else e.changes.firstOrNull()?.position?.x ?: -1f
                                            }
                                        }
                                    }
                                } else {
                                    Modifier
                                },
                            )
                            .focusable(true, interaction)
                            .scrubInput(scrub, scope, enabled = true, vertical = false, inset = thumbR, label = "progress")
                            .onKeyEvent { e ->
                                if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                                val here = if (scrub.grabbed.value || holding) dragMs.longValue else NowPlayingMath.positionAt(info, NowPlayingClock.nowMs()) ?: 0L
                                when (e.key) {
                                    Key.DirectionLeft, Key.DirectionDown -> { jumpTo(here - SEEK_KEY_MS); true }
                                    Key.DirectionRight, Key.DirectionUp -> { jumpTo(here + SEEK_KEY_MS); true }
                                    else -> false
                                }
                            }
                    } else {
                        Modifier
                    },
                )
                .semantics {
                    contentDescription = description
                    progressBarRangeInfo = ProgressBarRangeInfo(NowPlayingMath.progressAt(info, now.value) ?: 0f, 0f..1f)
                    if (seekable) setProgress { target -> jumpTo((target.toDouble() * durationMs).toLong()); true }
                }
                // Read in the draw step only: the bar moves without the card being composed again.
                .drawBehind {
                    if (flat) {
                        // A phone's time track is evenly spaced ticks: the ones played in ink-2, the rest in the rest tick colour (3:1 on night).
                        val inset = if (seekable) thumbR else 1.dp.toPx()
                        val left = inset
                        val right = size.width - inset
                        val f = if (seekable && (scrub.grabbed.value || holding)) scrub.fraction.floatValue else NowPlayingMath.progressAt(info, now.value) ?: 0f
                        // On a computer the played part is an ember bar with slanted light lines, as on the website.
                        if (desk) drawPlayed(c, left, right, left + (right - left) * f, 8.dp.toPx())
                        val count = if (desk) 0 else ((right - left) / TICK_PITCH_DP.dp.toPx()).toInt().coerceAtLeast(2) + 1
                        val tickH = 8.dp.toPx()
                        val y = size.height / 2f
                        val stroke = 1.5.dp.toPx()
                        for (i in 0 until count) {
                            val at = i / (count - 1).toFloat()
                            val x = left + (right - left) * at
                            drawLine(if (at <= f) c.ink2 else c.tickRest, Offset(x, y - tickH / 2), Offset(x, y + tickH / 2), stroke, StrokeCap.Round)
                        }
                        if (seekable) {
                            val px = left + (right - left) * f
                            val a = thumbAlpha.value
                            if (a > 0f) drawCircle(c.ink.copy(alpha = c.ink.alpha * a), thumbR * (0.6f + 0.4f * a) * (if (desk) 1.2f else 1f), Offset(px, y))
                            // The time under the pointer, in a small ink chip above the ticks (a computer only).
                            val hx = hoverX.floatValue
                            if (desk && hx >= 0f && !scrub.grabbed.value) {
                                val at = ((hx - left) / (right - left)).coerceIn(0f, 1f)
                                val label = measurer.measure(NowPlayingMath.format(msAt(at)), tipStyle, maxLines = 1)
                                val pad = 5.dp.toPx()
                                val w = label.size.width + 2 * pad
                                val chipH = label.size.height + 2 * 1.dp.toPx()
                                val cx = (left + (right - left) * at - w / 2f).coerceIn(0f, size.width - w)
                                drawRoundRect(c.ink, Offset(cx, 0f), Size(w, chipH), CornerRadius(4.dp.toPx()))
                                drawText(label, topLeft = Offset(cx + pad, 1.dp.toPx()))
                            }
                        }
                        return@drawBehind
                    }
                    val h = (if (flat) 2.dp else 4.dp).toPx()
                    val y = size.height / 2f
                    val corner = CornerRadius(h / 2f)
                    if (!seekable) {
                        val f = NowPlayingMath.progressAt(info, now.value) ?: 0f
                        drawRoundRect(track, Offset.Zero, Size(size.width, size.height), corner)
                        clipRect(right = size.width * f) { drawRoundRect(fill, Offset.Zero, Size(size.width, size.height), corner) }
                        return@drawBehind
                    }
                    val f = if (scrub.grabbed.value || holding) scrub.fraction.floatValue else NowPlayingMath.progressAt(info, now.value) ?: 0f
                    val left = thumbR
                    val right = size.width - thumbR
                    val x = left + (right - left) * f
                    drawRoundRect(track, Offset(0f, y - h / 2), Size(size.width, h), corner)
                    drawRoundRect(fill, Offset(0f, y - h / 2), Size(x.coerceAtLeast(h), h), corner)
                    val a = thumbAlpha.value
                    if (a > 0f) drawCircle(c.ink.copy(alpha = c.ink.alpha * a), thumbR * (0.6f + 0.4f * a), Offset(x, y))
                },
        )
    }
    if (flat) {
        // One row, as in the mock-up: the time, the bar, the time left, all in mono 11sp. "11 min left" replaces "-11:02" only if the bar keeps 120dp.
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val wide = minutesText != null && with(LocalDensity.current) {
                val words = measurer.measure(minutesText, Ruru.type.monoSmall, maxLines = 1).size.width.toDp()
                val clock = measurer.measure(elapsed, Ruru.type.monoSmall, maxLines = 1).size.width.toDp()
                clock + words + 20.dp + MIN_BAR_DP.dp <= maxWidth
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Txt(elapsed, Ruru.type.monoSmall, c.ink3, maxLines = 1)
                Spacer(Modifier.width(10.dp))
                if (hasLength) Bar(Modifier.weight(1f)) else Spacer(Modifier.weight(1f))
                Spacer(Modifier.width(10.dp))
                if (hasLength) Txt(if (wide) minutesText!! else remaining, Ruru.type.monoSmall, c.ink3, maxLines = 1)
            }
        }
        return
    }
    if (hasLength) {
        Bar(Modifier.fillMaxWidth())
        if (!seekable) Spacer(Modifier.height(6.dp))
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Txt(elapsed, Ruru.type.mono, c.ink2, maxLines = 1)
        Spacer(Modifier.weight(1f))
        if (hasLength) Txt(remaining, Ruru.type.mono, c.ink2, maxLines = 1)
    }
}

/** The distance between ticks on the time track, and the least width the track keeps when the time left is written in words. */
private const val TICK_PITCH_DP = 5
private const val MIN_BAR_DP = 120
private const val SEEK_HOLD_MS = 1_500L
private const val SEEK_KEY_MS = 5_000L

/**
 * The one clock for the card's bar and times: milliseconds on [NowPlayingClock]. While the song plays it
 * wakes for the next whole second of the times or the next pixel of the bar, whichever comes first, and then
 * waits for a frame to be drawn, so it stops by itself when the window is hidden. Paused or stopped, it does not run.
 */
@Composable
private fun rememberNowMs(info: NowPlayingInfo, widthPx: Int): State<Long> {
    val now = remember { mutableLongStateOf(NowPlayingClock.nowMs()) }
    val reduceMotion = LocalReduceMotion.current
    LaunchedEffect(info, reduceMotion) {
        now.longValue = NowPlayingClock.nowMs()
        while (info.playing && info.positionMs != null && info.rate > 0f) {
            val position = NowPlayingMath.positionAt(info, NowPlayingClock.nowMs()) ?: break
            val toSecond = 1_000L - position % 1_000L
            val perPixel = info.durationMs?.takeIf { it > 0L }?.let { it / widthPx.coerceAtLeast(200) } ?: 1_000L
            val mediaMs = if (reduceMotion) toSecond else minOf(toSecond, perPixel.coerceAtLeast(33L))
            delay((mediaMs / info.rate).toLong().coerceIn(16L, 1_000L) + 1L)
            withFrameNanos { }
            now.longValue = NowPlayingClock.nowMs()
        }
    }
    return now
}

// ---------------------------------------------------------------- buttons

@Composable
private fun ButtonRow(info: NowPlayingInfo, buttons: CardButtons, onAction: (MediaAction) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(if (LocalPanelStyle.current == PanelStyle.Section) 4.dp else 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (buttons.previous) CardButton(CardGlyph.Previous, stringResource(Res.string.transport_previous)) { onAction(MediaAction.PREVIOUS) }
        if (buttons.playPause) {
            val pausing = info.playing
            CardButton(
                if (pausing) CardGlyph.Pause else CardGlyph.Play,
                stringResource(if (pausing) Res.string.transport_pause else Res.string.transport_play),
            ) { onAction(if (pausing) MediaAction.PAUSE else MediaAction.PLAY) }
        }
        if (buttons.next) CardButton(CardGlyph.Next, stringResource(Res.string.transport_next)) { onAction(MediaAction.NEXT) }
    }
}

internal enum class CardGlyph { Previous, Play, Pause, Next }

@Composable
private fun CardButton(glyph: CardGlyph, label: String, onClick: () -> Unit) {
    val c = Ruru.colors
    // In a flat pane section the buttons are 28dp squares with 6dp corners and an ink-2 glyph.
    val flat = LocalPanelStyle.current == PanelStyle.Section
    val shape = if (flat) Shapes.Row else Shapes.Pill
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val pressed by interaction.collectIsPressedAsState()
    val bg = animateColorAsState(if (hovered || pressed) c.bark else if (flat) Color.Transparent else c.bough, hoverSpec())
    val drawn = if (flat) (if (LocalDesk.current) 28.dp else 40.dp) else 32.dp
    // On a phone the tap area is 48dp (the drawn button stays 40dp inside it).
    Box(
        Modifier
            .size(maxOf(drawn, if (LocalDesk.current) 0.dp else 48.dp))
            .clickable(role = Role.Button, interactionSource = interaction, indication = null, onClick = onClick)
            .hoverable(interaction)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(drawn)
                .focusRing(interaction, shape)
                .clip(shape)
                .fillBehind(bg)
                .border(1.dp, c.line, shape),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.size(if (flat) (if (LocalDesk.current) 12.dp else 14.dp) else 16.dp)) { drawCardGlyph(glyph, if (flat) c.ink2 else c.ink) }
        }
    }
}

internal fun DrawScope.drawCardGlyph(glyph: CardGlyph, colour: Color) {
    val s = size.width / 16f
    val round = Stroke(1.5f * s, cap = StrokeCap.Round, join = StrokeJoin.Round)
    fun triangle(x0: Float, x1: Float) {
        val p = Path().apply {
            moveTo(x0 * s, 2.5f * s)
            lineTo(x1 * s, 8f * s)
            lineTo(x0 * s, 13.5f * s)
            close()
        }
        drawPath(p, colour)
        drawPath(p, colour, style = round)
    }
    fun bar(x: Float, w: Float) = drawRoundRect(colour, Offset(x * s, 3f * s), Size(w * s, 10f * s), CornerRadius(w * s / 3f))
    when (glyph) {
        CardGlyph.Play -> triangle(4f, 13f)
        CardGlyph.Pause -> {
            bar(3.5f, 3f)
            bar(9.5f, 3f)
        }
        CardGlyph.Next -> {
            triangle(2.5f, 11f)
            bar(12f, 1.8f)
        }
        CardGlyph.Previous -> {
            triangle(13.5f, 5f)
            bar(2.2f, 1.8f)
        }
    }
}
