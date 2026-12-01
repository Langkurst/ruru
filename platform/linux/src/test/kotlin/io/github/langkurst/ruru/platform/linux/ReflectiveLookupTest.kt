package io.github.langkurst.ruru.platform.linux

import io.github.langkurst.ruru.link.HidHeadsetMatch
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The desktop app finds this class by name (app/desktop Main.kt, linuxPlatform), so Windows and Mac builds need
 * no Linux libraries. The compiler cannot see that call: if the class or its public constructor changes, Linux
 * would quietly fall back to "Linux without BlueZ". This test holds the name and the signature in place.
 */
class ReflectiveLookupTest {
    @Test
    fun `the desktop app's lookup by name finds the constructor that takes the USB rule`() {
        val type = Class.forName("io.github.langkurst.ruru.platform.linux.LinuxHeadsetPlatform")
        val constructor = type.getConstructor(HidHeadsetMatch::class.java)
        assertEquals(LinuxHeadsetPlatform::class.java, constructor.declaringClass)
    }
}
