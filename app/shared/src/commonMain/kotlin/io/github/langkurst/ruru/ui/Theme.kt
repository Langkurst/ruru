package io.github.langkurst.ruru.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearEasing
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
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.langkurst.ruru.ui.res.Res
import io.github.langkurst.ruru.ui.res.figtree_medium
import io.github.langkurst.ruru.ui.res.figtree_regular
import io.github.langkurst.ruru.ui.res.figtree_semibold
import io.github.langkurst.ruru.ui.res.rurugothic_regular
import io.github.langkurst.ruru.ui.res.rurumono_regular
import org.jetbrains.compose.resources.Font

/** Colours from docs/DESIGN.md ("Night watch": a mixing desk with the lights off), named after the ruru (morepork) and its night bush. */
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
    /** The accent, ember orange: the equaliser's plot, the chosen noise step, a switch that is on, the mark under a link. */
    val eye: Color,
    /** Words and marks on [eye]. */
    val onEye: Color,
    /** The second light, amber: the saved star, the volume arc, the flat line of the equaliser. */
    val amber: Color,
    /** A lit step under the chosen one (the noise steps). */
    val lit: Color,
    /** The one bright surface: the page you are on, the mode you are in. */
    val lamp: Color,
    val onLamp: Color,
    val alarm: Color,
    val calm: Color,
    val isDark: Boolean,
) {
    /** The unplayed ticks of the time track and other thin marks that must still be seen: ink at 40% (dark) or 52% (light), at least 3:1 on night (ThemeContrastTest). */
    val tickRest: Color get() = ink.copy(alpha = if (isDark) 0.40f else 0.52f)

    /** Whether [fill], anywhere on its way between a resting tile and [lamp], needs the words of [onLamp]: the lamp is white in the dark theme and near black in the light one. */
    fun isLamp(fill: Color): Boolean = (fill.luminance() > 0.3f) == isDark
}

private val DarkInk = Color(0xFFFFFFFF)
private val LightInk = Color(0xFF131112)
private val Ember = Color(0xFFFD4A22)
private val OnEmber = Color(0xFF1D0701)

val DarkColors = RuruColors(
    night = Color(0xFF080808), bough = Color(0xFF131112), bark = Color(0xFF2A2829), hover = Color(0xFF1F1D1E), frame = Color(0xFF353233),
    ink = DarkInk, ink2 = Color(0xFFC9C6C7), ink3 = Color(0xFF9C9899), ink4 = DarkInk.copy(alpha = 0.32f),
    line = Color.White.copy(alpha = 0.11f), lineSoft = Color.White.copy(alpha = 0.07f),
    eye = Ember, onEye = OnEmber, amber = Color(0xFFFFC51F), lit = Color(0xFF4A4748), lamp = Color.White, onLamp = Color(0xFF131112),
    alarm = Color(0xFFFF7D93), calm = Color(0xFF5BD08E), isDark = true,
)

/** The same desk with the lights on, for people whose computer is set to light. */
val LightColors = RuruColors(
    night = Color(0xFFF1EFF0), bough = Color(0xFFFFFFFF), bark = Color(0xFFE6E3E4), hover = Color(0xFFF0EEEF), frame = Color(0xFFDAD6D8),
    ink = LightInk, ink2 = Color(0xFF4A4748), ink3 = Color(0xFF625E5F), ink4 = LightInk.copy(alpha = 0.36f),
    line = Color.Black.copy(alpha = 0.11f), lineSoft = Color.Black.copy(alpha = 0.07f),
    eye = Ember, onEye = OnEmber, amber = Color(0xFFFFC51F), lit = Color(0xFFCBC6C8), lamp = LightInk, onLamp = Color.White,
    alarm = Color(0xFFB3123A), calm = Color(0xFF1E8A5A), isDark = false,
)

/**
 * Type from docs/DESIGN.md: Ruru Gothic (a round, geometric display face, Regular only) for titles, names and big figures, Figtree for everything
 * that is read, and Ruru Mono only for the connection reports. Figures that change use Figtree's tabular numbers, so nothing jumps.
 */
@Immutable
class RuruType(family: FontFamily, display: FontFamily = family, mono: FontFamily = family) {
    /** A big figure or name on a card: Gothic 34. */
    val big = TextStyle(fontFamily = display, fontWeight = FontWeight.Normal, fontSize = 34.sp, lineHeight = 38.sp, letterSpacing = (-0.68).sp)
    /** A page's title: Gothic 26. */
    val head = TextStyle(fontFamily = display, fontWeight = FontWeight.Normal, fontSize = 26.sp, lineHeight = 32.sp, letterSpacing = (-0.4).sp)
    /** A name on a tile: Gothic 15. */
    val tile = TextStyle(fontFamily = display, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 20.sp)
    val title = TextStyle(fontFamily = display, fontWeight = FontWeight.Normal, fontSize = 20.sp, lineHeight = 26.sp, letterSpacing = (-0.2).sp)
    /** The big clock on the alarm screen. */
    val page = TextStyle(fontFamily = display, fontWeight = FontWeight.Normal, fontSize = 30.sp, lineHeight = 34.sp)
    /** A dialog title on a phone. */
    val pagePhone = TextStyle(fontFamily = display, fontWeight = FontWeight.Normal, fontSize = 24.sp, lineHeight = 28.sp)
    /** The headphones' name. */
    val device = TextStyle(fontFamily = family, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 20.sp)
    /** Panel titles. */
    val section = TextStyle(fontFamily = family, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp)
    val body = TextStyle(fontFamily = family, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp)
    val bodyMedium = body.copy(fontWeight = FontWeight.Medium)
    val small = TextStyle(fontFamily = family, fontWeight = FontWeight.Normal, fontSize = 12.5.sp, lineHeight = 17.sp)
    /** Figures that change and status lines: Figtree with every digit as wide as the others. */
    val mono = TextStyle(fontFamily = family, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 17.sp, fontFeatureSettings = "tnum")
    val monoSmall = TextStyle(fontFamily = family, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 15.sp, fontFeatureSettings = "tnum")
    /** Group labels, in sentence case. */
    val group = TextStyle(fontFamily = family, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 18.sp)
    val figure = TextStyle(fontFamily = family, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp, fontFeatureSettings = "tnum")
    val figureMedium = figure
    /** The lines of a connection or headphones report, which are codes and must line up. */
    val report = TextStyle(fontFamily = mono, fontWeight = FontWeight.Normal, fontSize = 12.5.sp, lineHeight = 16.sp)
}

/** Corner radii from docs/DESIGN.md: cards 24, tiles 14, rows 12, buttons 8, app windows 10, and a full pill only for switches and small marks. */
object Shapes {
    val Panel = RoundedCornerShape(24.dp)
    val Tile = RoundedCornerShape(14.dp)
    val Row = RoundedCornerShape(12.dp)
    val Button = RoundedCornerShape(8.dp)
    val Window = RoundedCornerShape(10.dp)
    val Pill = RoundedCornerShape(50)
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

/** The colour for a link: ember, a little lighter on the dark cards and pulled towards the ink on the light ones, so it reads at 4.5 to 1. */
val RuruColors.link: Color get() = if (isDark) lerp(eye, Color.White, 0.18f) else lerp(eye, ink, 0.32f)

object Ruru {
    val colors: RuruColors
        @Composable @ReadOnlyComposable get() = LocalColors.current
    val type: RuruType
        @Composable @ReadOnlyComposable get() = LocalType.current
}

/** For things that move after a user action: the panel duration (300 ms) on the ease-out curve, or nothing with reduced motion. */
@Composable
fun <T> moveSpec(): FiniteAnimationSpec<T> = if (LocalReduceMotion.current) snap() else tween(Motion.PANEL_IN_MS, easing = Motion.EaseOut)

/** For hover and press tints: the fast duration (120 ms) on the ease-out curve; with reduced motion a plain fade of [Motion.REDUCED_FADE_MS]. */
@Composable
fun <T> hoverSpec(): FiniteAnimationSpec<T> =
    if (LocalReduceMotion.current) tween(Motion.REDUCED_FADE_MS, easing = LinearEasing) else tween(Motion.FAST_MS, easing = Motion.EaseOut)

@Composable
fun RuruTheme(dark: Boolean = isSystemInDarkTheme(), reduceMotion: Boolean = false, content: @Composable () -> Unit) {
    val family = FontFamily(
        Font(Res.font.figtree_regular, FontWeight.Normal),
        Font(Res.font.figtree_medium, FontWeight.Medium),
        Font(Res.font.figtree_semibold, FontWeight.SemiBold),
    )
    val display = FontFamily(Font(Res.font.rurugothic_regular, FontWeight.Normal))
    val mono = FontFamily(Font(Res.font.rurumono_regular, FontWeight.Normal))
    val type = remember(family, display, mono) { RuruType(family, display, mono) }
    CompositionLocalProvider(
        LocalColors provides if (dark) DarkColors else LightColors,
        LocalType provides type,
        LocalReduceMotion provides reduceMotion,
        content = content,
    )
}
