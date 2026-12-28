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
    val edge = Color(0xFF1B1008)
    val w = if (small) 6f else 4f
    when (accessory) {
        OwlAccessory.None -> Unit
        OwlAccessory.Beanie -> {
            val dome = Path().apply { moveTo(112f, 122f); cubicTo(112f, 34f, 288f, 34f, 288f, 122f); close() }
            drawPath(dome, Color(0xFFE0524A)); drawPath(dome, edge, style = Stroke(w))
            drawRect(Color(0xFFF6ECD8), Offset(108f, 112f), Size(184f, 24f)); drawRect(edge, Offset(108f, 112f), Size(184f, 24f), style = Stroke(w))
            drawCircle(Color(0xFFF6ECD8), 17f, Offset(200f, 44f)); drawCircle(edge, 17f, Offset(200f, 44f), style = Stroke(w))
        }
        OwlAccessory.TopHat -> {
            drawRect(Color(0xFF3A3F55), Offset(146f, 24f), Size(108f, 96f)); drawRect(edge, Offset(146f, 24f), Size(108f, 96f), style = Stroke(w))
            drawRect(Color(0xFFF2B33D), Offset(146f, 92f), Size(108f, 20f))
            drawRect(Color(0xFF3A3F55), Offset(112f, 118f), Size(176f, 16f)); drawRect(edge, Offset(112f, 118f), Size(176f, 16f), style = Stroke(w))
        }
        OwlAccessory.Bow -> {
            val a = Path().apply { moveTo(200f, 284f); lineTo(146f, 254f); lineTo(146f, 314f); close() }
            val b = Path().apply { moveTo(200f, 284f); lineTo(254f, 254f); lineTo(254f, 314f); close() }
            for (t in listOf(a, b)) { drawPath(t, Color(0xFFE0524A)); drawPath(t, edge, style = Stroke(w)) }
            drawCircle(Color(0xFFB03029), 12f, Offset(200f, 284f)); drawCircle(edge, 12f, Offset(200f, 284f), style = Stroke(w))
        }
        OwlAccessory.Glasses -> {
            // Square frames, so they do not read as a second ring around the eyes.
            val frame = Color(0xFF1B1008)
            for (cx in listOf(154f, 246f)) {
                drawRoundRect(Color(0x33BFE8FF), Offset(cx - 44f, 156f), Size(88f, 84f), androidx.compose.ui.geometry.CornerRadius(14f))
                drawRoundRect(frame, Offset(cx - 44f, 156f), Size(88f, 84f), androidx.compose.ui.geometry.CornerRadius(14f), style = Stroke(w + 2f))
            }
            drawLine(frame, Offset(198f, 190f), Offset(202f, 190f), w + 2f)
        }
        OwlAccessory.Scarf -> {
            val col = Color(0xFF2FA3B8)
            drawRoundRect(col, Offset(104f, 262f), Size(192f, 36f), androidx.compose.ui.geometry.CornerRadius(16f))
            drawRoundRect(edge, Offset(104f, 262f), Size(192f, 36f), androidx.compose.ui.geometry.CornerRadius(16f), style = Stroke(w))
            drawRect(col, Offset(238f, 290f), Size(34f, 70f)); drawRect(edge, Offset(238f, 290f), Size(34f, 70f), style = Stroke(w))
            if (!small) { drawRect(Color(0xFFF6ECD8), Offset(238f, 322f), Size(34f, 10f)); drawRect(Color(0xFFF6ECD8), Offset(238f, 342f), Size(34f, 10f)) }
        }
        OwlAccessory.Crown -> {
            val c = Path().apply {
                moveTo(134f, 140f); lineTo(128f, 64f); lineTo(166f, 100f); lineTo(200f, 48f)
                lineTo(234f, 100f); lineTo(272f, 64f); lineTo(266f, 140f); close()
            }
            drawPath(c, Color(0xFFFFD04A)); drawPath(c, edge, style = Stroke(w))
            if (!small) { drawCircle(Color(0xFFE0524A), 8f, Offset(200f, 118f)); drawCircle(Color(0xFF3E8E9E), 6f, Offset(160f, 124f)); drawCircle(Color(0xFF3E8E9E), 6f, Offset(240f, 124f)) }
        }
        OwlAccessory.Flower -> {
            for (i in 0 until 6) {
                val a = i * 1.0472f
                val o = Offset(278f + 22f * kotlin.math.cos(a), 112f + 22f * kotlin.math.sin(a))
                drawCircle(Color(0xFFFFFFFF), 17f, o); drawCircle(edge, 17f, o, style = Stroke(w - 1f))
            }
            drawCircle(Color(0xFFF2B33D), 13f, Offset(278f, 112f)); drawCircle(edge, 13f, Offset(278f, 112f), style = Stroke(w - 1f))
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
