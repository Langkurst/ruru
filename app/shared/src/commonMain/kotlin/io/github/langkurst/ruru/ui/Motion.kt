package io.github.langkurst.ruru.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween

/**
 * The one motion spec (docs/DESIGN.md, "Motion"). Every animation in the app takes its duration, curve or spring from here, so every control
 * moves the same way on a 60 Hz phone and a 240 Hz monitor.
 *
 * How the values are used (the smoothness rules):
 *  - an animated value is read in a `graphicsLayer {}` or a draw lambda, never in composition, so a running animation does not recompose its parent;
 *  - only transforms, alpha and colour move; nothing changes layout per frame;
 *  - every animation can be interrupted: it is an `Animatable` or an `animate*AsState` towards a target, so a second tap reverses from where it is;
 *  - with reduced motion (`LocalReduceMotion`) nothing moves; a fade is at most [REDUCED_FADE_MS].
 */
object Motion {
    // Durations (ms).
    /** A hover or press tint, a pressed scale going down. */
    const val FAST_MS = 120
    /** A small state change: a digit rolling, a chip appearing, a switch thumb. */
    const val BASE_MS = 180
    /** A panel or a page coming in. */
    const val PANEL_IN_MS = 300
    /** A panel or a page going out. */
    const val PANEL_OUT_MS = 200
    /** A reveal: something drawn in, such as a tick or a ring. */
    const val REVEAL_MS = 450
    /** A hero moment, such as the owl or a first connection. */
    const val HERO_MS = 800
    /** The longest a fade lasts when reduced motion is on. */
    const val REDUCED_FADE_MS = 100
    /** The pop curve overshoots, so it is never used for longer than this. */
    const val POP_MAX_MS = 200

    /** A tick drawing itself. */
    const val TICK_MS = 250

    /** A hold-to-confirm ring filling up, and how fast it drains when let go early. */
    const val HOLD_MS = 600
    const val HOLD_DRAIN_MS = 200

    // Easings.
    /** Things arriving and settling (ease-out, strong). */
    val EaseOut = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)
    /** Things that move from one place to another and stop. */
    val EaseInOut = CubicBezierEasing(0.65f, 0f, 0.35f, 1f)
    /** A small overshoot for a thing that lands: a saved star. At most [POP_MAX_MS]. */
    val Pop = CubicBezierEasing(0.34f, 1.45f, 0.64f, 1f)
    /** Things leaving. */
    val Exit = CubicBezierEasing(0.4f, 0f, 0.2f, 1f)

    // Springs. Damping ratio, stiffness.
    /** A press coming back: quick and almost no overshoot. */
    fun <T> snap(): SpringSpec<T> = spring(dampingRatio = 0.97f, stiffness = 840f)
    /** Something settling into place. */
    fun <T> settle(): SpringSpec<T> = spring(dampingRatio = 0.95f, stiffness = 320f)
    /** A lively landing, with a visible overshoot. */
    fun <T> pop(): SpringSpec<T> = spring(dampingRatio = 0.57f, stiffness = 424f)
    /** A pill or a thumb gliding between two places without any overshoot. */
    fun <T> glide(): SpringSpec<T> = spring(dampingRatio = 1.0f, stiffness = 400f)

    /** [tween] on the ease-out curve, the usual way to fade or move a value for [ms]. */
    fun <T> out(ms: Int): FiniteAnimationSpec<T> = tween(ms, easing = EaseOut)

    /** A page change: the old page is gone after [PANEL_OUT_MS]; the new one starts [PAGE_DELAY_MS] after that begins and rises in over [PANEL_IN_MS]. */
    const val PAGE_DELAY_MS = 80
}
