package io.github.langkurst.ruru.ui.dance

import androidx.compose.ui.graphics.Canvas

/** One frame of triangles, ready to paint in order: places on the screen, places in the picture, colours (alpha first) and three corners a triangle. */
internal class Mesh(room: Int, corners: Int) {
    val pos = FloatArray(room * 2)
    val uv = FloatArray(room * 2)
    val color = IntArray(room)
    val index = ShortArray(corners)
    var vertices = 0
        private set
    var indices = 0
        private set

    /** Clears what is left of the last frame, so the whole list may be painted: a triangle with all its corners in one place shows nothing. */
    fun filled(vertices: Int, indices: Int) {
        if (indices < this.indices) index.fill(0, indices, this.indices)
        this.vertices = vertices
        this.indices = indices
    }
}

/** Paints a [Mesh] from one picture. Each system has a call that takes a whole list of triangles at once, so a frame of the goose is one drawing step. */
internal interface MeshPainter {
    fun paint(canvas: Canvas, mesh: Mesh)
}

/** [pixels] are the picture's colours, alpha first and not multiplied in. */
internal expect fun meshPainter(pixels: IntArray, width: Int, height: Int): MeshPainter
