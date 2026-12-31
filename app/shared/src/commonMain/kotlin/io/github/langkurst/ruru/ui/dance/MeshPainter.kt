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
    /**
     * Whether a list made at twice the size can be painted into a layer of its own and shrunk: every edge inside him is then smoothed, which the
     * soft strips alone can't do where one piece of him crosses another.
     */
    val doubles: Boolean get() = false

    /** [shrink] is how much smaller than the list he is shown: 1 for a list made at the size on show, a half for one made at twice the size. */
    fun paint(canvas: Canvas, mesh: Mesh, shrink: Float = 1f)
}

/** [pixels] are the picture's colours, alpha first and not multiplied in. */
internal expect fun meshPainter(pixels: IntArray, width: Int, height: Int): MeshPainter

/**
 * A picture whose see-through parts are cut out with no half tones gets a soft rim: each see-through dot beside a solid one takes its neighbours'
 * colour and part of their solidness. Solid dots are left alone, so nothing gets thinner and seams stay shut. A picture that already has half
 * tones is returned as it is.
 */
internal fun softRim(pixels: IntArray, width: Int, height: Int): IntArray {
    if (pixels.any { val a = it ushr 24; a in 1..254 }) return pixels
    val out = pixels.copyOf()
    for (y in 0 until height) for (x in 0 until width) {
        val i = y * width + x
        if (pixels[i] ushr 24 != 0) continue
        var weight = 0; var r = 0; var g = 0; var b = 0
        for (dy in -1..1) for (dx in -1..1) {
            val u = x + dx; val v = y + dy
            if (u < 0 || v < 0 || u >= width || v >= height) continue
            val p = pixels[v * width + u]
            if (p ushr 24 == 0) continue
            val w = if (dx == 0 || dy == 0) 2 else 1
            weight += w; r += (p shr 16 and 255) * w; g += (p shr 8 and 255) * w; b += (p and 255) * w
        }
        if (weight == 0) continue
        // Twelve is every neighbour solid; a dot beside a straight edge has five, which comes out a little under half.
        val a = (weight * 255 / 12).coerceAtMost(255)
        out[i] = (a shl 24) or (r / weight shl 16) or (g / weight shl 8) or (b / weight)
    }
    return out
}
