package io.github.langkurst.ruru.desktop

import java.awt.Rectangle
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MiniPlayerScreenTest {
    private val main = Rectangle(0, 0, 2560, 1440)
    private val second = Rectangle(-1920, 154, 1920, 1080)

    @Test
    fun theMiniPlayerFollowsTheWindowToItsScreen() {
        assertEquals(1, screenIndex(Rectangle(-1800, 200, 1200, 800), listOf(main, second)))
        assertEquals(0, screenIndex(Rectangle(300, 200, 1200, 800), listOf(main, second)))
    }

    @Test
    fun aScreenThatIsGoneOrAMinimisedWindowPicksNone() {
        assertNull(screenIndex(Rectangle(-1800, 200, 1200, 800), listOf(main)))
        assertNull(screenIndex(Rectangle(-32000, -32000, 160, 28), listOf(main, second)))
        assertNull(screenIndex(null, listOf(main)))
    }
}
