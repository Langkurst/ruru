package io.github.langkurst.ruru.sleep.sound

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class BundledRecordingsTest {
    @Test fun `a loop is cut from inside the file whatever the decoder trimmed`() {
        val n = 100_000
        val total = n + 2 * LoopCut.PAD + 2_000
        val cut = LoopCut.cut(ShortArray(total * 2) { (it % 1000).toShort() }, n)!!
        assertEquals(n, cut.size / 2)
        assertNull(LoopCut.cut(ShortArray(100), n))
    }

    @Test fun `paths and lengths`() {
        assertEquals("files/sleep/rain.m4a", BundledRecordings.path("rain"))
        assertEquals(mapOf("rain" to 10, "fire" to 20), BundledRecordings.parseLengths("rain 10\r\nbad line here\nfire 20\nocean x\n"))
    }
}
