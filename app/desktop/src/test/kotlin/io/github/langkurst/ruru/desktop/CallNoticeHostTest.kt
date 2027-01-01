package io.github.langkurst.ruru.desktop

import java.awt.Rectangle
import kotlin.test.Test
import kotlin.test.assertEquals

class CallNoticeHostTest {
    private val area = Rectangle(0, 0, 2560, 1392)

    @Test
    fun theNoticeSitsInTheCorner() = assertEquals(2204 to 1306, CallNoticeHost.corner(area, 340, 70, 0))

    @Test
    fun theNoticeSitsAboveTheMiniPlayer() = assertEquals(2204 to 1228, CallNoticeHost.corner(area, 340, 70, 70))
}
