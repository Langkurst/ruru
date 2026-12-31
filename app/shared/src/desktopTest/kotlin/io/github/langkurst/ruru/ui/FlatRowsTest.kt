@file:OptIn(androidx.compose.ui.InternalComposeUiApi::class)

package io.github.langkurst.ruru.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The pieces the flat pages share: the label column that widens with its pane, the label that wraps, and the padding that gives way before a word is cut. */
class FlatRowsTest {
    @Test
    fun `the label column is 150dp in a narrow pane and 180dp past 640dp`() {
        assertEquals(150.dp, controlLabelWidth(0.dp))
        assertEquals(150.dp, controlLabelWidth(640.dp))
        assertEquals(180.dp, controlLabelWidth(641.dp))
        assertEquals(180.dp, controlLabelWidth(900.dp))
    }

    private fun heightOfRow(label: String, pane: Int): Int? {
        var height = 0
        val scene = try {
            ImageComposeScene(width = pane, height = 300, density = Density(1f)) {
                RuruTheme(dark = true) {
                    CompositionLocalProvider(LocalPaneWidth provides pane.dp, LocalDesk provides true) {
                        Box(Modifier.width(pane.dp)) {
                            ControlRow(label, Modifier.onSizeChanged { height = it.height }) { Box(Modifier.width(40.dp)) }
                        }
                    }
                }
            }
        } catch (e: Throwable) {
            if (e is AssertionError) throw e
            // Reported as skipped (an assumption), not passed: a test that drew nothing has proved nothing.
            org.junit.Assume.assumeNoException("no native Skia here", e)
            return null
        }
        try {
            scene.render(0L).close()
        } finally {
            scene.close()
        }
        return height
    }

    @Test
    fun `a long label takes a second line and the row grows instead of cutting it`() {
        val short = heightOfRow("Wind", 500) ?: return
        val long = heightOfRow("Geräuschunterdrückung und Umgebungsmodus der Kopfhörer", 500) ?: return
        assertTrue(long > short, "the row did not grow for a long label: short=$short long=$long")
        // Two lines, no more: the third is cut.
        val huge = heightOfRow("Geräuschunterdrückung ".repeat(12), 500) ?: return
        assertEquals(long, huge, "the label may take two lines, not three")
    }

    @Test
    fun `a label whose longest word does not fit the column never breaks inside the word`() {
        // 400dp phone, 16dp sides, a slider with a figure: "Geräuschunterdrückung" is about 150dp wide at 14sp.
        val fits = labelLayout(longestWord = 60.dp, pane = 400.dp, side = 16.dp, hasFigure = true)
        assertEquals(LabelLayout.Beside(104.dp), fits, "a short word keeps the 104dp column")
        val wider = labelLayout(longestWord = 120.dp, pane = 400.dp, side = 16.dp, hasFigure = true)
        assertEquals(LabelLayout.Beside(128.dp), wider, "a longer word widens the column to the word")
        // The slider keeps 120dp: 400 - 32 - 66 (figure) - 120 = 182dp is the most the label may take.
        val tooLong = labelLayout(longestWord = 190.dp, pane = 400.dp, side = 16.dp, hasFigure = true)
        assertEquals(LabelLayout.Above, tooLong, "a word that would squeeze the slider puts the label on its own line")
        // Without a figure the control gets the figure's room as well.
        assertEquals(LabelLayout.Beside(198.dp), labelLayout(190.dp, 400.dp, 16.dp, false))
        // A pane that did not say its width leaves the column as it was.
        assertEquals(LabelLayout.Beside(150.dp), labelLayout(190.dp, 0.dp, 16.dp, true))
    }

    @Test
    fun `a label that fits the column is laid out exactly as before`() {
        assertEquals(LabelLayout.Beside(150.dp), labelLayout(70.dp, 560.dp, 20.dp, true))
        assertEquals(LabelLayout.Beside(180.dp), labelLayout(70.dp, 900.dp, 20.dp, true))
    }

    private fun starSize(desk: Boolean): Int? {
        var size = 0
        val scene = try {
            ImageComposeScene(width = 200, height = 200, density = Density(1f)) {
                RuruTheme(dark = true) {
                    CompositionLocalProvider(LocalDesk provides desk) {
                        Box(Modifier.onSizeChanged { size = it.width }) { FavouriteStar("Quiet", false) { } }
                    }
                }
            }
        } catch (e: Throwable) {
            if (e is AssertionError) throw e
            org.junit.Assume.assumeNoException("no native Skia here", e)
            return null
        }
        try {
            scene.render(0L).close()
        } finally {
            scene.close()
        }
        return size
    }

    @Test
    fun `the favourite star has a 48dp tap area on a phone and 32dp on a computer`() {
        assertEquals(48, starSize(desk = false) ?: return)
        assertEquals(32, starSize(desk = true) ?: return)
    }

    private fun widthOf(slot: Int): Pair<Int, Int>? {
        var inner = 0
        val scene = try {
            ImageComposeScene(width = 400, height = 100, density = Density(1f)) {
                RuruTheme(dark = true) {
                    Box(Modifier.width(slot.dp)) {
                        Box(Modifier.onSizeChanged { inner = it.width }.shrinkingPadding(12.dp).width(60.dp))
                    }
                }
            }
        } catch (e: Throwable) {
            if (e is AssertionError) throw e
            // Reported as skipped (an assumption), not passed: a test that drew nothing has proved nothing.
            org.junit.Assume.assumeNoException("no native Skia here", e)
            return null
        }
        try {
            scene.render(0L).close()
        } finally {
            scene.close()
        }
        return slot to inner
    }

    @Test
    fun `padding shrinks to fit a narrow slot before the content is squeezed`() {
        val roomy = widthOf(200) ?: return
        assertEquals(84, roomy.second, "with room, 12dp each side around the 60dp content")
        val snug = widthOf(66) ?: return
        assertEquals(66, snug.second, "the padding gave way to fit the slot: $snug")
        val tight = widthOf(60) ?: return
        assertEquals(60, tight.second, "no padding left, the content keeps its full width: $tight")
    }
}
