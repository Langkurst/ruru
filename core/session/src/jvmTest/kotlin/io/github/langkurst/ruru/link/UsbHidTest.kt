package io.github.langkurst.ruru.link

import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.IOException
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class UsbHidTest {
    private fun bytes(vararg b: Int) = ByteArray(b.size) { b[it].toByte() }

    /**
     * A headset-shaped descriptor written by hand: a Consumer Control collection (volume keys), then
     * a vendor collection on page FF43 with a nested collection inside it, then a second vendor one.
     */
    private val descriptor = bytes(
        0x05, 0x0C, 0x09, 0x01, 0xA1, 0x01, // Usage Page (Consumer), Usage (Consumer Control), Collection (Application)
        0x15, 0x00, 0x25, 0x01, 0x75, 0x01, 0x95, 0x02, 0x81, 0x02, // logical min/max, size, count, Input
        0xC0, // End Collection
        0x06, 0x43, 0xFF, 0x0A, 0x02, 0x02, 0xA1, 0x01, // Usage Page (FF43), Usage (0202), Collection (Application)
        0x85, 0x11, 0x09, 0x02, 0xA1, 0x02, 0xC0, // Report ID 11, Usage, Collection (Logical) nested, End
        0x75, 0x08, 0x95, 0x13, 0x81, 0x00, 0x91, 0x00, // 19 bytes in and out
        0xC0,
        0x0B, 0x01, 0x00, 0x00, 0xFF, 0xA1, 0x01, 0xC0, // a four-byte Usage carrying page FF00, usage 1
    )

    @Test fun `the parser finds each top-level collection and skips nested ones`() {
        assertEquals(listOf(0x000C to 0x0001, 0xFF43 to 0x0202, 0xFF00 to 0x0001), HidDescriptor.topLevelUsages(descriptor))
    }

    @Test fun `a cut descriptor gives what it got so far and never throws`() {
        for (n in descriptor.indices) HidDescriptor.topLevelUsages(descriptor.copyOf(n))
        assertEquals(listOf(0x000C to 0x0001), HidDescriptor.topLevelUsages(descriptor.copyOf(20)))
    }

    private val match = HidHeadsetMatch(
        vendorIds = setOf(0x046D),
        productIds = setOf(0x0AB5),
        productWords = listOf("headset"),
        collection = { page, usage -> page == 0xFF43 || (page == 0xFF00 && usage == 0x0202) || page == 0x000C },
        rank = { page, _ -> if (page == 0xFF43) 0 else 1 },
    )

    private fun c(pid: Int, product: String?, page: Int = 0xFF43, vid: Int = 0x046D) =
        HidCollection(UsbIds(vid, pid), product, page, 0x0202, manufacturer = "Logitech")

    @Test fun `only a known headset id or a headset name on a vendor page is offered`() {
        assertTrue(match.offers(c(0x0AB5, "G733 Gaming Headset")))
        assertTrue(match.offers(c(0x0FFF, "Some Future Gaming Headset"))) // read, never changed: the vendor decides
        assertFalse(match.offers(c(0xC52B, "USB Receiver"))) // a mouse's Unifying receiver
        assertFalse(match.offers(c(0x0AB5, "G733 Gaming Headset", page = 0x000C))) // its volume keys
        assertFalse(match.offers(c(0x0AB5, "G733 Gaming Headset", vid = 0x1234)))
        assertFalse(HidHeadsetMatch.NONE.offers(c(0x0AB5, "G733 Gaming Headset")))
    }

    @Test fun `a match never offers a page the system owns, even when its rule would take it`() {
        assertFalse(match.offers(c(0x0AB5, "G733 Gaming Headset", page = 0x000C)))
        assertFalse(match.offers(c(0x0AB5, "G733 Gaming Headset", page = 0x0001)))
    }

    @Test fun `one candidate per device, named by maker and product, over USB`() {
        val found = listOf(c(0x0AB5, "G733 Gaming Headset", page = 0xFF00), c(0x0AB5, "G733 Gaming Headset"), c(0xC52B, "USB Receiver"))
        val list = match.candidates(found) { "key-${it.usagePage.toString(16)}" }
        assertEquals(1, list.size)
        assertEquals("Logitech G733 Gaming Headset", list[0].name)
        assertEquals(HeadsetLink.USB, list[0].link)
        assertEquals(UsbIds(0x046D, 0x0AB5), list[0].usb)
        assertEquals("key-ff43", list[0].key)
        assertTrue(list[0].connected)
        assertEquals("046d:0ab5", UsbIds(0x046D, 0x0AB5).toString())
    }

    @Test fun `the maker is not said twice`() {
        assertEquals("Logitech G733", HidCollection(UsbIds(1, 2), "Logitech G733", 0xFF43, 1, "Logitech").displayName)
        assertEquals("G733", HidCollection(UsbIds(1, 2), "G733", 0xFF43, 1, null).displayName)
    }

    private class FakeHid : HidDevice {
        val reports = LinkedBlockingQueue<Any>()
        val written = mutableListOf<ByteArray>()
        @Volatile var closed = false
        override fun read(timeoutMs: Int): ByteArray? = when (val r = reports.poll(timeoutMs.toLong(), TimeUnit.MILLISECONDS)) {
            is ByteArray -> r
            is IOException -> throw r
            else -> null
        }
        override fun write(report: ByteArray) { written += report }
        override fun close() { closed = true }
    }

    @Test fun `reports pass whole both ways and a close ends the stream quietly`() = runBlocking<Unit> {
        val dev = FakeHid()
        val t = HidReportTransport(dev, pollMs = 20)
        dev.reports += bytes(0x11, 0xFF, 0x00, 0x1A, 0x04)
        dev.reports += bytes(0x10, 0xFF, 0x8F)
        val got = mutableListOf<ByteArray>()
        withTimeout(2_000) {
            t.incoming.collect {
                got += it
                if (got.size == 2) t.close()
            }
        }
        assertContentEquals(bytes(0x11, 0xFF, 0x00, 0x1A, 0x04), got[0])
        assertContentEquals(bytes(0x10, 0xFF, 0x8F), got[1])
        assertTrue(dev.closed)
        assertFalse(t.isConnected)
        assertFailsWith<IOException> { t.write(bytes(0x11)) }
    }

    @Test fun `an unplugged device ends the stream with the error`() = runBlocking<Unit> {
        val dev = FakeHid()
        val t = HidReportTransport(dev, pollMs = 20)
        t.write(bytes(0x11, 0xFF, 0x00, 0x1A))
        assertContentEquals(bytes(0x11, 0xFF, 0x00, 0x1A), dev.written.single())
        dev.reports += IOException("gone")
        assertFailsWith<IOException> { withTimeout(2_000) { t.incoming.toList() } }
        assertFalse(t.isConnected)
    }
}
