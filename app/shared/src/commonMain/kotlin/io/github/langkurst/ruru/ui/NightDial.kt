package io.github.langkurst.ruru.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import io.github.langkurst.ruru.app.AppState
import io.github.langkurst.ruru.app.HeadsetController
import io.github.langkurst.ruru.core.NoiseSettings
import io.github.langkurst.ruru.ui.res.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.decodeToImageBitmap
import org.jetbrains.compose.resources.stringResource
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/*
 * Ruru on the noise dial: the same scene as the website's (art/night). The room is eleven pictures, one for each noise level, and two neighbours are
 * blended while the dial turns, so the light on the floor follows it. The amber ring is the volume and is drawn here, because it moves on its own.
 */

/** The dial turns 270 degrees clockwise from the lower left. Degrees here run clockwise from three o'clock, as Compose draws them. */
internal const val DIAL_START = 135f
internal const val DIAL_SWEEP = 270f

/** The place on the dial (0 to 1) of an angle in degrees; an angle in the gap at the bottom counts as the nearer end. */
internal fun dialFraction(angle: Float): Float {
    val a = ((angle - DIAL_START) % 360f + 360f) % 360f
    return if (a <= DIAL_SWEEP) a / DIAL_SWEEP else if (a > DIAL_SWEEP + (360f - DIAL_SWEEP) / 2f) 0f else 1f
}

/** The shortest way round between two angles, so passing the gap never jumps from one end to the other. */
internal fun dialTurn(from: Float, to: Float): Float {
    val d = to - from
    return d - 360f * (d / 360f).roundToInt()
}

/** Where the scene sits in a card: the picture is as high as it can be with its knob and its whole ring in view. The parts are measured on the picture. */
internal class DialRoom(size: Size) {
    val height = min(size.height / 0.80f, size.width * 0.94f / (2 * OUTER) * PIC_H / PIC_W)
    val width = height * PIC_W / PIC_H
    val left = (size.width - width) / 2f
    val top = ((size.height - height * 0.80f) / 2f).coerceAtLeast(0f)
    val centre = Offset(size.width / 2f, top + height * RING_Y)
    val ring = width * OUTER
    val volume = width * INNER
    val volumeStroke = width * INNER_STROKE
    val owl = height * OWL_SIZE
    val owlTop = top + height * OWL_Y - owl / 2f

    fun at(fraction: Float, radius: Float): Offset {
        val a = (DIAL_START + DIAL_SWEEP * fraction) * PI.toFloat() / 180f
        return centre + Offset(cos(a) * radius, sin(a) * radius)
    }

    companion object {
        const val PIC_W = 1536f
        const val PIC_H = 1013f
        const val RING_Y = 0.4342f
        const val OUTER = 0.2357f
        const val INNER = 0.2040f
        const val INNER_STROKE = 0.0126f
        const val OWL_SIZE = 0.7582f
        const val OWL_Y = 0.3936f
    }
}

/**
 * The pictures of the scene, read when they are first needed and shared by the whole app: they are large once unpacked (6 MB a room), so opening the page
 * again must not unpack them again. Only the few rooms nearest the dial's place are kept, and the three looks of the owl.
 */
private object DialPictures {
    private const val KEPT = 4
    val rooms = mutableStateMapOf<Int, ImageBitmap>()
    val owls = mutableStateMapOf<String, ImageBitmap>()

    suspend fun room(level: Int) {
        if (level in rooms) return
        read("room-$level")?.let { got ->
            rooms[level] = got
            if (rooms.size > KEPT) rooms.keys.sortedByDescending { kotlin.math.abs(it - level) }.take(rooms.size - KEPT).forEach { rooms.remove(it) }
        }
    }

    suspend fun owl(name: String): ImageBitmap? = owls[name] ?: read(name)?.also { owls[name] = it }

    private suspend fun read(name: String): ImageBitmap? = withContext(Dispatchers.Default) {
        runCatching { Res.readBytes("files/night/$name.webp").decodeToImageBitmap() }.getOrNull()
    }
}

/** The look on Ruru's face: eyes shut and calm in a quiet mode or at the top of the dial, one brow up and looking round when aware. */
internal fun dialOwl(mood: OwlMood, level: Int?): String = when {
    mood == OwlMood.Quiet || (mood == OwlMood.Awake && level != null && level >= 9) -> "owl-calm"
    mood == OwlMood.Aware -> "owl-aware"
    else -> "owl-awake"
}

/**
 * The card at the top of the Sound page: the noise cancelling is the ring of ten lights, turned by dragging it, with the arrow keys, or by a press on the
 * ring; the volume is the amber ring inside it. The scene is a night one in both themes.
 */
@Composable
internal fun DialCard(state: AppState, noise: NoiseSettings?, controller: HeadsetController, modifier: Modifier = Modifier) {
    val h = state.headset
    val caps = h.capabilities
    val active = h.modes.firstOrNull { it.index == h.currentModeIndex }
    val editable = noise != null && (caps.liveNoiseControl || (active != null && !active.isPreset && active.isEditable)) && (noise.ancEnabled || !caps.ancToggle)
    val level = noise?.cancellingLevel?.coerceIn(0, 10) ?: 0
    val off = noise == null || (caps.ancToggle && !noise.ancEnabled)
    val writing by controller.writes.collectAsState()
    val scope = rememberCoroutineScope()
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val commit: (Int) -> Unit = { if (noise != null) controller.setNoise(noise.copy(cancellingLevel = it), live = true) }
    val drag = rememberLevelDrag(level, writing > 0, editable, stepAt = { (it * 10).roundToInt() }, fractionOf = { it / 10f }, onCommit = commit)
    val shown = drag.shown(level)
    val lit = animateFloatAsState(if (off) 0f else 1f, moveSpec())
    val max = h.volumeMax ?: 1
    val volume = (h.volume ?: 0).coerceIn(0, max)
    val volumeAt = animateFloatAsState(if (hasVolume(h)) volume.toFloat() / max else 0f, moveSpec())
    LaunchedEffect(Unit) {
        snapshotFlow { floor(drag.scrub.fraction.floatValue * lit.value * 10f).toInt().coerceIn(0, 10) }.distinctUntilChanged().collect { at ->
            DialPictures.room(at)
            DialPictures.room((at + 1).coerceAtMost(10))
        }
    }
    val owl = rememberOwl(dialOwl(owlMoodFor(state), if (off) null else shown))
    CompositionLocalProvider(LocalColors provides DarkColors) {
        val c = Ruru.colors
        val label = stringResource(Res.string.noise_cancelling_level)
        Box(modifier.deskCard(c).background(c.night)) {
            Canvas(
                Modifier
                    .fillMaxSize()
                    .clipToBounds()
                    .then(if (noise != null) Modifier.levelSemantics(label, shown, shown.toString(), 0..10, editable, interaction, commit).dialInput(drag.scrub, scope, editable, label) else Modifier),
            ) {
                val room = DialRoom(size)
                val f = drag.scrub.fraction.floatValue
                drawRoom(room, DialPictures.rooms, f * lit.value * 10f)
                drawVolume(room, volumeAt.value, c)
                owl.draw(this, room)
                if (noise != null) drawBead(room, f, editable, drag.scrub.grabbed.value, focused, c)
            }
            Row(Modifier.fillMaxWidth().padding(20.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                if (noise != null) DialFigure(stringResource(Res.string.panel_noise), shown.toString(), c.eye, Alignment.Start) else Spacer(Modifier.size(1.dp))
                if (hasVolume(h)) DialFigure(stringResource(Res.string.volume_label), volume.toString(), c.amber, Alignment.End, stringResource(Res.string.volume_of, volume, max))
            }
        }
    }
}

@Composable
private fun DialFigure(name: String, figure: String, colour: Color, side: Alignment.Horizontal, spoken: String = figure) {
    val c = Ruru.colors
    Column(Modifier.semantics(mergeDescendants = true) { }, horizontalAlignment = side) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(colour))
            Txt(name, Ruru.type.group, c.ink2, maxLines = 1)
        }
        Txt(figure, Ruru.type.big, c.ink, Modifier.padding(top = 2.dp).semantics { if (spoken != figure) stateDescription = spoken }, maxLines = 1)
    }
}

// ---------------------------------------------------------------- the drawing

private fun DrawScope.picture(image: ImageBitmap, left: Float, top: Float, width: Float, height: Float, alpha: Float) = drawImage(
    image, IntOffset.Zero, IntSize(image.width, image.height), IntOffset(left.roundToInt(), top.roundToInt()), IntSize(width.roundToInt(), height.roundToInt()),
    alpha = alpha, filterQuality = FilterQuality.High,
)

/** The room at a level between whole numbers: the picture below it, with the one above it faded over. Until a picture is read, the nearest one stands in. */
private fun DrawScope.drawRoom(room: DialRoom, rooms: Map<Int, ImageBitmap>, level: Float) {
    if (rooms.isEmpty()) return
    val low = floor(level).toInt().coerceIn(0, 10)
    val under = rooms[low] ?: rooms.entries.minBy { kotlin.math.abs(it.key - level) }.value
    picture(under, room.left, room.top, room.width, room.height, 1f)
    val part = level - low
    if (part > 0.004f) rooms[low + 1]?.let { picture(it, room.left, room.top, room.width, room.height, part) }
    // The picture's sides and top fade into the card, whatever its shape.
    val fade = room.width * 0.16f
    val night = DarkColors.night
    if (room.top > 0f) {
        val foot = room.top + room.height * 0.12f
        drawRect(Brush.verticalGradient(listOf(night, Color.Transparent), room.top, foot), size = Size(size.width, foot))
    }
    if (room.left + fade > 0f) {
        drawRect(Brush.horizontalGradient(listOf(night, Color.Transparent), room.left, room.left + fade), size = Size((room.left + fade).coerceAtLeast(0f), size.height))
        val right = size.width - room.left - fade
        drawRect(Brush.horizontalGradient(listOf(Color.Transparent, night), right, right + fade), Offset(right, 0f), Size(size.width - right, size.height))
    }
}

/** The amber ring of the volume, with a soft light round it. */
private fun DrawScope.drawVolume(room: DialRoom, volume: Float, c: RuruColors) {
    if (volume <= 0.002f) return
    val r = room.volume
    val box = Size(2 * r, 2 * r)
    val from = Offset(room.centre.x - r, room.centre.y - r)
    fun arc(colour: Color, width: Float) = drawArc(colour, DIAL_START, DIAL_SWEEP * volume, false, from, box, style = Stroke(width, cap = StrokeCap.Round))
    arc(c.amber.copy(alpha = 0.10f), room.volumeStroke * 2.6f)
    arc(c.amber.copy(alpha = 0.16f), room.volumeStroke * 1.7f)
    arc(c.amber, room.volumeStroke)
    arc(lerp(c.amber, Color.White, 0.38f), room.volumeStroke * 0.42f)
}

/** The bead that is dragged round the ring. When the noise cannot be changed it is only a small mark. */
private fun DrawScope.drawBead(room: DialRoom, fraction: Float, enabled: Boolean, held: Boolean, focused: Boolean, c: RuruColors) {
    val at = room.at(fraction, room.ring)
    if (!enabled) {
        drawCircle(c.night, 6.dp.toPx(), at)
        drawCircle(c.ink2, 4.dp.toPx(), at)
        return
    }
    val r = (if (held) 12.dp else 11.dp).toPx()
    if (focused) drawCircle(c.ink, r + 7.dp.toPx(), at, style = Stroke(2.dp.toPx()))
    drawCircle(Color.Black.copy(alpha = 0.35f), r + 6.dp.toPx(), at + Offset(0f, 2.dp.toPx()))
    drawCircle(c.eye, r + 4.dp.toPx(), at)
    drawCircle(Brush.radialGradient(0f to Color.White, 0.6f to Color(0xFFE9E4E2), 1f to Color(0xFFB9B0AD), center = at - Offset(r * 0.25f, r * 0.4f), radius = r * 1.3f), r, at)
}

/** Ruru's picture, faded from one look to the next. */
private class OwlPicture {
    var now by mutableStateOf<ImageBitmap?>(null)
    var before by mutableStateOf<ImageBitmap?>(null)
    val fade = Animatable(1f)

    fun draw(scope: DrawScope, room: DialRoom) = with(scope) {
        val left = room.centre.x - room.owl / 2f
        // The contact shadow on the knob.
        if (now != null) {
            val foot = Offset(room.centre.x, room.centre.y + room.ring * 0.475f)
            val wide = room.ring * 0.52f
            drawOval(Brush.radialGradient(listOf(Color.Black.copy(alpha = 0.8f), Color.Transparent), foot, wide), Offset(foot.x - wide, foot.y - wide * 0.13f), Size(2 * wide, wide * 0.26f))
        }
        if (fade.value < 1f) before?.let { picture(it, left, room.owlTop, room.owl, room.owl, 1f) }
        now?.let { picture(it, left, room.owlTop, room.owl, room.owl, fade.value) }
    }
}

@Composable
private fun rememberOwl(name: String): OwlPicture {
    val owl = remember { OwlPicture().apply { now = DialPictures.owls[name] } }
    val reduce = LocalReduceMotion.current
    LaunchedEffect(name) {
        val next = DialPictures.owl(name) ?: return@LaunchedEffect
        if (next === owl.now) return@LaunchedEffect
        owl.before = owl.now
        owl.fade.snapTo(if (owl.before == null) 1f else 0f)
        owl.now = next
        owl.fade.animateTo(1f, Motion.out(if (reduce) Motion.REDUCED_FADE_MS else Motion.BASE_MS))
        owl.before = null
    }
    return owl
}

// ---------------------------------------------------------------- the hand on the dial

/**
 * Lets a pointer turn the dial: a press on the ring moves the bead there, and a drag follows the turn of the hand, so going through the gap at the bottom
 * stops at the end instead of jumping to the other one. A finger must start on the bead, because a finger on the ring may be scrolling the page.
 */
private fun Modifier.dialInput(scrub: Scrub, scope: CoroutineScope, enabled: Boolean, label: String): Modifier = if (!enabled) this else pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val room = DialRoom(Size(size.width.toFloat(), size.height.toFloat()))
        fun angle(p: Offset) = atan2(p.y - room.centre.y, p.x - room.centre.x) * 180f / PI.toFloat()
        val fromCentre = hypot(down.position.x - room.centre.x, down.position.y - room.centre.y) / room.ring
        val onBead = (down.position - room.at(scrub.fraction.floatValue, room.ring)).getDistance() <= 24.dp.toPx()
        if (!onBead && (down.type == PointerType.Touch || fromCentre !in 0.90f..1.12f)) return@awaitEachGesture
        scrub.stop()
        scrub.grabbed.value = true
        scrub.beginFrames(scope, label)
        var turned = if (onBead) scrub.fraction.floatValue else dialFraction(angle(down.position))
        var from = angle(down.position)
        scrub.fraction.floatValue = turned
        scrub.onGrab(turned)
        down.consume()
        var done = false
        try {
            while (true) {
                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                change.consume()
                if (!change.pressed) { done = true; break }
                if (change.positionChanged()) {
                    val to = angle(change.position)
                    turned += dialTurn(from, to) / DIAL_SWEEP
                    from = to
                    val f = turned.coerceIn(0f, 1f)
                    scrub.fraction.floatValue = f
                    scrub.onMove(f)
                }
            }
        } finally {
            scrub.grabbed.value = false
            scrub.endFrames()
            if (done) scrub.onRelease(turned.coerceIn(0f, 1f)) else scrub.onAbort()
        }
    }
}
