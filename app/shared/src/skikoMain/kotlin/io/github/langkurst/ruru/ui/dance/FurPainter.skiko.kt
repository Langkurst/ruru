package io.github.langkurst.ruru.ui.dance

import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.nativeCanvas
import org.jetbrains.skia.BlendMode
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Paint
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.VertexMode

/** Computers and iPhones: Skia, which copies the lists when they are drawn, so they are always handed over whole (see [Mesh.filled]). */
internal actual fun furPainter(pixels: IntArray, width: Int, height: Int): FurPainter {
    val bytes = ByteArray(pixels.size * 4)
    for (i in pixels.indices) {
        val p = pixels[i]
        val a = p ushr 24
        // The colour is multiplied by how solid it is first, or the edges of the hairs would pick up the black between them.
        bytes[i * 4] = ((p and 255) * a / 255).toByte()
        bytes[i * 4 + 1] = ((p shr 8 and 255) * a / 255).toByte()
        bytes[i * 4 + 2] = ((p shr 16 and 255) * a / 255).toByte()
        bytes[i * 4 + 3] = a.toByte()
    }
    val image = Image.makeRaster(ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.PREMUL), bytes, width * 4)
    val paint = Paint().apply { shader = image.makeShader(FilterTileMode.CLAMP, FilterTileMode.CLAMP, SamplingMode.LINEAR) }
    return object : FurPainter {
        override fun paint(canvas: Canvas, mesh: Mesh) {
            canvas.nativeCanvas.drawVertices(VertexMode.TRIANGLES, mesh.pos, mesh.color, mesh.uv, mesh.index, BlendMode.MODULATE, paint)
        }
    }
}

internal actual val firstPace: Pace = Pace.Best
