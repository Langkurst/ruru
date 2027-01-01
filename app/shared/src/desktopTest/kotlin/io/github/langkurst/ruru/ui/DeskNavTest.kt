package io.github.langkurst.ruru.ui

import io.github.langkurst.ruru.app.DeskPage
import kotlin.test.Test
import kotlin.test.assertEquals

/** The pages of the top bar, the two that open from Settings, and the numbering of Ctrl+1... that follows the bar. */
class DeskNavTest {
    @Test
    fun `the bar has the five pages in order and Night and Tools are rows in Settings`() {
        val listed = listOf(DeskPage.Sound, DeskPage.Equaliser, DeskPage.Library, DeskPage.Night, DeskPage.Devices, DeskPage.Settings, DeskPage.Tools)
        assertEquals(listOf(DeskPage.Sound, DeskPage.Library, DeskPage.Equaliser, DeskPage.Devices, DeskPage.Settings), deskNavOrder(listed))
        assertEquals(listOf(DeskPage.Night, DeskPage.Tools), settingsRows(listed))
    }

    @Test
    fun `a page that is not listed is in neither place`() {
        assertEquals(listOf(DeskPage.Equaliser, DeskPage.Settings), deskNavOrder(listOf(DeskPage.Equaliser, DeskPage.Settings, DeskPage.Tools)))
        assertEquals(listOf(DeskPage.Tools), settingsRows(listOf(DeskPage.Equaliser, DeskPage.Settings, DeskPage.Tools)))
        assertEquals(emptyList(), settingsRows(listOf(DeskPage.Sound)))
    }

    @Test
    fun `Settings stays lit while a page it opened is shown`() {
        assertEquals(DeskPage.Settings, litInBar(DeskPage.Night))
        assertEquals(DeskPage.Settings, litInBar(DeskPage.Tools))
        for (page in DeskPage.entries - DeskPage.Night - DeskPage.Tools) assertEquals(page, litInBar(page))
    }

    @Test
    fun `the battery words are the string without its figure`() {
        assertEquals("Battery", batteryLabel("Battery 72%", 72))
        assertEquals("Battery, charging", batteryLabel("Battery 80%, charging", 80))
        assertEquals("\u30D0\u30C3\u30C6\u30EA\u30FC\u3001\u5145\u96FB\u4E2D", batteryLabel("\u30D0\u30C3\u30C6\u30EA\u30FC 80%\u3001\u5145\u96FB\u4E2D", 80))
        assertEquals("Battery", batteryLabel("Battery", 5))
    }
}
