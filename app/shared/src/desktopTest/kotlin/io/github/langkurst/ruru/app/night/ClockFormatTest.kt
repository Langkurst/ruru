package io.github.langkurst.ruru.app.night

import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ClockFormatTest {
    @Test
    fun `Windows patterns are read as 24 hour or 12 hour`() {
        assertTrue(uses24Hours("HH:mm"))
        assertTrue(uses24Hours("H:mm"))
        assertFalse(uses24Hours("h:mm tt"))
        assertFalse(uses24Hours("hh:mm tt"))
        assertFalse(uses24Hours("h:mm 'H' tt"), "text in quotes is not an hour")
    }

    @Test
    fun `times are written the way the pattern says`() {
        assertEquals("22:30", formatTime("HH:mm", 22, 30, "AM", "PM"))
        assertEquals("7:05", formatTime("H:mm", 7, 5, "AM", "PM"))
        assertEquals("10:30 PM", formatTime("h:mm tt", 22, 30, "AM", "PM"))
        assertEquals("12:00 AM", formatTime("hh:mm tt", 0, 0, "AM", "PM"))
        assertEquals("12:15 pm", formatTime("h:mm tt", 12, 15, "am", "pm"))
        assertEquals("下午 9:05", formatTime("tt h:mm", 21, 5, "上午", "下午"))
        assertEquals("22.30 Uhr", formatTime("HH.mm 'Uhr'", 22, 30, "AM", "PM"))
    }

    @Test
    fun `the operating system's own setting wins over the region`() {
        // A British PC set to 12 hours, a US PC set to 24 hours.
        assertEquals("10:30 PM", clockOf(OsClock("h:mm tt", "AM", "PM"), Locale.UK).let { formatTime(it.pattern, 22, 30, it.am, it.pm) })
        assertTrue(uses24Hours(clockOf(OsClock("HH:mm", "AM", "PM"), Locale.US).pattern))
    }

    @Test
    fun `without a system setting the region decides, with no locale data needed`() {
        // The packaged runtime has no jdk.localedata, so Java's own en_GB pattern is 12 hour: the region rule must not rely on it.
        assertTrue(uses24Hours(clockOf(null, Locale.UK).pattern), "en_GB")
        assertTrue(uses24Hours(clockOf(null, Locale.GERMANY).pattern), "de_DE")
        assertTrue(uses24Hours(clockOf(null, Locale.JAPAN).pattern), "ja_JP")
        assertFalse(uses24Hours(clockOf(null, Locale.US).pattern), "en_US")
        assertFalse(uses24Hours(clockOf(null, Locale.of("en", "NZ")).pattern), "en_NZ")
        assertFalse(uses24Hours(clockOf(null, Locale.of("en", "AU")).pattern), "en_AU")
        assertFalse(uses24Hours(clockOf(null, Locale.KOREA).pattern), "ko_KR")
    }
}
