package io.github.langkurst.ruru.ui

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke

/** Fur colours for the owl. [Brown] is the original. Each is a light, middle and dark shade plus the wing pair. */
enum class OwlFur(val light: Color, val mid: Color, val dark: Color, val wingTop: Color, val wingBottom: Color) {
    Brown(Color(0xFFBC8150), Color(0xFF8A5532), Color(0xFF5E361D), Color(0xFF7A4A2A), Color(0xFF4E2C17)),
    Grey(Color(0xFFB4B8C0), Color(0xFF7D828C), Color(0xFF50545D), Color(0xFF6B707A), Color(0xFF3F434B)),
    Snow(Color(0xFFF4F1EA), Color(0xFFD3CEC3), Color(0xFFA39D90), Color(0xFFC2BCAE), Color(0xFF8F897C)),
    Rust(Color(0xFFD98A4E), Color(0xFFB0602B), Color(0xFF7A3C15), Color(0xFF9A5022), Color(0xFF65310F)),
    Midnight(Color(0xFF5A6A94), Color(0xFF38456B), Color(0xFF212A45), Color(0xFF2F3A5C), Color(0xFF1A2239)),
    Moss(Color(0xFF8FAE6A), Color(0xFF63844A), Color(0xFF3F5A2D), Color(0xFF55743C), Color(0xFF334A24)),
    Rose(Color(0xFFE5A3B4), Color(0xFFC27388), Color(0xFF8A4659), Color(0xFFAD6075), Color(0xFF703848)),
}

/** Things the owl can wear. [None] is the plain owl. */
enum class OwlAccessory { None, Beanie, TopHat, Bow, Glasses, Scarf, Crown, Flower }

/** How one person's owl looks. It is saved on the device and needs no account. */
data class OwlLook(val fur: OwlFur = OwlFur.Brown, val accessory: OwlAccessory = OwlAccessory.None) {
    /** A short saved form such as "Rust:Crown". */
    fun encode(): String = "${fur.name}:${accessory.name}"

    companion object {
        val Default = OwlLook()

        /** Reads [encode]'s form. Anything it does not know falls back to the plain owl. */
        fun decode(text: String?): OwlLook {
            val parts = text?.split(':') ?: return Default
            val fur = OwlFur.entries.firstOrNull { it.name == parts.getOrNull(0) } ?: OwlFur.Brown
            val acc = OwlAccessory.entries.firstOrNull { it.name == parts.getOrNull(1) } ?: OwlAccessory.None
            return OwlLook(fur, acc)
        }
    }
}

/** The look the owls in the app wear. */
val LocalOwlLook = compositionLocalOf { OwlLook.Default }

private val Ink = Color(0xFF24140B)

/** Draws [accessory] on the 400 by 400 owl cell. Fine detail is left out when [small]. */
internal fun DrawScope.drawAccessory(accessory: OwlAccessory, small: Boolean) {
    when (accessory) {
        OwlAccessory.None -> Unit
        OwlAccessory.Beanie -> {
            val dome = Path().apply {
                moveTo(120f, 150f); cubicTo(120f, 70f, 280f, 70f, 280f, 150f); close()
            }
            drawPath(dome, Color(0xFFD1493F))
            drawRect(Color(0xFFF2E6D0), Offset(116f, 138f), Size(168f, 24f))
            drawCircle(Color(0xFFF2E6D0), 16f, Offset(200f, 84f))
        }
        OwlAccessory.TopHat -> {
            drawRect(Ink, Offset(150f, 56f), Size(100f, 86f))
            drawRect(Color(0xFFB8322E), Offset(150f, 116f), Size(100f, 14f))
            drawRect(Ink, Offset(122f, 138f), Size(156f, 12f))
        }
        OwlAccessory.Bow -> {
            val a = Path().apply { moveTo(200f, 292f); lineTo(160f, 270f); lineTo(160f, 314f); close() }
            val b = Path().apply { moveTo(200f, 292f); lineTo(240f, 270f); lineTo(240f, 314f); close() }
            drawPath(a, Color(0xFFD1493F)); drawPath(b, Color(0xFFD1493F))
            drawCircle(Color(0xFF9E2F28), 9f, Offset(200f, 292f))
        }
        OwlAccessory.Glasses -> {
            val w = if (small) 7f else 5f
            drawCircle(Ink, 38f, Offset(154f, 198f), style = Stroke(w))
            drawCircle(Ink, 38f, Offset(246f, 198f), style = Stroke(w))
            drawLine(Ink, Offset(190f, 198f), Offset(210f, 198f), w)
        }
        OwlAccessory.Scarf -> {
            drawRect(Color(0xFF3E8E9E), Offset(118f, 276f), Size(164f, 26f))
            drawRect(Color(0xFF3E8E9E), Offset(236f, 296f), Size(26f, 62f))
            if (!small) drawRect(Color(0xFFF2E6D0), Offset(236f, 326f), Size(26f, 8f))
        }
        OwlAccessory.Crown -> {
            val c = Path().apply {
                moveTo(144f, 146f); lineTo(144f, 100f); lineTo(172f, 124f); lineTo(200f, 88f)
                lineTo(228f, 124f); lineTo(256f, 100f); lineTo(256f, 146f); close()
            }
            drawPath(c, Color(0xFFF2B33D))
            if (!small) drawCircle(Color(0xFFD1493F), 6f, Offset(200f, 128f))
        }
        OwlAccessory.Flower -> {
            val petals = Color(0xFFFF9A8A)
            for (i in 0 until 5) {
                val a = i * 1.2566f
                drawCircle(petals, 12f, Offset(268f + 14f * kotlin.math.cos(a), 128f + 14f * kotlin.math.sin(a)))
            }
            drawCircle(Color(0xFFF2B33D), 8f, Offset(268f, 128f))
        }
    }
}

/** Holds the owl's look and keeps it in the settings, so it survives a restart. It needs no account and nothing is sent anywhere. */
class OwlLookStore(private val settings: io.github.langkurst.ruru.app.settings.SettingsStore) {
    private val state = androidx.compose.runtime.mutableStateOf(OwlLook.decode(settings.getString(KEY)))
    val look: OwlLook get() = state.value

    fun set(next: OwlLook) {
        state.value = next
        settings.putString(KEY, next.encode())
    }

    private companion object {
        const val KEY = "owl.look"
    }
}

val LocalOwlLookStore = compositionLocalOf<OwlLookStore?> { null }
