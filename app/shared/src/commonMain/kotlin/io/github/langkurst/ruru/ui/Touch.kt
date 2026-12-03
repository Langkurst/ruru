package io.github.langkurst.ruru.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Makes what is inside at least [min] wide and tall (48 dp: what a thumb needs), the content kept in the middle at its own size.
 * It goes just inside the click handler and outside the drawing (the fill, the border, the padding), so the control looks exactly as before
 * and only the tappable area grows.
 */
fun Modifier.minTouch(min: Dp = 48.dp): Modifier = layout { measurable, constraints ->
    val floor = min.roundToPx()
    val placeable = measurable.measure(constraints)
    val w = maxOf(placeable.width, floor.coerceAtMost(constraints.maxWidth))
    val h = maxOf(placeable.height, floor.coerceAtMost(constraints.maxHeight))
    layout(w, h) { placeable.place((w - placeable.width) / 2, (h - placeable.height) / 2) }
}
