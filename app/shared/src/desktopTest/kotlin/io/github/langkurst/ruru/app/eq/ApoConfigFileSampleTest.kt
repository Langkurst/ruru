package io.github.langkurst.ruru.app.eq

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Equalizer APO's two first-run sample lines: made comments for Ruru's curve, and put back exactly. */
class ApoConfigFileSampleTest {
    private fun bytes(s: String) = s.toByteArray(Charsets.ISO_8859_1)

    /** What Equalizer APO's installer writes into a fresh config.txt. */
    private val stock = "Preamp: -6 dB\r\nInclude: example.txt\r\nGraphicEQ: 25 0; 40 0; 63 0; 16000 0\r\n"

    @Test
    fun `the two stock lines become comments and come back as the same bytes`() {
        val off = ApoConfigFile.withSampleOff(bytes(stock))
        assertEquals(
            "# Preamp: -6 dB (turned off by Ruru)\r\n# Include: example.txt (turned off by Ruru)\r\nGraphicEQ: 25 0; 40 0; 63 0; 16000 0\r\n",
            String(off, Charsets.ISO_8859_1),
        )
        assertContentEquals(bytes(stock), ApoConfigFile.withSampleOn(off))
        assertContentEquals(off, ApoConfigFile.withSampleOff(off), "turning off twice changes nothing")
    }

    @Test
    fun `lines that are not the stock ones are left alone, on and off`() {
        val edited = "Preamp: -3 dB\r\nInclude: example.txt \r\n# Preamp: -6 dB\r\nInclude: mine.txt\r\npreamp: -6 dB\r\n"
        assertContentEquals(bytes(edited), ApoConfigFile.withSampleOff(bytes(edited)))
        assertContentEquals(bytes(edited), ApoConfigFile.withSampleOn(bytes(edited)))
        // A stock-looking line under a Device: section belongs to that device, not to APO's first-run file.
        val device = "Device: Speakers\r\nPreamp: -6 dB\r\n"
        assertContentEquals(bytes(device), ApoConfigFile.withSampleOff(bytes(device)))
    }

    @Test
    fun `include and sample lines together round trip for every ending style and a byte order mark`() {
        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
        for (eol in listOf("\r\n", "\n", "\r")) {
            for (head in listOf(ByteArray(0), bom)) {
                val original = head + bytes("Preamp: -6 dB${eol}Include: example.txt${eol}Filter: ON PK Fc 60 Hz Gain 1 dB Q 1$eol")
                val on = ApoConfigFile.withSampleOff(ApoConfigFile.withInclude(original))
                assertTrue(ApoConfigFile.hasInclude(on))
                val back = ApoConfigFile.withSampleOn(ApoConfigFile.withoutInclude(on))
                assertContentEquals(original, back, "eol ${eol.length} bom ${head.size}")
                assertContentEquals(on, ApoConfigFile.withSampleOff(ApoConfigFile.withInclude(back)), "on, off, on is stable")
            }
        }
        for (s in listOf("", "# only a comment", "a\r\nb\r\n", "a\rb\r", "Device: x\r\nInclude: other.txt")) {
            assertContentEquals(bytes(s), ApoConfigFile.withSampleOn(ApoConfigFile.withSampleOff(bytes(s))), "<$s>")
        }
    }
}
