package io.github.langkurst.ruru.ui.dance

import androidx.compose.ui.graphics.Canvas

/** Paints a [Mesh] from one picture. Each system has a call that takes a whole list of triangles at once, so a frame of the goose is one drawing step. */
internal interface MeshPainter {
    fun paint(canvas: Canvas, mesh: Mesh)
}

/** [pixels] are the picture's colours, alpha first and not multiplied in. */
internal expect fun meshPainter(pixels: IntArray, width: Int, height: Int): MeshPainter
