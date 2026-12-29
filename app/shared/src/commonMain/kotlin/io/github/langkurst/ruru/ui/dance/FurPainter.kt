package io.github.langkurst.ruru.ui.dance

import androidx.compose.ui.graphics.Canvas

/** Paints a [Mesh] from one picture. Each system has a call that takes a whole list of triangles at once, so a frame of Ruru is one drawing step. */
internal interface FurPainter {
    fun paint(canvas: Canvas, mesh: Mesh)
}

/** [pixels] are the picture's colours, alpha first and not multiplied in. */
internal expect fun furPainter(pixels: IntArray, width: Int, height: Int): FurPainter

/** The pace to begin with: phones start with the thinner fur, which on a small screen looks the same. */
internal expect val firstPace: Pace
