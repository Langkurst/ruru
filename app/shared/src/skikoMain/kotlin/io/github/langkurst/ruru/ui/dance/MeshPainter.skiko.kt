package io.github.langkurst.ruru.ui.dance

import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.nativeCanvas
import org.jetbrains.skia.BlendMode
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageFilter
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Matrix33
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.VertexMode
import org.jetbrains.skiko.OS
import org.jetbrains.skiko.hostOs

/** Computers and iPhones: Skia, which copies the lists when they are drawn, so they are always handed over whole (see [Mesh.filled]). */
internal actual fun meshPainter(pixels: IntArray, width: Int, height: Int): MeshPainter {
    val bytes = ByteArray(pixels.size * 4)
    for (i in pixels.indices) {
        val p = pixels[i]
        val a = p ushr 24
        // The colour is multiplied by how solid it is first, as Skia expects.
        bytes[i * 4] = ((p and 255) * a / 255).toByte()
        bytes[i * 4 + 1] = ((p shr 8 and 255) * a / 255).toByte()
        bytes[i * 4 + 2] = ((p shr 16 and 255) * a / 255).toByte()
        bytes[i * 4 + 3] = a.toByte()
    }
    val image = Image.makeRaster(ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.PREMUL), bytes, width * 4)
    val paint = Paint().apply { shader = image.makeShader(FilterTileMode.CLAMP, FilterTileMode.CLAMP, FilterMipmap(FilterMode.LINEAR, MipmapMode.LINEAR)) }
    return object : MeshPainter {
        // Only on computers. A phone's screen has finer dots, so its edges need it less, and it has not been timed there.
        override val doubles = hostOs == OS.Windows || hostOs == OS.Linux || hostOs == OS.MacOS
        private var layer: Paint? = null
        private var layerShrink = 0f

        override fun paint(canvas: Canvas, mesh: Mesh, shrink: Float) {
            val target = canvas.nativeCanvas
            if (shrink > .75f) { target.drawVertices(VertexMode.TRIANGLES, mesh.pos, mesh.color, mesh.uv, mesh.index, BlendMode.MODULATE, paint); return }
            var left = Float.MAX_VALUE; var top = Float.MAX_VALUE; var right = -Float.MAX_VALUE; var bottom = -Float.MAX_VALUE
            for (i in 0 until mesh.vertices) {
                val x = mesh.pos[i * 2]; val y = mesh.pos[i * 2 + 1]
                if (x < left) left = x
                if (x > right) right = x
                if (y < top) top = y
                if (y > bottom) bottom = y
            }
            if (left >= right || top >= bottom) return
            // He is painted at his list's own size into a layer, and the layer is shown smaller. The room around him is cut to where he is, so
            // the layer is no larger than he is.
            val smaller = layer?.takeIf { layerShrink == shrink }
                ?: Paint().apply { imageFilter = ImageFilter.makeMatrixTransform(Matrix33.makeScale(shrink), SamplingMode.LINEAR, null) }.also { layer?.close(); layer = it; layerShrink = shrink }
            target.save()
            target.clipRect(Rect.makeLTRB(left - 2, top - 2, right + 2, bottom + 2))
            target.saveLayer(null, smaller)
            target.scale(1 / shrink, 1 / shrink)
            target.drawVertices(VertexMode.TRIANGLES, mesh.pos, mesh.color, mesh.uv, mesh.index, BlendMode.MODULATE, paint)
            target.restore()
            target.restore()
        }
    }
}
