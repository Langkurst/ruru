package io.github.langkurst.ruru.ui

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max

/**
 * The one feel for every slider and scrubber: the thumb goes under the finger the moment it touches, follows the
 * pointer's exact position (not the nearest step) while it drags, and on release settles on its step with a short
 * spring that does not overshoot. If the headphones later report another figure the thumb glides there; it never jumps.
 *
 * [fraction] is the thumb's place along the track, 0 to 1. It is a state read only while drawing, so a drag moves
 * the thumb every frame without composing anything again. Everything else here is plain fields: nothing a drag
 * changes is read by composition.
 */
internal class Scrub(initial: Float) {
    val fraction = mutableFloatStateOf(initial.coerceIn(0f, 1f))

    /** True while a pointer holds the thumb. A state, so the draw step may show a pressed look. */
    val grabbed = mutableStateOf(false)

    // The caller's callbacks, refreshed on every composition so a drag that began earlier calls the newest ones.
    var onGrab: (Float) -> Unit = {}
    var onMove: (Float) -> Unit = {}
    var onRelease: (Float) -> Unit = {}
    var onAbort: () -> Unit = {}

    /** The caller's own memory for the gesture (the step last sent). */
    var mark: Int = Int.MIN_VALUE
    var startMark: Int = Int.MIN_VALUE

    private var job: Job? = null
    private var goal = Float.NaN
    private var frames: FrameRecorder? = null

    fun stop() {
        job?.cancel()
        job = null
        goal = Float.NaN
    }

    /** Moves the thumb to [to] (0 to 1) with a spring that does not overshoot, or at once with [instant]. Does nothing while a pointer holds the thumb. */
    fun glide(scope: CoroutineScope, to: Float, instant: Boolean, stiffness: Float = SETTLE_STIFFNESS) {
        if (grabbed.value) return
        val target = to.coerceIn(0f, 1f)
        if (instant || abs(fraction.floatValue - target) < ARRIVED) {
            stop()
            fraction.floatValue = target
            return
        }
        if (job?.isActive == true && goal == target) return // already on its way there
        stop()
        goal = target
        job = scope.launch {
            // Critically damped: it eases in and stops on the target, never past it.
            animate(fraction.floatValue, target, 0f, spring(1f, stiffness, ARRIVED / 2)) { v, _ ->
                fraction.floatValue = v.coerceIn(0f, 1f)
            }
            fraction.floatValue = target
            job = null
            goal = Float.NaN
        }
    }

    fun beginFrames(scope: CoroutineScope, label: String) {
        if (!FrameLog.enabled) return
        frames?.stop()
        frames = FrameRecorder(label).also { it.start(scope) }
    }

    fun endFrames() {
        frames?.stop()
        frames = null
    }

    companion object {
        /** About 150 to 200 ms to settle on a step after release. */
        const val SETTLE_STIFFNESS = 1500f

        /** A little slower for the headphones' own figure arriving (about 300 ms), so a move that was not the person's own reads as a glide. */
        const val GLIDE_STIFFNESS = 400f

        /** Nearer than this (a fraction of the track) counts as there; far below a pixel on any track. */
        const val ARRIVED = 0.0004f
    }
}

/**
 * Lets a pointer grab, drag and release [scrub]. One gesture handles the press, the drag and the tap, so there is no
 * touch slop to wait out: [Scrub.onGrab] runs on the press with the fraction under the finger, [Scrub.onMove] on each move
 * with the exact fraction (clamped to 0..1), and [Scrub.onRelease] when the pointer lifts. [inset] is the room kept at each
 * end of the track for the thumb (pixels). A vertical track has its top at 1.
 *
 * With a finger on a page that scrolls, the press already moves the thumb (it feels instant); if the first real movement turns
 * out to run across the track, the gesture is let go ([Scrub.onAbort]) and the page scrolls. A mouse or a pen is never let go.
 * [scope] runs the frame log when it is on.
 */
internal fun Modifier.scrubInput(scrub: Scrub, scope: CoroutineScope, enabled: Boolean, vertical: Boolean, inset: Float, label: String): Modifier =
    if (!enabled) this else pointerInput(vertical, inset) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val length = if (vertical) size.height else size.width
            val span = (length - 2f * inset).coerceAtLeast(1f)
            fun fractionAt(p: Offset): Float {
                val f = (((if (vertical) p.y else p.x) - inset) / span).coerceIn(0f, 1f)
                return if (vertical) 1f - f else f
            }
            // Pressed: whatever was settling stops, and the thumb is under the finger from this frame on.
            scrub.stop()
            scrub.grabbed.value = true
            scrub.beginFrames(scope, label)
            var f = fractionAt(down.position)
            scrub.fraction.floatValue = f
            scrub.onGrab(f)
            var decided = down.type != PointerType.Touch
            val slop = viewConfiguration.touchSlop * 0.5f
            var done = false
            var aborted = false
            try {
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) {
                        if (decided) change.consume()
                        done = true
                        break
                    }
                    if (!decided) {
                        val d = change.position - down.position
                        val along = if (vertical) abs(d.y) else abs(d.x)
                        val across = if (vertical) abs(d.x) else abs(d.y)
                        if (change.isConsumed || (max(along, across) >= slop && across > along)) {
                            aborted = true
                            break
                        }
                        if (along >= slop) decided = true
                    }
                    if (decided && change.positionChanged()) {
                        change.consume()
                        f = fractionAt(change.position)
                        scrub.fraction.floatValue = f
                        scrub.onMove(f)
                    }
                }
            } finally {
                scrub.grabbed.value = false
                scrub.endFrames()
                // A gesture cut short (the pointer vanished, the control was taken away) lets go like a scroll does.
                if (!done && !aborted) aborted = true
                if (aborted) scrub.onAbort() else scrub.onRelease(f)
            }
        }
    }
