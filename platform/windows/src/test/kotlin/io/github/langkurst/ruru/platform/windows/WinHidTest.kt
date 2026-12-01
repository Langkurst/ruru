package io.github.langkurst.ruru.platform.windows

import io.github.langkurst.ruru.link.HeadsetCandidate
import io.github.langkurst.ruru.link.HeadsetLink
import io.github.langkurst.ruru.link.HidCollection
import io.github.langkurst.ruru.link.HidDevice
import io.github.langkurst.ruru.link.HidHeadsetMatch
import io.github.langkurst.ruru.link.LinkRoute
import io.github.langkurst.ruru.link.RouteKind
import io.github.langkurst.ruru.link.UsbIds
import kotlinx.coroutines.runBlocking
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class WinHidTest {
    private val ids = UsbIds(0x046D, 0x0AB5)
    private val vendor = WinHidCollection(
        "\\\\?\\hid#vid_046d&pid_0ab5&mi_03#vendor", HidCollection(ids, "G733 Gaming Headset", 0xFF43, 0x0202, "Logitech"), 20, 20,
    )
    private val consumer = WinHidCollection(
        "\\\\?\\hid#vid_046d&pid_0ab5&mi_03#consumer", HidCollection(ids, "G733 Gaming Headset", 0x0C, 0x01, "Logitech"), 3, 0,
    )
    private val match = HidHeadsetMatch(
        setOf(0x046D), setOf(0x0AB5), emptyList(), collection = { page, usage -> page == 0xFF43 && usage == 0x0202 },
    )

    private class Rig(val match: HidHeadsetMatch, val found: List<WinHidCollection>) {
        var lists = 0
        val opened = mutableListOf<String>()
        val platform = WindowsHeadsetPlatform(
            ble = null, hid = match,
            hidList = { lists++; found },
            hidOpen = { opened += it.path; NoDevice },
        )
    }

    private object NoDevice : HidDevice {
        override fun read(timeoutMs: Int): ByteArray? = null
        override fun write(report: ByteArray) {}
        override fun close() {}
    }

    @Test
    fun structSizesFor64And32Bit() {
        assertEquals(32, WinHidLayout.interfaceDataSize(8))
        assertEquals(28, WinHidLayout.interfaceDataSize(4))
        assertEquals(8, WinHidLayout.detailCbSize(8))
        assertEquals(6, WinHidLayout.detailCbSize(4))
        assertEquals(32, WinHidLayout.overlappedSize(8))
        assertEquals(24, WinHidLayout.overlappedEventOffset(8))
        assertEquals(20, WinHidLayout.overlappedSize(4))
        assertEquals(16, WinHidLayout.overlappedEventOffset(4))
    }

    @Test
    fun anOutputReportIsPaddedWithZerosToTheLengthWindowsWants() {
        assertContentEquals(byteArrayOf(0x11, 1, 2, 0, 0, 0), WinHidLayout.padOutput(byteArrayOf(0x11, 1, 2), 6))
        assertContentEquals(byteArrayOf(1, 2), WinHidLayout.padOutput(byteArrayOf(1, 2), 2))
        assertFailsWith<IOException> { WinHidLayout.padOutput(byteArrayOf(1, 2, 3), 2) }
        assertFailsWith<IOException> { WinHidLayout.padOutput(byteArrayOf(1), 0) }
    }

    @Test
    fun theUsbRouteIsOffered() {
        assertTrue(RouteKind.USB_HID in Rig(match, emptyList()).platform.routes)
    }

    @Test
    fun openWithAKeyThatIsNotAHidKeyThrowsBeforeAnythingIsListedOrOpened() {
        val rig = Rig(match, listOf(vendor))
        val c = HeadsetCandidate("00aabbccddee", "Some headset", true, link = HeadsetLink.USB, usb = ids)
        assertFailsWith<IOException> { runBlocking { rig.platform.open(c, LinkRoute.UsbHid(ids)) } }
        assertEquals(0, rig.lists)
        assertTrue(rig.opened.isEmpty())
    }

    @Test
    fun openWithDifferentIdsThrowsAndOpensNothing() {
        val rig = Rig(match, listOf(vendor))
        val c = HeadsetCandidate("hid:" + vendor.path, "G733", true, link = HeadsetLink.USB, usb = ids)
        assertFailsWith<IOException> { runBlocking { rig.platform.open(c, LinkRoute.UsbHid(UsbIds(0x046D, 0x0001))) } }
        assertTrue(rig.opened.isEmpty())
    }

    @Test
    fun openRefusesACollectionTheMatchDoesNotOffer() {
        val rig = Rig(match, listOf(consumer))
        val c = HeadsetCandidate("hid:" + consumer.path, "G733", true, link = HeadsetLink.USB, usb = ids)
        assertFailsWith<IOException> { runBlocking { rig.platform.open(c, LinkRoute.UsbHid(ids)) } }
        assertTrue(rig.opened.isEmpty())
    }

    @Test
    fun openOpensTheListedVendorCollection() {
        val rig = Rig(match, listOf(consumer, vendor))
        val c = HeadsetCandidate("hid:" + vendor.path, "G733", true, link = HeadsetLink.USB, usb = ids)
        runBlocking { rig.platform.open(c, LinkRoute.UsbHid(ids)) }
        assertEquals(listOf(vendor.path), rig.opened)
    }
}

class HidDescriptionCacheTest {
    private val ids = UsbIds(0x046D, 0x0AB5)
    private fun collection(path: String) = WinHidCollection(path, HidCollection(ids, "G733", 0xFF43, 0x0202, "Logitech"), 20, 20)

    @Test
    fun `an interface seen before is not opened again, and a refusal is remembered too`() {
        val opened = mutableListOf<String>()
        val cache = HidDescriptionCache { path -> opened += path; if (path == "keyboard") null else collection(path) }
        repeat(3) {
            cache.get("headset")
            cache.get("keyboard")
        }
        assertEquals(listOf("headset", "keyboard"), opened)
    }

    @Test
    fun `a device that went away is read afresh when it comes back`() {
        val opened = mutableListOf<String>()
        val cache = HidDescriptionCache { path -> opened += path; collection(path) }
        cache.get("headset")
        cache.retainOnly(emptySet()) // unplugged
        cache.get("headset")
        assertEquals(listOf("headset", "headset"), opened)
    }
}
