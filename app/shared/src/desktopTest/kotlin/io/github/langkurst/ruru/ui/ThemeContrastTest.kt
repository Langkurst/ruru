package io.github.langkurst.ruru.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import kotlin.math.pow
import kotlin.test.Test
import kotlin.test.assertTrue

/** WCAG contrast of the ink ramp on the page (night) and on panels (bough), both themes: ink and ink-2 at least 7, ink-3 at least 4.5. Ink-3 is also checked on bark, the selected row's colour, where it carries the second line of the row. */
class ThemeContrastTest {
    private fun channel(v: Float): Double = if (v <= 0.03928f) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)

    private fun luminance(c: Color): Double = 0.2126 * channel(c.red) + 0.7152 * channel(c.green) + 0.0722 * channel(c.blue)

    private fun contrast(fg: Color, bg: Color): Double {
        val a = luminance(fg.compositeOver(bg))
        val b = luminance(bg)
        return (maxOf(a, b) + 0.05) / (minOf(a, b) + 0.05)
    }

    private fun check(name: String, colours: RuruColors) {
        for ((surface, bg) in listOf("night" to colours.night, "bough" to colours.bough)) {
            val ink = contrast(colours.ink, bg)
            val ink2 = contrast(colours.ink2, bg)
            val ink3 = contrast(colours.ink3, bg)
            println("contrast $name on $surface: ink %.2f, ink-2 %.2f, ink-3 %.2f".format(ink, ink2, ink3))
            assertTrue(ink >= 7.0, "$name ink on $surface is $ink")
            assertTrue(ink2 >= 7.0, "$name ink-2 on $surface is $ink2")
            assertTrue(ink3 >= 4.5, "$name ink-3 on $surface is $ink3")
            val link = contrast(colours.link, bg)
            println("contrast $name on $surface: link %.2f".format(link))
            assertTrue(link >= 4.5, "$name link on $surface is $link")
        }
    }

    private fun checkOnBark(name: String, colours: RuruColors) {
        val ink3 = contrast(colours.ink3, colours.bark)
        println("contrast $name on bark: ink-3 %.2f".format(ink3))
        assertTrue(ink3 >= 4.5, "$name ink-3 on bark is $ink3")
    }

    private fun checkTicks(name: String, colours: RuruColors) {
        val rest = contrast(colours.tickRest, colours.night)
        println("contrast $name on night: unplayed tick %.2f".format(rest))
        assertTrue(rest >= 3.0, "$name unplayed time-track ticks on night are $rest (non-text marks need 3:1)")
        // ... and they stay apart from the played ones.
        assertTrue(contrast(colours.ink2, colours.night) > rest * 1.3, "$name played ticks are clearly stronger than the unplayed ones")
    }

    @Test
    fun `dark unplayed ticks have 3 to 1 on night`() = checkTicks("dark", DarkColors)

    @Test
    fun `light unplayed ticks have 3 to 1 on night`() = checkTicks("light", LightColors)

    @Test
    fun `dark ink-3 is readable on bark, the selected row`() = checkOnBark("dark", DarkColors)

    @Test
    fun `light ink-3 is readable on bark, the selected row`() = checkOnBark("light", LightColors)

    @Test
    fun `dark ink ramp is readable on night and bough`() = check("dark", DarkColors)

    @Test
    fun `light ink ramp is readable on night and bough`() = check("light", LightColors)

    /** The words on a mode's tile, at rest, under the pointer and chosen. They were white on light grey in the light theme until 1 January 2027. */
    private fun checkTiles(name: String, colours: RuruColors) {
        for ((state, fill) in listOf("rest" to colours.bark, "pointer" to colours.frame, "chosen" to colours.lamp)) {
            val words = contrast(if (colours.isLamp(fill)) colours.onLamp else colours.ink, fill)
            println("contrast $name mode tile, $state: %.2f".format(words))
            assertTrue(words >= 7.0, "$name mode name on a tile ($state) is $words")
        }
    }

    @Test
    fun `dark mode tiles are readable`() = checkTiles("dark", DarkColors)

    @Test
    fun `light mode tiles are readable`() = checkTiles("light", LightColors)
}
