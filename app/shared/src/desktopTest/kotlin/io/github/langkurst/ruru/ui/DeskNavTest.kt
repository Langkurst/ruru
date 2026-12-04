package io.github.langkurst.ruru.ui

import io.github.langkurst.ruru.app.DeskPage
import kotlin.test.Test
import kotlin.test.assertEquals

/** The sidebar's two groups and the numbering of Ctrl+1... that follows them. */
class DeskNavTest {
    @Test
    fun `Night moves to This computer and the numbering follows the groups`() {
        val listed = listOf(DeskPage.Sound, DeskPage.Equaliser, DeskPage.Library, DeskPage.Night, DeskPage.Devices, DeskPage.Settings, DeskPage.Tools)
        val (headphones, computer) = deskNavGroups(listed)
        assertEquals(listOf(DeskPage.Sound, DeskPage.Equaliser, DeskPage.Library, DeskPage.Devices), headphones)
        assertEquals(listOf(DeskPage.Settings, DeskPage.Tools, DeskPage.Night), computer)
        assertEquals(headphones + computer, deskNavOrder(listed))
    }

    @Test
    fun `a group with no pages is empty and an unknown page goes in the first group`() {
        assertEquals(emptyList(), deskNavGroups(listOf(DeskPage.Sound)).second)
        assertEquals(emptyList(), deskNavGroups(listOf(DeskPage.Night)).first)
        assertEquals(listOf(DeskPage.Sleep, DeskPage.Sound), deskNavGroups(listOf(DeskPage.Sleep, DeskPage.Sound, DeskPage.Tools)).first)
    }

    @Test
    fun `the battery words are the string without its figure`() {
        assertEquals("Battery", batteryLabel("Battery 72%", 72))
        assertEquals("Battery, charging", batteryLabel("Battery 80%, charging", 80))
        assertEquals("\u30D0\u30C3\u30C6\u30EA\u30FC\u3001\u5145\u96FB\u4E2D", batteryLabel("\u30D0\u30C3\u30C6\u30EA\u30FC 80%\u3001\u5145\u96FB\u4E2D", 80))
        assertEquals("Battery", batteryLabel("Battery", 5))
    }
}
