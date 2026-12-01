package io.github.langkurst.ruru.platform.windows

import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class WinSystemTest {
    @Test
    fun `Windows says how the person writes the time`() {
        if (!System.getProperty("os.name").startsWith("Windows")) return
        val clock = assertNotNull(WinSystem.clockFormat(), "GetLocaleInfoEx gave nothing")
        assertTrue('m' in clock.pattern, "no minutes in ${clock.pattern}")
        assertTrue('h' in clock.pattern || 'H' in clock.pattern, "no hours in ${clock.pattern}")
    }
}
