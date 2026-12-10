package io.github.langkurst.ruru.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.sin

/**
 * The "Music visuals" setting. Off unless a platform turns it on (today only the desktop app offers the switch), so phones never
 * run the animation and the setting costs them nothing. Nothing here listens to audio: the wave moves while the playing app
 * says it is playing, and its shape does not follow the sound.
 */
object MusicVisuals {
    var enabled by mutableStateOf(false)
}

/**
 * A few slow lines drifting across the player bar while a song plays. They are drawn in the quiet line colour, behind the buttons,
 * fade in and out over 180ms, and are not composed at all when the setting is off, nothing is playing or reduced motion is on, so
 * the frame clock is idle then. The phase is read while drawing, so a frame redraws one layer and recomposes nothing.
 */
@Composable
internal fun BoxScope.MusicWaves(playing: Boolean) {
    val reduce = LocalReduceMotion.current
    val wanted = MusicVisuals.enabled && playing && !reduce
    val fade = remember { Animatable(0f) }
    LaunchedEffect(wanted) { fade.animateTo(if (wanted) 1f else 0f, tween(Motion.BASE_MS)) }
    if (!wanted && fade.value == 0f) return
    val c = Ruru.colors
    val phase by rememberInfiniteTransition().animateFloat(0f, 1f, infiniteRepeatable(tween(14_000, easing = LinearEasing), RepeatMode.Restart))
    Box(
        Modifier.matchParentSize().drawBehind {
            val a = fade.value
            val path = Path()
            val h = size.height
            val lines = listOf(
                Triple(0.46f, 0.16f, 1.0f),
                Triple(0.58f, 0.11f, -1.6f),
                Triple(0.36f, 0.08f, 2.3f),
            )
            lines.forEachIndexed { i, (mid, amp, speed) ->
                path.reset()
                val steps = 48
                for (s in 0..steps) {
                    val x = size.width * s / steps
                    val t = s / steps.toFloat()
                    val y = h * (mid + amp * sin(2 * PI * (t * (1.2f + i * 0.35f) + phase * speed)).toFloat())
                    if (s == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(path, c.ink3.copy(alpha = (0.20f - i * 0.05f) * a), style = Stroke(1.dp.toPx()))
            }
        },
    )
}
