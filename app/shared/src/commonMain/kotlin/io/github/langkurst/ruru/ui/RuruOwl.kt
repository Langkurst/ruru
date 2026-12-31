package io.github.langkurst.ruru.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/**
 * What an owl has been doing, as plain numbers the drawing reads: the clock, the mood it is leaving and the one it is in, the reaction that is
 * running and the hand-asked blink. [time] is in milliseconds since the owl started; it moves once a frame, and only the draw step reads it, so a
 * running owl composes nothing.
 */
internal class OwlClock(mood: OwlMood) {
    var time by mutableLongStateOf(0L)
    var mood by mutableStateOf(mood)
    var from by mutableStateOf(mood)
    var changedAt by mutableLongStateOf(-MOOD_CROSS_MS.toLong())
    var reaction by mutableStateOf<OwlReaction?>(null)
    var reactionAt by mutableLongStateOf(0L)
    var blinkAt by mutableLongStateOf(-1_000_000L)

    /** Something was asked of a resting owl: its clock starts again at once. */
    val woken = Channel<Unit>(Channel.CONFLATED)

    fun switchTo(next: OwlMood) {
        if (next == mood) return
        from = mood
        mood = next
        changedAt = time
        woken.trySend(Unit)
    }

    fun start(r: OwlReaction) {
        reaction = r
        reactionAt = time
        woken.trySend(Unit)
    }

    fun blinkNow() {
        blinkAt = time
        woken.trySend(Unit)
    }

    /** Whether something quick is under way, which should be as smooth as the screen allows. */
    fun quick(): Boolean {
        val t = time
        val asked = reaction
        return t - changedAt < MOOD_CROSS_MS || blinkPulse(t - blinkAt) > 0f || (asked != null && t - reactionAt < asked.durationMs)
    }

    /** How long, in milliseconds, the picture stays exactly as it is now; 0 while anything moves. */
    fun stillForMs(): Long = if (quick()) 0L else moodStillForMs(mood, time)

    /** How long the next drawing can wait: while the picture stays as it is, or for a step of Quiet's breath, which moves this small picture by less than a pixel. */
    fun restMs(): Long = if (!quick() && mood == OwlMood.Quiet) BREATH_STEP_MS else stillForMs()

    /** The owl as it is now. Reduced motion draws the mood at rest. */
    fun pose(reduced: Boolean): OwlPose {
        val t = time
        val to = owlPose(mood, t, reaction, t - reactionAt, reduced, t - blinkAt)
        if (reduced) return to
        val sinceChange = t - changedAt
        if (sinceChange >= MOOD_CROSS_MS) return to
        return blendPoses(owlPose(from, t, null, 0, false, -1), to, moodCrossing(sinceChange))
    }
}

/** A breath or a slow sway needs no more than about 60 frames a second, however fast the screen. */
private const val SLOW_MOVE_REST_MS = 10L

/** Quiet breathes in steps this long. Every drawing redraws the whole window, so 60 a second for it cost as much as the dancing goose. */
internal const val BREATH_STEP_MS = 120L

/** Whether an animation's clock may rest in real time while nothing moves. Off in tests that move the clock themselves. */
internal val LocalClockRests = staticCompositionLocalOf { true }

/**
 * Ruru reacting. The owl in [mood] (see [OwlMood]), drawn from the design source and moving as the motion spec says: open-eyed moods blink every
 * 3.8 to 5.2 seconds, Quiet breathes, Aware looks around, Immersion bobs to the music, and so on. A change of [mood] crosses the eyes over in 180 ms.
 *
 * Other code asks for a short move with a counter: [hop] going up hops it once (a rise and a springy landing with a squash), [squint] screws the
 * eyes up happily for 600 ms, [nod] nods once, and [blink] blinks once. A counter that starts above zero does nothing until it changes, so an owl that
 * appears already "done" (a remembered upvote) stays still.
 *
 * One frame clock drives it while it moves (it rests between blinks and glances, or the whole window would be drawn again on every refresh for
 * nothing), and only the draw step reads the time, so nothing is composed or measured per frame
 * (the owl leaves composition, and so stops, when its page or row goes). With reduced motion there is no clock and no move: the mood's still pose.
 */
@Composable
fun RuruOwl(
    size: Dp,
    modifier: Modifier = Modifier,
    mood: OwlMood = OwlMood.Awake,
    hop: Int = 0,
    blink: Int = 0,
    squint: Int = 0,
    nod: Int = 0,
    groove: Boolean = false,
) {
    val reduce = LocalReduceMotion.current
    // Music visuals: a slow sway while a song plays. The strength eases in and out over 180 ms and is read while drawing.
    val sway = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(groove && !reduce) { sway.animateTo(if (groove && !reduce) 1f else 0f, androidx.compose.animation.core.tween(Motion.BASE_MS)) }
    val clock = remember { OwlClock(mood) }
    val small = size <= SMALL_OWL_AT_MOST
    val first = remember { intArrayOf(hop, blink, squint, nod) }
    LaunchedEffect(mood) { clock.switchTo(mood) }
    val rests = LocalClockRests.current
    LaunchedEffect(reduce, groove, rests) {
        if (reduce) {
            clock.time = 0L
            return@LaunchedEffect
        }
        var origin = withFrameMillis { it } - clock.time
        while (true) {
            withFrameMillis { clock.time = it - origin }
            if (!rests) continue
            val swaying = groove || sway.isRunning || sway.value != 0f
            val still = if (swaying) 0L else clock.restMs()
            if (still > 0L) {
                // Nothing worth drawing until then, so no frame is asked for and the window can rest.
                while (clock.woken.tryReceive().isSuccess) Unit
                val asked = withTimeoutOrNull(still) { clock.woken.receive() }
                if (asked == null) clock.time += still
                origin = withFrameMillis { it } - clock.time
            } else if (!clock.quick()) {
                delay(SLOW_MOVE_REST_MS)
            }
        }
    }
    LaunchedEffect(hop) { if (hop != first[0] && !reduce) clock.start(OwlReaction.Hop) }
    LaunchedEffect(blink) { if (blink != first[1] && !reduce) clock.blinkNow() }
    LaunchedEffect(squint) { if (squint != first[2] && !reduce) clock.start(OwlReaction.Squint) }
    LaunchedEffect(nod) { if (nod != first[3] && !reduce) clock.start(OwlReaction.Nod) }
    if (RecomposeProbe.enabled) SideEffect { RecomposeProbe.note("RuruOwl") }
    Canvas(modifier.size(size)) {
        val strength = sway.value
        if (strength == 0f) {
            drawOwl(clock.pose(reduce), small)
        } else {
            // A 2.4 s sway of up to 4 degrees about the feet, the way a head moves to a slow beat.
            val angle = strength * 4f * kotlin.math.sin(clock.time / 2_400.0 * 2 * kotlin.math.PI).toFloat()
            rotate(angle, Offset(this.size.width / 2f, this.size.height)) { drawOwl(clock.pose(reduce), small) }
        }
    }
}
