package io.github.langkurst.ruru.platform.linux

import io.github.langkurst.ruru.media.NowPlayingSource
import kotlin.test.Test
import kotlin.test.assertTrue

/** The desktop app finds [LinuxNowPlaying] by name (Main.kt) so Windows and Mac builds carry no D-Bus libraries; this holds the name and `create` in place. */
class NowPlayingLookupTest {
    @Test
    fun `the desktop app's lookup by name finds create`() {
        val type = Class.forName("io.github.langkurst.ruru.platform.linux.LinuxNowPlaying")
        assertTrue(NowPlayingSource::class.java.isAssignableFrom(type))
        assertTrue(type.getMethod("create").returnType == type)
    }
}
