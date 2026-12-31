package io.github.langkurst.ruru.ui.dance

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Paint
import android.graphics.Shader
import android.os.Build
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.nativeCanvas
import kotlin.math.ceil
import kotlin.math.floor

internal actual fun meshPainter(pixels: IntArray, width: Int, height: Int): MeshPainter {
    val picture = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
    // Smaller copies of the picture, so he does not sparkle when he is drawn smaller than it.
    picture.setHasMipMap(true)
    val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply { shader = BitmapShader(picture, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
    return object : MeshPainter {
        private var page: Bitmap? = null

        override fun paint(canvas: Canvas, mesh: Mesh, shrink: Float) {
            val target = canvas.nativeCanvas
            // Android 9 can't draw triangles with the graphics chip: there they are drawn into a picture first.
            if (Build.VERSION.SDK_INT >= 29 || !target.isHardwareAccelerated) triangles(target, mesh) else drawn(target, mesh)
        }

        private fun triangles(target: android.graphics.Canvas, mesh: Mesh) = target.drawVertices(
            android.graphics.Canvas.VertexMode.TRIANGLES, mesh.vertices * 2, mesh.pos, 0, mesh.uv, 0, mesh.color, 0, mesh.index, 0, mesh.indices, paint,
        )

        private fun drawn(target: android.graphics.Canvas, mesh: Mesh) {
            var left = Float.MAX_VALUE; var top = Float.MAX_VALUE; var right = -Float.MAX_VALUE; var bottom = -Float.MAX_VALUE
            for (i in 0 until mesh.vertices) {
                val x = mesh.pos[i * 2]; val y = mesh.pos[i * 2 + 1]
                if (x < left) left = x
                if (x > right) right = x
                if (y < top) top = y
                if (y > bottom) bottom = y
            }
            if (left >= right || top >= bottom) return
            val x = floor(left); val y = floor(top)
            val w = ceil(right - x).toInt().coerceIn(1, 2048); val h = ceil(bottom - y).toInt().coerceIn(1, 2048)
            val old = page
            // A little larger than needed, so a raised wing does not ask for a new one every frame.
            val room = if (old != null && old.width >= w && old.height >= h) old else Bitmap.createBitmap(w + w / 4, h + h / 4, Bitmap.Config.ARGB_8888).also { old?.recycle(); page = it }
            room.eraseColor(0)
            val inside = android.graphics.Canvas(room)
            inside.translate(-x, -y)
            triangles(inside, mesh)
            target.drawBitmap(room, x, y, null)
        }
    }
}
