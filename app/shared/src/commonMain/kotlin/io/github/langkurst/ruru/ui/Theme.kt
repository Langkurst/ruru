package io.github.langkurst.ruru.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.langkurst.ruru.ui.res.Res
import io.github.langkurst.ruru.ui.res.monasans_medium
import io.github.langkurst.ruru.ui.res.monasans_regular
import io.github.langkurst.ruru.ui.res.monasans_semibold
import io.github.langkurst.ruru.ui.res.ebgaramond_regular
import io.github.langkurst.ruru.ui.res.rurumono_regular
import org.jetbrains.compose.resources.Font

/** Colours from docs/DESIGN.md, named after the ruru (morepork) and its night bush. */
@Immutable
data class RuruColors(
    val night: Color,
    val bough: Color,
    val bark: Color,
    /** Hover and press tint on rows. */
    val hover: Color,
    /** The recessed frame round app windows on the website. */
    val frame: Color,
    val ink: Color,
    val ink2: Color,
    val ink3: Color,
    val ink4: Color,
    val line: Color,
    val lineSoft: Color,
    val eye: Color,
    val onEye: Color,
    val alarm: Color,
    val calm: Color,
    val isDark: Boolean,
)

private val DarkInk = Color(0xFFEDECE6)
private val LightInk = Color(0xFF1A1914)

val DarkColors = RuruColors(
    night = Color(0xFF13120D), bough = Color(0xFF1A1914), bark = Color(0xFF25241E), hover = Color(0xFF201F19), frame = Color(0xFF2A2923),
    ink = DarkInk, ink2 = DarkInk.copy(alpha = 0.72f), ink3 = DarkInk.copy(alpha = 0.50f), ink4 = DarkInk.copy(alpha = 0.30f),
    line = Color.White.copy(alpha = 0.08f), lineSoft = Color.White.copy(alpha = 0.05f),
    eye = Color(0xFFE8C547), onEye = Color(0xFF1A1914), alarm = Color(0xFFFF6B5E), calm = Color(0xFF5BD08E), isDark = true,
)

val LightColors = RuruColors(
    night = Color(0xFFF7F6F1), bough = Color(0xFFFFFFFF), bark = Color(0xFFECEBE4), hover = Color(0xFFF1F0EA), frame = Color(0xFFE6E4DC),
    ink = LightInk, ink2 = LightInk.copy(alpha = 0.74f), ink3 = LightInk.copy(alpha = 0.62f), ink4 = LightInk.copy(alpha = 0.36f),
    line = Color.Black.copy(alpha = 0.09f), lineSoft = Color.Black.copy(alpha = 0.05f),
    eye = Color(0xFFD9AE12), onEye = Color(0xFF1A1914), alarm = Color(0xFFC23B3B), calm = Color(0xFF1E8A5A), isDark = false,
)

/** Type from docs/DESIGN.md: Mona Sans for words, Ruru Mono for figures and status lines, EB Garamond for page titles only. */
@Immutable
class RuruType(family: FontFamily, mono: FontFamily = family, serif: FontFamily = family) {
    val title = TextStyle(fontFamily = family, fontWeight = FontWeight.SemiBold, fontSize = 18.sp, lineHeight = 24.sp)
    /** The page title of the wide desktop layout: serif 26, Regular. */
    val page = TextStyle(fontFamily = serif, fontWeight = FontWeight.Normal, fontSize = 26.sp, lineHeight = 30.sp)
    /** The page title on a phone: serif 24. */
    val pagePhone = TextStyle(fontFamily = serif, fontWeight = FontWeight.Normal, fontSize = 24.sp, lineHeight = 28.sp)
    /** The device name in the wide layout's sidebar. */
    val device = TextStyle(fontFamily = family, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 20.sp)
    /** Panel titles. */
    val section = TextStyle(fontFamily = family, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp)
    val body = TextStyle(fontFamily = family, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.2.sp)
    val bodyMedium = body.copy(fontWeight = FontWeight.Medium)
    val small = TextStyle(fontFamily = family, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.1.sp)
    /** Figures that change, status lines, the activity line. Never bold. */
    val mono = TextStyle(fontFamily = mono, fontWeight = FontWeight.Normal, fontSize = 12.5.sp, lineHeight = 16.sp, letterSpacing = 0.sp)
    val monoSmall = TextStyle(fontFamily = mono, fontWeight = FontWeight.Normal, fontSize = 11.sp, lineHeight = 14.sp, letterSpacing = 0.sp)
    /** Group labels: the caller sets the text in capitals. */
    val group = TextStyle(fontFamily = family, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 16.sp, letterSpacing = 0.88.sp)
    // Figures are mono; changing values sit in fixed-width, end-aligned slots, so nothing jumps.
    val figure = TextStyle(fontFamily = mono, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 20.sp, letterSpacing = 0.sp)
    val figureMedium = figure
}

/** Corner radii from docs/DESIGN.md: panels 8, rows and inputs 6, app windows 10, a full pill for buttons and switches. */
object Shapes {
    val Panel = RoundedCornerShape(8.dp)
    val Row = RoundedCornerShape(6.dp)
    val Window = RoundedCornerShape(10.dp)
    val Pill = RoundedCornerShape(50)
}
/** One signature curve (Raycast's ease-out-quint), two durations. */
object Motion {
    val Quint = CubicBezierEasing(0.23f, 1f, 0.32f, 1f)
    const val MOVE_MS = 300
    const val HOVER_MS = 160

    /** A page change: the old page is gone by 150 ms, the new one starts at 80 ms and has risen into place by 330 ms. */
    const val PAGE_IN_MS = 250
    const val PAGE_DELAY_MS = 80
    const val PAGE_OUT_MS = 150
}

val LocalColors = staticCompositionLocalOf { DarkColors }
val LocalType = staticCompositionLocalOf<RuruType> { error("RuruTheme is missing") }
val LocalReduceMotion = staticCompositionLocalOf { false }

/** True inside the wide desktop layout, where panels sit on the content area. */
val LocalDesk = staticCompositionLocalOf { false }

/** How a [Panel] is drawn: as a card (a raised, bordered box) or as a flat section of a pane (no box, a hairline above it). */
enum class PanelStyle { Card, Section }

/** [PanelStyle.Card] everywhere except the wide Sound page's detail pane, which provides [PanelStyle.Section]. */
val LocalPanelStyle = staticCompositionLocalOf { PanelStyle.Card }

/**
 * The colour for a link: the owl-yellow in the dark theme; in the light theme the yellow is too pale for text on white,
 * so it is pulled a good way towards the ink.
 */
val RuruColors.link: Color get() = if (isDark) eye else lerp(eye, ink, 0.5f)

object Ruru {
    val colors: RuruColors
        @Composable @ReadOnlyComposable get() = LocalColors.current
    val type: RuruType
        @Composable @ReadOnlyComposable get() = LocalType.current
}

/** For things that move after a user action: 300ms quint, or nothing with reduced motion. */
@Composable
fun <T> moveSpec(): FiniteAnimationSpec<T> = if (LocalReduceMotion.current) snap() else tween(Motion.MOVE_MS, easing = Motion.Quint)

/** For hover and press tints: 160ms quint, or nothing with reduced motion. */
@Composable
fun <T> hoverSpec(): FiniteAnimationSpec<T> = if (LocalReduceMotion.current) snap() else tween(Motion.HOVER_MS, easing = Motion.Quint)

@Composable
fun RuruTheme(dark: Boolean = isSystemInDarkTheme(), reduceMotion: Boolean = false, content: @Composable () -> Unit) {
    val family = FontFamily(
        Font(Res.font.monasans_regular, FontWeight.Normal),
        Font(Res.font.monasans_medium, FontWeight.Medium),
        Font(Res.font.monasans_semibold, FontWeight.SemiBold),
    )
    val mono = FontFamily(Font(Res.font.rurumono_regular, FontWeight.Normal))
    val serif = FontFamily(Font(Res.font.ebgaramond_regular, FontWeight.Normal))
    val type = remember(family, mono, serif) { RuruType(family, mono, serif) }
    CompositionLocalProvider(
        LocalColors provides if (dark) DarkColors else LightColors,
        LocalType provides type,
        LocalReduceMotion provides reduceMotion,
        content = content,
    )
}
