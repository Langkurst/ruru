package io.github.langkurst.ruru.platform.windows

import kotlin.test.Test
import kotlin.test.assertEquals

class WinVoiceTest {
    @Test
    fun `markup in a device name is read as words, never followed`() {
        assertEquals("Connected to &lt;silence/&gt; A&amp;B.", WinVoice.xml("Connected to <silence/> A&B.", null))
        assertEquals("<lang langid=\"409\">Battery 80 percent.</lang>", WinVoice.xml("Battery 80 percent.", WinVoice.ENGLISH))
    }

    @Test
    fun `an output keeps its id in the name the voice looks it up by`() {
        val id = "{11111111-2222-3333-4444-555555555555}"
        assertEquals(
            "HKEY_LOCAL_MACHINE\\SOFTWARE\\Microsoft\\Speech\\AudioOutput\\TokenEnums\\MMAudioOut\\{0.0.0.00000000}.$id",
            WinVoice.outputToken(id),
        )
    }
}
