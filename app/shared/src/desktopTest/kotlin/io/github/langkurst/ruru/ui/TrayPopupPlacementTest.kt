package io.github.langkurst.ruru.ui

import kotlin.test.Test
import kotlin.test.assertEquals

class TrayPopupPlacementTest {
    private val screen = TrayPopupPlacement.Area(0, 0, 1920, 1040)

    @Test
    fun `a click on a bottom-right tray opens the menu above it, kept inside the screen`() {
        val (x, y) = TrayPopupPlacement.place(1880, 1050, 300, 420, screen)
        assertEquals(1920 - 300 - 8, x)
        assertEquals(1040 - 420 - 8, y) // the click is on the taskbar, below the work area, so the menu stops at its edge
    }

    @Test
    fun `a click near the top opens the menu below it`() {
        val (x, y) = TrayPopupPlacement.place(960, 10, 300, 420, screen)
        assertEquals(960 - 150, x)
        assertEquals(10 + 8, y)
    }

    @Test
    fun `a tall menu is held inside the top edge and a second screen's offset is respected`() {
        val second = TrayPopupPlacement.Area(1920, 0, 3840, 1080)
        val (x, y) = TrayPopupPlacement.place(1930, 1000, 300, 2000, second)
        assertEquals(1920 + 8, x)
        assertEquals(8, y)
    }
}
