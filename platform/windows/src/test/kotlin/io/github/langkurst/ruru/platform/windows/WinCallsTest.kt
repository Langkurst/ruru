package io.github.langkurst.ruru.platform.windows

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WinCallsTest {
    @Test
    fun `calling programs and browsers count, whatever the case`() {
        for (name in listOf("ms-teams.exe", "msedgewebview2.exe", "Zoom.exe", "Discord.exe", "slack.exe", "WhatsApp.Root.exe", "chrome.exe", "FIREFOX.EXE")) {
            assertTrue(WinCalls.isCallProgram(name), name)
        }
    }

    @Test
    fun `other programs that record do not`() {
        for (name in listOf("obs64.exe", "Audacity.exe", "SoundRecorder.exe", "NVIDIA Broadcast.exe", "voicemeeter8.exe", "Ruru.exe", "zoomit.exe", "")) {
            assertFalse(WinCalls.isCallProgram(name), name)
        }
    }
}
