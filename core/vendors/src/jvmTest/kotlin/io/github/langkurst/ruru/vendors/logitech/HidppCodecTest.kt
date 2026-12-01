package io.github.langkurst.ruru.vendors.logitech

import io.github.langkurst.ruru.vendors.logitech.LogitechCommands as C
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The HID++ 2.0 wire format, byte for byte, as Logitech's draft lays it out:
 * `[report id][device index][feature index][function << 4 | software id][params]`, and the replies.
 */
class HidppCodecTest {
    private fun hexOf(b: ByteArray) = b.joinToString(" ") { (it.toInt() and 0xFF).toString(16).padStart(2, '0').uppercase() }
    private fun bytes(text: String) = text.split(" ").filter { it.isNotBlank() }.map { it.toInt(16).toByte() }.toByteArray()
    private val zeros = { n: Int -> List(n) { "00" }.joinToString(" ") }

    @Test fun `requests go out as 20-byte long reports with Ruru's software id`() {
        assertEquals("11 FF 00 1A 00 00 5B " + zeros(13), hexOf(C.ping(0xFF, 0x5B).encode()))
        assertEquals("11 FF 00 0A 00 01 " + zeros(14), hexOf(C.featureIndex(0xFF, HidppFeatures.FEATURE_SET).encode()))
        assertEquals("11 FF 00 0A 83 00 " + zeros(14), hexOf(C.featureIndex(0xFF, HidppFeatures.SIDETONE).encode()))
        assertEquals("11 FF 01 0A " + zeros(16), hexOf(C.featureCount(0xFF, 1).encode()))
        assertEquals("11 FF 01 1A 07 " + zeros(15), hexOf(C.featureAt(0xFF, 1, 7).encode()))
        assertEquals("11 FF 03 2A " + zeros(16), hexOf(C.deviceType(0xFF, 3).encode()))
        assertEquals("11 FF 03 1A 10 " + zeros(15), hexOf(C.nameChunk(0xFF, 3, 16).encode()))
        assertEquals("11 FF 06 0A " + zeros(16), hexOf(C.adc(0xFF, 6).encode()))
        assertEquals("11 FF 04 1A " + zeros(16), hexOf(C.unifiedStatus(0xFF, 4).encode()))
        assertEquals("11 FF 09 0A " + zeros(16), hexOf(C.sidetoneGet(0xFF, 9).encode()))
        assertEquals("11 FF 09 1A 32 " + zeros(15), hexOf(C.sidetoneSet(0xFF, 9, 50).encode()))
        assertEquals("11 01 09 1A 64 " + zeros(15), hexOf(C.sidetoneSet(0x01, 9, 100).encode()))
        for (r in listOf(C.ping(0xFF, 1), C.sidetoneSet(0xFF, 9, 0))) assertEquals(Hidpp.LONG_SIZE, r.encode().size)
    }

    @Test fun `a request that can't be expressed can't be built`() {
        assertFailsWith<IllegalArgumentException> { C.sidetoneSet(0xFF, 9, 101) }
        assertFailsWith<IllegalArgumentException> { C.sidetoneSet(0xFF, 9, -1) }
        assertFailsWith<IllegalArgumentException> { HidppRequest(0xFF, 1, 0, softwareId = 0) } // 0 marks the device's own events
        assertFailsWith<IllegalArgumentException> { HidppRequest(0xFF, 0xFF, 0) } // FF is the error marker, never a feature
        assertFailsWith<IllegalArgumentException> { HidppRequest(0xFF, 1, 16) }
        assertFailsWith<IllegalArgumentException> { HidppRequest(0xFF, 1, 0, ByteArray(17)) }
    }

    @Test fun `replies of all three lengths decode, anything else is not HID++`() {
        val short = assertNotNull(HidppReport.decode(bytes("10 FF 00 1A 04 02 5B")))
        assertEquals(0x10, short.reportId)
        assertEquals(4, short.param(0))
        assertEquals(0, short.param(10)) // past the end reads 0
        val long = assertNotNull(HidppReport.decode(bytes("11 FF 09 0A 28 " + zeros(15))))
        assertEquals(9, long.featureIndex)
        assertEquals(0, long.function)
        assertEquals(Hidpp.SOFTWARE_ID, long.softwareId)
        assertEquals(40, long.param(0))
        assertNotNull(HidppReport.decode(ByteArray(64).also { it[0] = 0x12 }))
        // Windows pads an input report to the collection's length: cut back to the report's own size.
        assertEquals(16, assertNotNull(HidppReport.decode(bytes("11 FF 09 0A 28 " + zeros(15) + " 99 99"))).paramCount)
        assertNull(HidppReport.decode(bytes("11 FF 09 0A")), "a long report cut short")
        assertNull(HidppReport.decode(bytes("01 02 03 04 05 06 07")), "a consumer-control report")
        assertNull(HidppReport.decode(ByteArray(0)))
    }

    @Test fun `a reply answers only the request it echoes`() {
        val set = C.sidetoneSet(0xFF, 9, 50)
        assertTrue(HidppReport.decode(bytes("11 FF 09 1A " + zeros(16)))!!.answers(set))
        assertFalse(HidppReport.decode(bytes("11 FF 09 1B " + zeros(16)))!!.answers(set), "another program's software id")
        assertFalse(HidppReport.decode(bytes("11 FF 09 0A " + zeros(16)))!!.answers(set), "the getter's reply")
        assertFalse(HidppReport.decode(bytes("11 01 09 1A " + zeros(16)))!!.answers(set), "another device index")
        assertFalse(HidppReport.decode(bytes("11 FF 08 1A " + zeros(16)))!!.answers(set), "another feature")
    }

    @Test fun `HID++ 2_0 and 1_0 errors are recognised and matched to their request`() {
        val err = assertNotNull(HidppReport.decode(bytes("11 FF FF 09 1A 07 " + zeros(14))))
        assertTrue(err.isError)
        assertEquals(7, err.errorCode)
        assertEquals("invalid function", Hidpp.errorName(err.errorCode))
        assertTrue(err.answers(C.sidetoneSet(0xFF, 9, 50)))
        assertFalse(err.answers(C.sidetoneGet(0xFF, 9)))
        assertFalse(err.isNotification)

        val legacy = assertNotNull(HidppReport.decode(bytes("10 FF 8F 00 1A 01 00")))
        assertTrue(legacy.isLegacyError)
        assertTrue(legacy.answers(C.ping(0xFF, 0x33)))
    }

    @Test fun `software id 0 is the device's own event`() {
        val event = assertNotNull(HidppReport.decode(bytes("11 FF 06 00 0F 5A 01 " + zeros(13))))
        assertTrue(event.isNotification)
        assertFalse(event.answers(C.adc(0xFF, 6)))
    }

    @Test fun `feature type flags mark what Ruru never touches`() {
        assertTrue(HidppFeatureEntry(1, 0x8300, 0x40, 0).untouchable, "hidden")
        assertTrue(HidppFeatureEntry(1, 0x8300, 0x20, 0).untouchable, "engineering")
        assertTrue(HidppFeatureEntry(1, 0x00C2, 0x00, 0).untouchable, "firmware update")
        assertFalse(HidppFeatureEntry(1, 0x8300, 0x80, 0).untouchable, "obsolete is only a flag")
        assertFalse(HidppFeatureEntry(1, 0x8300, 0x00, 0).untouchable)
        assertTrue(HidppFeatures.USED.none { it in HidppFeatures.NEVER })
    }
}
