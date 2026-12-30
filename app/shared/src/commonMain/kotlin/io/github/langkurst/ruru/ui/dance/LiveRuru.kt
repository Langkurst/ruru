package io.github.langkurst.ruru.ui.dance

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas as UiCanvas
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.toSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import io.github.langkurst.ruru.ui.DialRoom
import io.github.langkurst.ruru.ui.LocalClockRests
import io.github.langkurst.ruru.ui.LocalReduceMotion
import io.github.langkurst.ruru.ui.focusRing
import io.github.langkurst.ruru.ui.res.Res
import io.github.langkurst.ruru.ui.res.ruru_change_dance
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.decodeToImageBitmap
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt
import kotlin.time.TimeSource

/** How Ruru is drawn on this device: the thickness of the fur and the frames a second while dancing. */
internal enum class Pace(val coat: Coat, val fps: Int) { Best(Coat.Full, 60), Lighter(Coat.Light, 60), Easy(Coat.Least, 30), Slow(Coat.Least, 15) }

/**
 * Watches whether the frames asked for arrive, and moves down a pace when they don't for two and a half seconds. It never moves up again in this run,
 * so Ruru does not switch back and forth. Below [Pace.Slow] Ruru stands still.
 */
internal class PaceKeeper(start: Pace = Pace.Best) {
    var pace by mutableStateOf(start)
        private set
    var tooSlow by mutableStateOf(false)
        private set
    private var time = 0f
    private var frames = 0
    private var bad = 0

    /** One frame was shown [seconds] after the last, at a wanted [fps]. */
    fun frame(seconds: Float, fps: Int) {
        if (seconds > .75f) return rest() // the window was hidden or the computer slept
        time += seconds; frames++
        if (time < 1.25f) return
        bad = if (frames / time < fps * .62f) bad + 1 else 0
        time = 0f; frames = 0
        if (bad < 2) return
        bad = 0
        if (pace == Pace.entries.last()) tooSlow = true else pace = Pace.entries[pace.ordinal + 1]
    }

    /** Forgets what was measured: the next frames start afresh. */
    fun rest() { time = 0f; frames = 0; bad = 0 }
}

/** The dances and the picture, read once for the whole app, and what this device can keep up with. */
private object RuruKit {
    class Parts(val dances: RuruDances, val picture: IntArray)

    val keeper = PaceKeeper(firstPace)
    private var parts: Parts? = null
    private var stage: Stage? = null

    suspend fun parts(): Parts? = parts ?: withContext(Dispatchers.Default) {
        runCatching {
            val picture = Res.readBytes("files/night/ruru.webp").decodeToImageBitmap()
            val pixels = IntArray(picture.width * picture.height)
            picture.readPixels(pixels)
            Parts(RuruDances(Res.readBytes("files/night/ruru.bin")), pixels)
        }.getOrNull()
    }?.also { parts = it }

    /** The stage for this coat and size; the last one is kept, so coming back to the page shows Ruru at once. */
    suspend fun stage(parts: Parts, coat: Coat, tile: Int): Stage {
        stage?.let { if (it.model.coat == coat && it.model.tile == tile) return it }
        return withContext(Dispatchers.Default) { Stage(parts, coat, tile) }.also { stage = it }
    }

    fun ready(): Stage? = stage
}

/** The model with its picture, and two lists: one is filled off the UI thread while the other is on show. */
private class Stage(parts: RuruKit.Parts, coat: Coat, tile: Int) {
    val model = RuruModel(parts.dances.light, coat, tile)
    private val painter = furPainter(model.atlas(parts.picture), model.atlasWidth, model.atlasHeight)
    private var back = model.mesh()
    private var front = model.mesh()
    private var backUnit = 0f
    private var frontUnit = 0f

    private val turn = Mutex()

    /** One at a time: a page that is closing may still be at its last frame when the next one starts. */
    suspend fun fill(pose: FloatArray, seconds: Float, unit: Float) = turn.withLock {
        model.step(pose, seconds)
        model.draw(pose, 0f, 0f, unit, back)
        backUnit = unit
    }

    /** On the UI thread only: shows what was filled last. */
    fun swap() {
        val old = front; front = back; back = old
        frontUnit = backUnit
    }

    fun paint(canvas: UiCanvas) { if (front.vertices > 0) painter.paint(canvas, front) }

    /** The size of the frame on show, to stretch it for the moment it takes to draw one for a card that changed size. */
    val shownUnit get() = frontUnit
}

/** Where Ruru stands on the dial: the size of the model, and the place of the feet. Measured on the website's picture. */
internal fun ruruUnit(room: DialRoom) = room.height * 0.1244f
internal fun ruruFeet(room: DialRoom) = room.top + room.height * 0.6239f

/** The dance after [now] in the list, for a press on Ruru. */
internal fun nextDance(now: String): String { val i = DANCES.indexOf(now); return DANCES[(i + 1) % DANCES.size] }

/** How long Ruru dances for a press when no music plays. */
private const val SHOW_OFF_MS = 8_000L

/**
 * Ruru on the dial, drawn live. While music plays they dance to its [genre], or to one of the everyday dances when the player gives none; a press changes
 * the dance until the next [song]. The work is one list of triangles a frame, made off the UI thread. Nothing runs while the window is hidden, with
 * reduced motion, or with both of [RuruMoves] off.
 */
@Composable
internal fun LiveRuru(playing: Boolean, song: String, genre: String, asleep: Boolean, calm: Boolean, aware: Boolean, modifier: Modifier = Modifier, moves: RuruMoves = RuruMoves.shared) {
    val reduce = LocalReduceMotion.current
    val rests = LocalClockRests.current
    val keeper = RuruKit.keeper
    var picked by remember(song) { mutableStateOf<String?>(null) }
    var showOff by remember { mutableIntStateOf(0) }
    var showing by remember { mutableStateOf(false) }
    LaunchedEffect(showOff) { if (showOff > 0) { showing = true; delay(SHOW_OFF_MS); showing = false } }
    val fits = remember(song, genre) { danceForGenre(genre) ?: danceForSong(song) }
    val still = reduce || keeper.tooSlow
    val dancing = !still && (showing || (playing && moves.dance))
    val act by rememberUpdatedState(Act(if (dancing) picked ?: fits else null, asleep = asleep && !dancing, calm = calm, aware = aware))
    val moving by rememberUpdatedState(!still && (dancing || moves.idle))

    var card by remember { mutableStateOf(IntSize.Zero) }
    Box(modifier.onSizeChanged { card = it }) {
        val unit by rememberUpdatedState(ruruUnit(DialRoom(card.toSize())))
        val tile = (unit * .56f).roundToInt().coerceIn(28, 128) / 4 * 4
        var stage by remember { mutableStateOf(RuruKit.ready()) }
        val frame = remember { mutableIntStateOf(0) }
        val seen by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
        val hidden = !seen.isAtLeast(Lifecycle.State.STARTED)
        LaunchedEffect(tile, keeper.pace.coat, hidden, card == IntSize.Zero) {
            if (hidden || card == IntSize.Zero) return@LaunchedEffect
            val parts = RuruKit.parts() ?: return@LaunchedEffect
            val on = RuruKit.stage(parts, keeper.pace.coat, tile)
            val dancer = RuruDancer(parts.dances)
            suspend fun show(seconds: Float) {
                val now = act; val size = unit; val live = moving
                withContext(Dispatchers.Default) {
                    if (live) dancer.step(seconds, now) else dancer.still(now)
                    on.fill(dancer.pose, seconds, size)
                }
                on.swap()
                stage = on
                frame.intValue++
            }
            show(0f)
            snapshotFlow { moving }.collectLatestMoving(
                live = {
                    keeper.rest()
                    var last = withFrameNanos { it }
                    while (true) {
                        val began = TimeSource.Monotonic.markNow()
                        val fps = if (act.dance != null) keeper.pace.fps else minOf(keeper.pace.fps, IDLE_FPS)
                        val now = withFrameNanos { it }
                        val gap = (now - last) / 1e9f
                        if (gap < 1f / fps - .004f) continue
                        last = now
                        keeper.frame(gap, fps)
                        show(gap.coerceAtMost(.1f))
                        // Asking for a frame draws the whole window, so a fast screen is not asked for the ones Ruru would skip.
                        if (rests) (1000L / fps - 6L - began.elapsedNow().inWholeMilliseconds).let { if (it > 0) delay(it) }
                    }
                },
                // Standing still: one drawing each time something changes.
                still = { snapshotFlow { act.copy(dance = null) to unit }.collect { show(0f) } },
            )
        }
        Canvas(Modifier.fillMaxSize().graphicsLayer()) {
            frame.intValue
            val on = stage ?: return@Canvas
            val room = DialRoom(size)
            val k = if (on.shownUnit > 0f) ruruUnit(room) / on.shownUnit else 1f
            withTransform({ translate(room.centre.x, ruruFeet(room)); scale(k, k, Offset.Zero) }) { drawIntoCanvas(on::paint) }
        }
        if (!still) {
            val label = stringResource(Res.string.ruru_change_dance)
            val press = remember { MutableInteractionSource() }
            Box(
                Modifier
                    .layout { measurable, all ->
                        // Asked how big it would like to be, with no limit given: it has no wish of its own.
                        if (!all.hasBoundedHeight || !all.hasBoundedWidth) return@layout layout(0, 0) { }
                        val room = DialRoom(Size(all.maxWidth.toFloat(), all.maxHeight.toFloat()))
                        val side = (room.ring * 1.1f).roundToInt()
                        val button = measurable.measure(Constraints.fixed(side, side))
                        layout(all.maxWidth, all.maxHeight) { button.place((room.centre.x - side / 2).roundToInt(), (room.centre.y - side / 2).roundToInt()) }
                    }
                    .focusRing(press, CircleShape)
                    .clip(CircleShape)
                    .clickable(press, indication = null, onClickLabel = label, role = Role.Button) {
                        picked = if (dancing) nextDance(picked ?: fits) else picked ?: fits
                        if (!(playing && moves.dance)) showOff++
                    },
            )
        }
    }
}

/** Breathing and looking round need fewer frames than a dance. */
private const val IDLE_FPS = 30

private suspend fun Flow<Boolean>.collectLatestMoving(live: suspend () -> Unit, still: suspend () -> Unit) = collectLatest { if (it) live() else still() }
