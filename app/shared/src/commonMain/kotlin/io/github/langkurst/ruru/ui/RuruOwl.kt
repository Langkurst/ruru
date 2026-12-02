package io.github.langkurst.ruru.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import kotlinx.coroutines.delay

/** How long the lids take to shut and to open again, in milliseconds. */
internal const val BLINK_MS = 110

/** Calm blinking in an empty state: about every [IDLE_BLINK_MS] (a little unevenly, so it does not tick). */
internal const val IDLE_BLINK_MS = 4200L

/**
 * Ruru reacting. The same owl as [OwlMark], with two small moves that other code asks for with a counter:
 * [hop] going up hops it once (a short rise and a springy landing), [blink] going up blinks it once, and with [idle] it
 * blinks slowly every few seconds by itself. A counter that starts above zero does nothing until it changes, so an owl that
 * appears already "done" (a remembered upvote) stays still.
 *
 * Everything moves in the draw step: the hop is a graphics layer offset and the lids are drawn from an animated value read
 * inside the canvas, so nothing is composed or measured per frame. While nothing is happening there is no animation running
 * at all (the idle blink is a sleep between two short animations, and it ends when the owl leaves the screen). With reduced
 * motion the owl just stays still.
 */
@Composable
fun RuruOwl(size: Dp, modifier: Modifier = Modifier, hop: Int = 0, blink: Int = 0, idle: Boolean = false) {
    val reduce = LocalReduceMotion.current
    val lift = remember { Animatable(0f) }
    val lids = remember { Animatable(0f) }
    val firstHop = remember { hop }
    val firstBlink = remember { blink }
    LaunchedEffect(hop) {
        if (hop != firstHop && !reduce) {
            lift.animateTo(1f, tween(90, easing = FastOutSlowInEasing))
            lift.animateTo(0f, spring(dampingRatio = 0.35f, stiffness = Spring.StiffnessMedium))
        }
    }
    LaunchedEffect(blink) {
        if (blink != firstBlink && !reduce) blinkOnce(lids)
    }
    LaunchedEffect(idle, reduce) {
        if (idle && !reduce) {
            var n = 0
            while (true) {
                delay(IDLE_BLINK_MS + (n++ % 3) * 700L)
                blinkOnce(lids)
            }
        }
    }
    Canvas(
        modifier
            .size(size)
            .graphicsLayer { translationY = -lift.value * this.size.height * 0.14f },
    ) { drawOwl(lids.value) }
}

private suspend fun blinkOnce(lids: Animatable<Float, *>) {
    lids.animateTo(1f, tween(BLINK_MS))
    lids.animateTo(0f, tween(BLINK_MS))
}
