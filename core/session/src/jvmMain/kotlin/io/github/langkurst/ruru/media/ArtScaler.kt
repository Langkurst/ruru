package io.github.langkurst.ruru.media

import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import javax.imageio.ImageReadParam

/**
 * Makes the small picture the Now Playing card draws from the cover an app gives (Windows and Linux).
 * The picture is read already shrunk where the format allows it, so a 3000 pixel cover never sits in memory
 * whole, and what comes out is at most [MAX_PX] pixels on a side (PNG), or null when it is not a picture.
 */
object ArtScaler {
    const val MAX_PX = 256
    private const val MAX_INPUT_BYTES = 8 * 1024 * 1024
    private const val MAX_SIDE = 12_000

    fun scale(bytes: ByteArray, maxPx: Int = MAX_PX): ByteArray? {
        if (bytes.isEmpty() || bytes.size > MAX_INPUT_BYTES) return null
        return try {
            val stream = ImageIO.createImageInputStream(ByteArrayInputStream(bytes)) ?: return null
            stream.use {
                val readers = ImageIO.getImageReaders(stream)
                if (!readers.hasNext()) return null
                val reader = readers.next()
                try {
                    reader.input = stream
                    val w = reader.getWidth(0)
                    val h = reader.getHeight(0)
                    if (w <= 0 || h <= 0 || w > MAX_SIDE || h > MAX_SIDE) return null
                    val param: ImageReadParam = reader.defaultReadParam
                    val subsample = (maxOf(w, h) / (maxPx * 2)).coerceAtLeast(1)
                    if (subsample > 1) param.setSourceSubsampling(subsample, subsample, 0, 0)
                    val image = reader.read(0, param) ?: return null
                    fit(image, maxPx)
                } finally {
                    reader.dispose()
                }
            }
        } catch (_: Exception) {
            null
        } catch (_: OutOfMemoryError) {
            null
        }
    }

    private fun fit(image: BufferedImage, maxPx: Int): ByteArray? {
        val longest = maxOf(image.width, image.height)
        val scale = if (longest > maxPx) maxPx.toDouble() / longest else 1.0
        val w = (image.width * scale).toInt().coerceAtLeast(1)
        val h = (image.height * scale).toInt().coerceAtLeast(1)
        val out = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
        val g = out.createGraphics()
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
            g.drawImage(image, 0, 0, w, h, null)
        } finally {
            g.dispose()
        }
        val png = ByteArrayOutputStream()
        return if (ImageIO.write(out, "png", png)) png.toByteArray() else null
    }
}
