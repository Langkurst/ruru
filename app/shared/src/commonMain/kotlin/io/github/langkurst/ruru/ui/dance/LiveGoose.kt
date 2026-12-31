package io.github.langkurst.ruru.ui.dance

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas as UiCanvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import io.github.langkurst.ruru.ui.DialRoom
import io.github.langkurst.ruru.ui.LocalClockRests
import io.github.langkurst.ruru.ui.LocalReduceMotion
import io.github.langkurst.ruru.ui.focusRing
import io.github.langkurst.ruru.ui.res.Res
import io.github.langkurst.ruru.ui.res.goose_press
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.decodeToImageBitmap
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt
import kotlin.time.TimeSource

/** The frames a second while dancing. [Best] is every frame the screen shows, up to 240. */
internal enum class Pace(val fps: Int) { Best(240), Easy(30), Slow(15) }

/**
 * Watches whether the frames asked for arrive, and moves down a pace when they don't for two and a half seconds. It never moves up again in this run,
 * so the goose does not switch back and forth. Below [Pace.Slow] it stands still. With low hardware mode on it starts at [Pace.Easy]; with it off it
 * keeps the best pace whatever arrives.
 */
internal class PaceKeeper(start: Pace = Pace.Best, private val low: () -> LowHardware = { LowHardware.Auto }) {
    private var kept by mutableStateOf(start)
    private var gaveUp by mutableStateOf(false)
    val pace: Pace get() = when (low()) { LowHardware.Auto -> kept; LowHardware.On -> maxOf(kept, Pace.Easy); LowHardware.Off -> Pace.Best }
    val tooSlow: Boolean get() = gaveUp && low() != LowHardware.Off

    /** Whether it moved down by itself. */
    val slowed: Boolean get() = kept != Pace.Best && low() == LowHardware.Auto

    /** Breathing and looking round need fewer frames than a dance. */
    val idleFps: Int get() = if (pace == Pace.Best) Pace.Easy.fps else Pace.Slow.fps
    private var time = 0f
    private var frames = 0
    private var bad = 0

    /** One frame was shown [seconds] after the last, at a wanted [fps]. A screen shows at least 60, so more than that is never held against the device. */
    fun frame(seconds: Float, fps: Int) {
        if (seconds > .75f || low() == LowHardware.Off) return rest() // the window was hidden, the computer slept, or nobody wants to know
        time += seconds; frames++
        if (time < 1.25f) return
        bad = if (frames / time < minOf(fps, 60) * .62f) bad + 1 else 0
        time = 0f; frames = 0
        if (bad < 2) return
        bad = 0
        if (pace == Pace.entries.last()) gaveUp = true else kept = Pace.entries[pace.ordinal + 1]
    }

    /** Forgets what was measured: the next frames start afresh. */
    fun rest() { time = 0f; frames = 0; bad = 0 }
}

/** How many frames a second the screen under the window shows. The desktop app says so; elsewhere the frame clock already runs at the screen's own pace. */
val LocalScreenHz = staticCompositionLocalOf { Pace.Best.fps }

/**
 * Picks the frames to draw when the frame clock is faster than wanted. With a 240 Hz and a 60 Hz screen on one computer, Windows runs the clock at 240 for
 * both, and asking for a frame draws the whole window, so [restMs] says how long to ask for none.
 */
internal class FrameGate {
    private var tick = Float.MAX_VALUE
    private val waits = FloatArray(6)
    private var asked = 0
    private var early = 0f

    /** Whether a frame [gap] seconds after the last one drawn is due at [fps]. */
    fun due(gap: Float, fps: Int): Boolean {
        // The tick is the time since the frame before this one, drawn or not. Measured only from the last one drawn, a tick that looked long
        // while a page opened would stay long: every step would be asked for too soon and draw the window two or three times.
        val step = gap - early
        if (step > .0035f) tick = minOf(tick, step) // nothing here runs above 240, and a shorter gap is a late frame catching up
        val due = !faster(fps) || gap >= 1f / fps - minOf(.004f, tick * .6f)
        early = if (due) 0f else gap
        return due
    }

    /** The first frame after asking came after [seconds], whether or not it was due. */
    fun came(seconds: Float) { waits[asked++ % waits.size] = seconds }

    /**
     * How long to rest after drawing a frame: until just before the clock's tick the next one is due on. 0 when the clock is no faster than [fps].
     * A slow device needs longer than a tick to bring a frame, so it is asked for that much sooner.
     */
    fun restMs(fps: Int): Long = if (faster(fps)) ((1f / fps - maxOf(tick * .75f, waits.min())) * 1000).toLong().coerceAtLeast(0) else 0

    /** Only a clock about twice as fast can skip ticks and still keep up: 240 can't show 144 evenly, so it draws them all. */
    private fun faster(fps: Int) = tick * 1.9f < 1f / fps
}

/** The goose, read once for the whole app, and what this device can keep up with. */
private object GooseKit {
    val keeper = PaceKeeper { GooseChoice.shared.low }
    var stage: Stage? = null
        private set

    private suspend fun dance(name: String) = GorbertDance(Res.readBytes("files/night/$name.dance"))

    suspend fun open(): Stage? = stage ?: withContext(Dispatchers.Default) {
        runCatching {
            val picture = Res.readBytes("files/night/gorbert.webp").decodeToImageBitmap()
            val pixels = IntArray(picture.width * picture.height)
            picture.readPixels(pixels)
            Stage(
                GorbertModel(GorbertLook(Res.readBytes("files/night/gorbert-disco.look")), picture.width, picture.height),
                meshPainter(softRim(pixels, picture.width, picture.height), picture.width, picture.height),
                GorbertMoves(dance("standing"), dance("listening"), dance("disco"), dance("nod-off"), dance("sleeping")),
            )
        }.getOrNull()
    }?.also { stage = it }
}

/** Whether low hardware mode came on by itself in this run. */
internal val gooseSlowed: Boolean get() = GooseKit.keeper.slowed

/** Gorbert with his picture and dances, and two lists: one is filled off the UI thread while the other is on show. */
private class Stage(private val model: GorbertModel, private val painter: MeshPainter, private val moves: GorbertMoves) {
    private var back = model.mesh()
    private var front = model.mesh()
    private var backUnit = 0f
    private var backLean = 0f
    private var backLift = 0f
    private val turn = Mutex()

    /** A page's own dancer: two pages may show him at different moments. */
    fun dancer() = GorbertDancer(moves)

    /** The size of the frame on show, to stretch it for the moment it takes to draw one for a card that changed size. */
    var shownUnit = 0f
        private set

    /** Where the feet are in the frame on show, and how far off the floor: the dancer's own pose is already the next one. */
    var shownLean = 0f
        private set
    var shownLift = 0f
        private set

    /** One at a time: a page that is closing may still be at its last frame when the next one starts. */
    suspend fun fill(pose: FloatArray, unit: Float, fine: Boolean) = turn.withLock { model.draw(pose, unit, back, fine); backUnit = unit; backLean = model.lean; backLift = model.lift }

    /** On the UI thread only: shows what was filled last, unless another page is filling right now. */
    fun swap() {
        if (!turn.tryLock()) return
        val old = front; front = back; back = old
        shownUnit = backUnit
        shownLean = backLean; shownLift = backLift
        turn.unlock()
    }

    /** Whether he can be made at twice the size and shown smaller, which smooths every edge. */
    val doubles get() = painter.doubles

    fun paint(canvas: UiCanvas, shrink: Float) { if (front.vertices > 0) painter.paint(canvas, front, shrink) }
}

/** Where the goose stands on the dial: the size of the model, and the place of the feet. */
internal fun gooseUnit(room: DialRoom) = room.height * 0.127f
internal fun gooseFeet(room: DialRoom) = room.top + room.height * 0.625f

/** How long the goose dances for a press when no music plays, or in Chill. */
private const val SHOW_OFF_MS = 8_000L
private const val DROWSY_MS = 8_000L  // how long it stays quiet before he nods off

/**
 * The goose on the dial, drawn live. While music plays it listens, and makes a move that fits the [genre] now and then; in Full, or after a press, it
 * dances until the next [song]. The work is one list of triangles a frame, made off the UI thread. Nothing runs while the window is hidden, with reduced
 * motion, or with the goose off.
 */
@Composable
internal fun LiveGoose(playing: Boolean, song: String, genre: String, asleep: Boolean, calm: Boolean, aware: Boolean, modifier: Modifier = Modifier, choice: GooseChoice = GooseChoice.shared, keeper: PaceKeeper = GooseKit.keeper) {
    val mode = choice.mode
    if (mode == GooseMode.Off) return
    val reduce = LocalReduceMotion.current
    val rests = LocalClockRests.current
    val screen by rememberUpdatedState(LocalScreenHz.current)
    var picked by remember(song, mode) { mutableStateOf<String?>(null) }
    var showOff by remember { mutableIntStateOf(0) }
    var showing by remember { mutableStateOf(false) }
    LaunchedEffect(showOff) { if (showOff > 0) { showing = true; delay(SHOW_OFF_MS); showing = false } }
    val still = reduce || keeper.tooSlow
    val fits = if (genre.isBlank()) choice.music else remember(genre) { danceForGenre(genre) }
    val music = !still && playing && mode != GooseMode.Chill
    val full = showing || (music && (picked != null || mode == GooseMode.Full))
    // With no genre to go by it only listens, unless someone wants to see a dance.
    val dance = picked ?: fits ?: if (full) danceForSong(song) else null
    // With the noise cancelling at 9 or 10 and nothing playing, the room is quiet enough to sleep in: after a little while he nods off.
    // Music or a press wakes him. (With no headphones the dial isn't on the screen at all, so [asleep] alone is never seen there.)
    var drowsy by remember { mutableStateOf(false) }
    val quiet = calm && !music && !showing
    LaunchedEffect(quiet) { drowsy = false; if (quiet) { delay(DROWSY_MS); drowsy = true } }
    val act by rememberUpdatedState(Act(music || showing, dance, full, (asleep || drowsy) && !music && !showing, calm, aware))
    val moving by rememberUpdatedState(!still)

    var card by remember { mutableStateOf(IntSize.Zero) }
    Box(modifier.onSizeChanged { card = it }) {
        val unit by rememberUpdatedState(gooseUnit(DialRoom(card.toSize())))
        var stage by remember { mutableStateOf(GooseKit.stage) }
        val frame = remember { mutableIntStateOf(0) }
        val seen by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
        val hidden = !seen.isAtLeast(Lifecycle.State.STARTED)
        val dancers = remember { mutableListOf<GorbertDancer>() }
        LaunchedEffect(hidden, card == IntSize.Zero) {
            if (hidden || card == IntSize.Zero) return@LaunchedEffect
            val on = GooseKit.open() ?: return@LaunchedEffect
            val dancer = dancers.firstOrNull() ?: on.dancer().also { dancers += it }
            suspend fun make(seconds: Float) {
                val now = act; val size = unit; val live = moving
                withContext(Dispatchers.Default) {
                    if (live) dancer.step(seconds, now) else dancer.still(now)
                    // Twice the size, or the soft edges inside his outline, is the first thing a slow device gives up.
                    // Where he can be made at twice the size, that smooths the edges inside his outline too, so they need no strips of their own.
                    val fine = keeper.pace == Pace.Best
                    if (fine && on.doubles) on.fill(dancer.pose, size * 2, false) else on.fill(dancer.pose, size, fine)
                }
            }
            fun show() { on.swap(); stage = on; frame.intValue++ }
            make(0f); show()
            snapshotFlow { moving }.collectLatest { live ->
                // Standing still: one drawing each time something changes.
                if (!live) return@collectLatest snapshotFlow { act to unit }.collect { make(0f); show() }
                keeper.rest()
                val gate = FrameGate()
                var last = withFrameNanos { it }
                var posed = last // the moment the newest pose is for
                var ahead = 1f / 60
                while (true) {
                    val fps = minOf(if (act.music) keeper.pace.fps else keeper.idleFps, screen)
                    val began = TimeSource.Monotonic.markNow()
                    // The next picture is made first and shown inside the frame it is for. Shown any later, it would need a second frame, and the
                    // whole window would be drawn twice for each step.
                    val aim = last + (ahead.coerceAtMost(.1f) * 1e9f).toLong()
                    make(((aim - posed) / 1e9f).coerceIn(0f, .1f))
                    posed = maxOf(posed, aim)
                    if (rests) (gate.restMs(fps) - began.elapsedNow().inWholeMilliseconds).let { if (it > 0) delay(it) }
                    val asked = TimeSource.Monotonic.markNow()
                    var now = withFrameNanos { t -> t.takeIf { gate.due((t - last) / 1e9f, fps) }?.also { show() } }
                    // Only the first frame says how slow the device is. If it came too soon to show, timing the wait for the ones after it
                    // would count this loop's own asking as slowness, and every step after would ask sooner and draw the window more often.
                    gate.came(asked.elapsedNow().inWholeMicroseconds / 1e6f)
                    while (now == null) now = withFrameNanos { t -> t.takeIf { gate.due((t - last) / 1e9f, fps) }?.also { show() } }
                    ahead = (now - last) / 1e9f
                    last = now
                    keeper.frame(ahead, fps)
                }
            }
        }
        Canvas(Modifier.fillMaxSize().graphicsLayer()) {
            frame.intValue
            val on = stage ?: return@Canvas
            val room = DialRoom(size)
            val k = if (on.shownUnit > 0f) gooseUnit(room) / on.shownUnit else 1f
            withTransform({ translate(room.centre.x, gooseFeet(room)); scale(k, k, Offset.Zero) }) {
                shadow(on.shownUnit, on.shownLean, on.shownLift)
                drawIntoCanvas { on.paint(it, k) }
            }
        }
        if (!still) {
            val label = stringResource(Res.string.goose_press)
            val press = remember { MutableInteractionSource() }
            // The ring is for someone finding their way with the keyboard; after a click it would only be in the way.
            val keys = LocalInputModeManager.current.inputMode == InputMode.Keyboard
            Box(
                Modifier
                    .layout { measurable, all ->
                        // Asked how big it would like to be, with no limit given: it has no wish of its own.
                        if (!all.hasBoundedHeight || !all.hasBoundedWidth) return@layout layout(0, 0) { }
                        val room = DialRoom(Size(all.maxWidth.toFloat(), all.maxHeight.toFloat()))
                        val one = gooseUnit(room); val w = (one * 2.3f).roundToInt(); val h = (one * 3.2f).roundToInt()
                        val button = measurable.measure(Constraints.fixed(w, h))
                        layout(all.maxWidth, all.maxHeight) { button.place((room.centre.x - w / 2).roundToInt(), (gooseFeet(room) + one * .12f - h).roundToInt()) }
                    }
                    .then(if (keys) Modifier.focusRing(press, RoundedCornerShape(12.dp)) else Modifier)
                    .clickable(press, indication = null, onClickLabel = label, role = Role.Button) {
                        val now = if (act.full) act.dance else null
                        picked = if (now != null) nextDance(now) else picked ?: fits ?: danceForSong(song)
                        if (!music) showOff++
                    },
            )
        }
    }
}

/** The soft dark patch where the goose stands: it follows the body, and fades a little when a foot is up. */
private fun DrawScope.shadow(unit: Float, lean: Float, up: Float) {
    if (unit <= 0f) return
    withTransform({ translate(lean * .8f * unit, .02f * unit); scale(1f, .2f, Offset.Zero) }) {
        val r = 1.05f * unit
        drawCircle(Brush.radialGradient(0f to Color.Black.copy(alpha = .62f - .4f * up), .55f to Color.Black.copy(alpha = .34f - .2f * up), 1f to Color.Transparent, center = Offset.Zero, radius = r), r, Offset.Zero)
    }
}
