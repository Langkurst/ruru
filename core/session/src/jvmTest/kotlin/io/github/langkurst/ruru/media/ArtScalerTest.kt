package io.github.langkurst.ruru.media

import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ArtScalerTest {
    private fun picture(w: Int, h: Int, format: String): ByteArray {
        val image = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        g.color = Color(200, 40, 40)
        g.fillRect(0, 0, w, h)
        g.dispose()
        return ByteArrayOutputStream().also { ImageIO.write(image, format, it) }.toByteArray()
    }

    private fun size(bytes: ByteArray): Pair<Int, Int> = ImageIO.read(ByteArrayInputStream(bytes)).let { it.width to it.height }

    @Test
    fun `a big cover is shrunk to fit 256 pixels and keeps its shape`() {
        val out = assertNotNull(ArtScaler.scale(picture(1200, 600, "jpg")))
        assertEquals(256 to 128, size(out))
        val square = assertNotNull(ArtScaler.scale(picture(640, 640, "png")))
        assertEquals(256 to 256, size(square))
    }

    @Test
    fun `a small cover is not stretched`() {
        assertEquals(100 to 80, size(assertNotNull(ArtScaler.scale(picture(100, 80, "png")))))
    }

    @Test
    fun `something that is not a picture gives nothing`() {
        assertNull(ArtScaler.scale(ByteArray(0)))
        assertNull(ArtScaler.scale("not a picture".toByteArray()))
        assertNull(ArtScaler.scale(ByteArray(9 * 1024 * 1024)))
    }

    @Test
    fun `the result is small enough to keep for one track`() {
        assertTrue(assertNotNull(ArtScaler.scale(picture(3000, 3000, "jpg"))).size < 200_000)
    }
}
