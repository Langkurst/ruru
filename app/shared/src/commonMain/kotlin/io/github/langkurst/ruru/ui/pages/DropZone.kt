package io.github.langkurst.ruru.ui.pages

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.langkurst.ruru.app.eq.DropHover
import io.github.langkurst.ruru.app.eq.FileDropState
import io.github.langkurst.ruru.ui.LocalReduceMotion
import io.github.langkurst.ruru.ui.Ruru
import io.github.langkurst.ruru.ui.Txt
import io.github.langkurst.ruru.ui.res.*
import org.jetbrains.compose.resources.stringResource

/** The window's drag and drop state, when the system has one (a computer). The Equaliser page draws its drop zone from it. */
internal val LocalFileDrop = staticCompositionLocalOf<FileDropState?> { null }

/**
 * The drop zone that fades in over the curve while a file is dragged over the window. It is drawn on top of the curve's panel and
 * changes no layout: only its opacity, its scale and a few dp of lift move, on a spring that runs on the frame clock (so a test or a
 * snapshot can step it). With reduced motion it appears and goes at once.
 *
 *  - [DropHover.Profile]: "Drop to add this sound setting", with a soft ring around it.
 *  - [DropHover.Other]: a quiet "Ruru can add .ruru-eq and AutoEq files", no ring.
 */
@Composable
internal fun DropZone(hover: DropHover, modifier: Modifier = Modifier) {
    val c = Ruru.colors
    val reduce = LocalReduceMotion.current
    val progress = remember { Animatable(0f) }
    // Keep showing the last message while the zone fades out, so the words do not change as it goes.
    var shown by remember { mutableStateOf(hover) }
    if (hover != DropHover.None) shown = hover
    LaunchedEffect(hover, reduce) {
        val target = if (hover == DropHover.None) 0f else 1f
        if (reduce) progress.snapTo(target) else progress.animateTo(target, spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow))
    }
    val p = progress.value
    if (p <= 0.001f && hover == DropHover.None) return
    val ready = shown == DropHover.Profile
    val text = stringResource(if (ready) Res.string.drop_ready else Res.string.drop_other)
    Box(
        modifier
            .fillMaxSize()
            .graphicsLayer {
                alpha = p.coerceIn(0f, 1f)
                // A slight lift: it settles up from a few dp lower and a touch smaller. Nothing around it moves.
                val lift = 0.985f + 0.015f * p
                scaleX = lift
                scaleY = lift
                translationY = (1f - p) * 6.dp.toPx()
            }
            .semantics { liveRegion = LiveRegionMode.Polite },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val radius = CornerRadius(8.dp.toPx())
            // The panel is covered with a flat veil, so the curve under it reads as paused.
            drawRoundRect(c.night.copy(alpha = if (ready) 0.9f else 0.88f), cornerRadius = radius)
            if (ready) {
                // The soft glow: two flat rings, the outer one fainter and wider, then the border itself.
                val outer = 5.dp.toPx()
                drawRoundRect(
                    c.ink.copy(alpha = 0.07f), Offset(-outer / 2f + 1.dp.toPx(), -outer / 2f + 1.dp.toPx()),
                    Size(size.width - 2.dp.toPx() + outer, size.height - 2.dp.toPx() + outer), radius, Stroke(outer),
                )
                drawRoundRect(c.ink.copy(alpha = 0.14f), Offset(3.dp.toPx(), 3.dp.toPx()), Size(size.width - 6.dp.toPx(), size.height - 6.dp.toPx()), radius, Stroke(3.dp.toPx()))
                drawRoundRect(c.ink.copy(alpha = 0.55f), Offset(1.dp.toPx(), 1.dp.toPx()), Size(size.width - 2.dp.toPx(), size.height - 2.dp.toPx()), radius, Stroke(1.5.dp.toPx()))
            } else {
                drawRoundRect(c.ink.copy(alpha = 0.16f), Offset(1.dp.toPx(), 1.dp.toPx()), Size(size.width - 2.dp.toPx(), size.height - 2.dp.toPx()), radius, Stroke(1.dp.toPx()))
            }
        }
        Txt(
            text,
            if (ready) Ruru.type.bodyMedium else Ruru.type.body,
            if (ready) c.ink else c.ink2,
            Modifier.padding(horizontal = 24.dp),
            align = TextAlign.Center,
        )
    }
}
