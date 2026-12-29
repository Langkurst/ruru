package io.github.langkurst.ruru.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.langkurst.ruru.app.HeadsetController
import io.github.langkurst.ruru.core.HeadphoneState
import io.github.langkurst.ruru.core.PlaybackState
import io.github.langkurst.ruru.media.MediaAction
import io.github.langkurst.ruru.media.NowPlayingHub
import io.github.langkurst.ruru.ui.res.*
import org.jetbrains.compose.resources.stringResource

/** The height of the player bar. The buttons and the time track stack in the middle of it. */
private val PlayerBarHeight = 84.dp

/** Under this width (a phone) the bar is one slim row: cover, words and buttons. */
private val CompactWidth = 560.dp
private val CompactHeight = 64.dp

/** Below this width the volume steps aside, so the title and the buttons keep their room. */
private val VolumeMinWidth = 720.dp

/**
 * The player bar along the bottom of every computer page (and over the bottom tabs of a phone's other pages): the cover, the title and
 * artist, previous, play or pause and next, the time track, and the volume. It is the one place to stop the music, whatever page is open.
 *
 * The buttons go the same way as the Now playing card's: the playing app first, and the headphones' own transport (only the buttons they
 * list) when the app will not take it. Nothing is drawn when there is nothing to show: no song and no buttons or volume from the headphones.
 */
@Composable
internal fun PlayerBar(h: HeadphoneState, controller: HeadsetController, modifier: Modifier = Modifier) {
    val source = if (controller.demo) NowPlayingHub.demoSource ?: remember { demoNowPlaying() } else NowPlayingHub.source
    LaunchedEffect(source) { source?.start() }
    val info = source?.info?.collectAsState()?.value
    val own = transportButtons(h)
    if (info == null && !own.any && !hasVolume(h)) return
    val c = Ruru.colors
    val buttons = if (info != null) cardButtons(info, h) else CardButtons(own.previous, own.playPause, own.next)
    val playing = info?.playing ?: (h.playback?.state == PlaybackState.PLAYING)
    val press: (MediaAction) -> Unit = { pressCardButton(it, source, controller) }
    val label = stringResource(Res.string.player_label)
    CompositionLocalProvider(LocalPanelStyle provides PanelStyle.Section) {
        val desk = LocalDesk.current
        BoxWithConstraints(
            // On a computer it is a card under the page's cards; on a phone a strip with a hairline over it.
            modifier
                .then(if (desk) Modifier.padding(start = DeskMargin, end = DeskMargin, top = 6.dp, bottom = 16.dp) else Modifier)
                .fillMaxWidth()
                .testTag("player-bar")
                .semantics { contentDescription = label }
                .then(if (desk) Modifier.deskCard(c) else Modifier.drawBehind { drawRect(c.line, Offset.Zero, Size(size.width, 1.dp.toPx())) }),
        ) {
            MusicWaves(playing)
            val showVolume = hasVolume(h) && maxWidth >= VolumeMinWidth
            val compact = maxWidth < CompactWidth
            @Composable
            fun Buttons() {
                if (!buttons.any) return
                Row(horizontalArrangement = Arrangement.spacedBy(if (compact) 0.dp else 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (buttons.previous) DockButton(CardGlyph.Previous, stringResource(Res.string.transport_previous), false) { press(MediaAction.PREVIOUS) }
                    if (buttons.playPause) {
                        DockButton(
                            if (playing) CardGlyph.Pause else CardGlyph.Play,
                            stringResource(if (playing) Res.string.transport_pause else Res.string.transport_play),
                            true,
                        ) { press(if (playing) MediaAction.PAUSE else MediaAction.PLAY) }
                    }
                    if (buttons.next) DockButton(CardGlyph.Next, stringResource(Res.string.transport_next), false) { press(MediaAction.NEXT) }
                }
            }
            @Composable
            fun Words(modifier: Modifier) {
                Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (info != null) {
                        MarqueeText(info.title, Ruru.type.bodyMedium, c.ink, Modifier.fillMaxWidth().testTag("player-title"))
                        val line = listOf(info.artist, info.album).filter { it.isNotBlank() }.joinToString(" · ")
                        if (line.isNotEmpty()) MarqueeText(line, Ruru.type.small, c.ink3, Modifier.fillMaxWidth())
                    } else {
                        Txt(stringResource(Res.string.player_nothing), Ruru.type.body, c.ink3, Modifier.testTag("player-title"), maxLines = 1)
                    }
                }
            }
            // A new song's cover fades in over 180ms (100ms with reduced motion). The fade is an opacity read while drawing.
            @Composable
            fun CoverArt(size: androidx.compose.ui.unit.Dp) {
                val reduce = LocalReduceMotion.current
                val key = info?.artKey ?: info?.trackKey
                val fade = remember { androidx.compose.animation.core.Animatable(0f) }
                LaunchedEffect(key) {
                    fade.snapTo(0f)
                    fade.animateTo(1f, Motion.out(if (reduce) Motion.REDUCED_FADE_MS else Motion.BASE_MS))
                }
                Box(Modifier.graphicsLayer { alpha = fade.value }) {
                    Cover(if (info != null) rememberArt(info) else null, Modifier.size(size))
                }
            }
            if (compact) {
                // A phone: cover, words and the three buttons on one row. The time track and the volume stay on the Headphones tab.
                Row(Modifier.fillMaxWidth().height(CompactHeight).padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    CoverArt(40.dp)
                    Spacer(Modifier.width(12.dp))
                    Words(Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    Buttons()
                }
            } else {
                Row(Modifier.fillMaxWidth().height(PlayerBarHeight).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        CoverArt(52.dp)
                        Spacer(Modifier.width(12.dp))
                        Words(Modifier.weight(1f))
                    }
                    Column(Modifier.weight(1.5f).padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Buttons()
                        if (info?.positionMs != null) {
                            Spacer(Modifier.height(6.dp))
                            val seek: ((Long) -> Boolean)? = if (!info.canSeek) null else { ms -> source?.seek(ms) == true }
                            Box(Modifier.widthIn(max = 520.dp)) { Progress(info, seek) }
                        }
                    }
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                        if (showVolume) VolumeRow(h, controller, Modifier.widthIn(max = 240.dp), inline = true)
                    }
                }
            }
        }
    }
}

/** A round transport button: the play button is an ink pill with a night glyph (the one action the bar expects), the others are outlined. */
@Composable
private fun DockButton(glyph: CardGlyph, label: String, primary: Boolean, onClick: () -> Unit) {
    val c = Ruru.colors
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val drawn = if (primary) 36.dp else 30.dp
    val fill = animateColorAsState(
        when {
            primary -> if (hovered) c.ink.copy(alpha = c.ink.alpha * 0.88f) else c.ink
            hovered -> c.bark
            else -> androidx.compose.ui.graphics.Color.Transparent
        },
        hoverSpec(),
    )
    Box(
        Modifier
            .size(maxOf(drawn, if (LocalDesk.current) 40.dp else 48.dp))
            .clickable(role = Role.Button, interactionSource = interaction, indication = null, onClick = onClick)
            .hoverable(interaction)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(drawn)
                .pressSpring(interaction)
                .focusRing(interaction, Shapes.Pill, outside = primary)
                .clip(Shapes.Pill)
                .fillBehind(fill)
                .then(if (primary) Modifier else Modifier.border(1.dp, c.ink4, Shapes.Pill)),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.size(if (primary) 16.dp else 14.dp)) { drawCardGlyph(glyph, if (primary) c.night else c.ink2) }
        }
    }
}
