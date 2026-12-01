package io.github.langkurst.ruru.platform.macos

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

class MacHidTest {
    private val ids = UsbIds(0x046D, 0x0AB5)
    private val key = MacHid.keyOf(0x14200000, ids, 0xFF43, 0x0202)
    private val vendor = MacHidCollection(key, HidCollection(ids, "G733 Gaming Headset", 0xFF43, 0x0202, "Logitech"))
    private val match = HidHeadsetMatch(setOf(0x046D), setOf(0x0AB5), emptyList(), collection = { page, usage -> page == 0xFF43 && usage == 0x0202 })

    private object NoDevice : HidDevice {
        override fun read(timeoutMs: Int): ByteArray? = null
        override fun write(report: ByteArray) {}
        override fun close() {}
    }

    private class Rig(match: HidHeadsetMatch, found: List<MacHidCollection>) {
        var lists = 0
        val opened = mutableListOf<String>()
        val platform = MacHeadsetPlatform(
            helper = null, hid = match,
            hidList = { lists++; found },
            hidOpen = { opened += it; NoDevice },
        )
    }

    @Test
    fun theKeyNamesLocationIdsAndPrimaryUsage() {
        assertEquals("mac:14200000:046d:0ab5:ff43:202", key)
    }

    @Test
    fun theUsbRouteIsOffered() {
        assertTrue(RouteKind.USB_HID in Rig(match, emptyList()).platform.routes)
    }

    @Test
    fun withoutAMatchNoHidListingIsAttempted() {
        val rig = Rig(HidHeadsetMatch.NONE, listOf(vendor))
        assertTrue(runBlocking { rig.platform.headsets() }.isEmpty())
        assertEquals(0, rig.lists)
    }

    @Test
    fun aMatchListsTheVendorCollectionAsOneUsbCandidate() {
        val rig = Rig(match, listOf(vendor))
        val found = runBlocking { rig.platform.headsets() }
        assertEquals(1, found.size)
        assertEquals(key, found[0].key)
        assertEquals(HeadsetLink.USB, found[0].link)
        assertEquals(ids, found[0].usb)
    }

    @Test
    fun aListingThatThrowsLeavesTheListEmptyNotBroken() {
        val platform = MacHeadsetPlatform(helper = null, hid = match, hidList = { throw IOException("no IOKit") })
        assertTrue(runBlocking { platform.headsets() }.isEmpty())
    }

    @Test
    fun openWithAKeyThatIsNotAMacKeyThrowsAndListsNothing() {
        val rig = Rig(match, listOf(vendor))
        val c = HeadsetCandidate("hid:/dev/hidraw0", "G733", true, link = HeadsetLink.USB, usb = ids)
        assertFailsWith<IOException> { runBlocking { rig.platform.open(c, LinkRoute.UsbHid(ids)) } }
        assertEquals(0, rig.lists)
        assertTrue(rig.opened.isEmpty())
    }

    @Test
    fun openWithDifferentIdsOpensNothing() {
        val rig = Rig(match, listOf(vendor))
        val c = HeadsetCandidate(key, "G733", true, link = HeadsetLink.USB, usb = ids)
        assertFailsWith<IOException> { runBlocking { rig.platform.open(c, LinkRoute.UsbHid(UsbIds(0x046D, 0x0001))) } }
        assertTrue(rig.opened.isEmpty())
    }

    @Test
    fun openWithAMatchThatDoesNotOfferTheDeviceOpensNothing() {
        val rig = Rig(HidHeadsetMatch.NONE, listOf(vendor))
        val c = HeadsetCandidate(key, "G733", true, link = HeadsetLink.USB, usb = ids)
        assertFailsWith<IOException> { runBlocking { rig.platform.open(c, LinkRoute.UsbHid(ids)) } }
        assertTrue(rig.opened.isEmpty())
    }

    @Test
    fun openOpensTheDeviceForTheRightKey() {
        val rig = Rig(match, listOf(vendor))
        val c = HeadsetCandidate(key, "G733", true, link = HeadsetLink.USB, usb = ids)
        runBlocking { rig.platform.open(c, LinkRoute.UsbHid(ids)) }
        assertEquals(listOf(key), rig.opened)
    }

    @Test
    fun anInputReportKeepsItsIdFirst() {
        assertContentEquals(byteArrayOf(0x11, 1, 2), MacHid.withReportId(byteArrayOf(0x11, 1, 2), 0x11))
        assertContentEquals(byteArrayOf(0x11, 1, 2), MacHid.withReportId(byteArrayOf(1, 2), 0x11))
        assertContentEquals(byteArrayOf(1, 2), MacHid.withReportId(byteArrayOf(1, 2), 0))
    }
}
