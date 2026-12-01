package io.github.langkurst.ruru.platform.linux

import io.github.langkurst.ruru.link.HeadsetCandidate
import io.github.langkurst.ruru.link.HidDevice
import io.github.langkurst.ruru.link.HidHeadsetMatch
import io.github.langkurst.ruru.link.HeadsetLink
import io.github.langkurst.ruru.link.LinkRoute
import io.github.langkurst.ruru.link.RouteKind
import io.github.langkurst.ruru.link.UsbIds
import kotlinx.coroutines.runBlocking
import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class LinuxHidrawTest {
    private val root: File = Files.createTempDirectory("hidraw-test").toFile()

    // Consumer Control (0x0C/0x01) collection, then a vendor collection FF43/0202.
    private val descriptor = byteArrayOf(
        0x05, 0x0C, 0x09, 0x01, 0xA1.toByte(), 0x01, 0x09, 0xE9.toByte(), 0x15, 0x00, 0x25, 0x01, 0x75, 0x01, 0x95.toByte(), 0x01, 0x81.toByte(), 0x02, 0xC0.toByte(),
        0x06, 0x43, 0xFF.toByte(), 0x0A, 0x02, 0x02, 0xA1.toByte(), 0x01, 0x09, 0x01, 0x15, 0x00, 0x25, 0x01, 0x75, 0x01, 0x95.toByte(), 0x01, 0x81.toByte(), 0x02, 0xC0.toByte(),
    )

    private fun node(name: String, bus: String, name2: String, desc: ByteArray = descriptor) {
        val dev = File(root, "$name/device").apply { mkdirs() }
        File(dev, "uevent").writeText("DRIVER=hid-generic\nHID_ID=$bus:0000046D:00000AB5\nHID_NAME=$name2\nHID_PHYS=usb-0000\n")
        File(dev, "report_descriptor").writeBytes(desc)
    }

    @AfterTest
    fun cleanUp() {
        root.deleteRecursively()
    }

    private val match = HidHeadsetMatch(
        vendorIds = setOf(0x046D), productIds = setOf(0x0AB5), productWords = emptyList(),
        collection = { page, usage -> page == 0xFF43 && usage == 0x0202 },
    )

    private fun platform(hid: HidHeadsetMatch, opened: MutableList<String> = mutableListOf()) =
        LinuxHeadsetPlatform(
            { FakeBluez() }, true,
            hid = hid, hidrawRoot = root,
            hidrawOpen = { opened += it; NoDevice },
        )

    private object NoDevice : HidDevice {
        override fun read(timeoutMs: Int): ByteArray? = null
        override fun write(report: ByteArray) {}
        override fun close() {}
    }

    @Test
    fun theUsbNodesCollectionsAreListedAndTheBluetoothOneIsNot() {
        node("hidraw0", "0003", "Logitech G733 Gaming Headset")
        node("hidraw1", "0005", "Some Bluetooth thing")
        val found = LinuxHidraw.collections(root)
        assertEquals(2, found.size)
        assertTrue(found.all { it.first == "/dev/hidraw0" })
        assertEquals(listOf(0x0C to 0x01, 0xFF43 to 0x0202), found.map { it.second.usagePage to it.second.usage })
        assertTrue(found.all { it.second.ids == UsbIds(0x046D, 0x0AB5) })
        assertEquals("Logitech G733 Gaming Headset", found[0].second.displayName)
    }

    @Test
    fun anUnreadableNodeIsSkipped() {
        node("hidraw0", "0003", "Logitech G733 Gaming Headset")
        File(root, "hidraw2/device").mkdirs() // no uevent at all
        assertEquals(2, LinuxHidraw.collections(root).size)
    }

    @Test
    fun aMatchThatTakesTheVendorCollectionListsOneUsbCandidate() = runBlocking {
        node("hidraw0", "0003", "Logitech G733 Gaming Headset")
        node("hidraw1", "0005", "Some Bluetooth thing")
        val usb = platform(match).headsets()
        assertEquals(1, usb.size)
        assertEquals("hid:/dev/hidraw0", usb[0].key)
        assertEquals(HeadsetLink.USB, usb[0].link)
        assertEquals(UsbIds(0x046D, 0x0AB5), usb[0].usb)
    }

    @Test
    fun withoutAMatchNoUsbCandidateIsListed() = runBlocking {
        node("hidraw0", "0003", "Logitech G733 Gaming Headset")
        assertTrue(platform(HidHeadsetMatch.NONE).headsets().isEmpty())
    }

    @Test
    fun theUsbRouteIsOffered() {
        assertTrue(RouteKind.USB_HID in platform(match).routes)
    }

    @Test
    fun openRefusesAKeyThatIsNotAHidKeyAndOpensNothing() {
        node("hidraw0", "0003", "Logitech G733 Gaming Headset")
        val opened = mutableListOf<String>()
        val p = platform(match, opened)
        val c = HeadsetCandidate("/org/bluez/hci0/dev_AA", "Headset", true, link = HeadsetLink.USB, usb = UsbIds(0x046D, 0x0AB5))
        assertFailsWith<IOException> { runBlocking { p.open(c, LinkRoute.UsbHid(UsbIds(0x046D, 0x0AB5))) } }
        assertTrue(opened.isEmpty())
    }

    @Test
    fun openRefusesDifferentIdsAndOpensNothing() {
        node("hidraw0", "0003", "Logitech G733 Gaming Headset")
        val opened = mutableListOf<String>()
        val p = platform(match, opened)
        val c = runBlocking { p.headsets().first() }
        assertFailsWith<IOException> { runBlocking { p.open(c, LinkRoute.UsbHid(UsbIds(0x046D, 0x0001))) } }
        assertTrue(opened.isEmpty())
    }

    @Test
    fun openRefusesANodeTheMatchDoesNotOffer() {
        node("hidraw0", "0003", "Logitech G733 Gaming Headset")
        val opened = mutableListOf<String>()
        val p = platform(match, opened)
        val c = runBlocking { p.headsets().first() }
        val other = platform(HidHeadsetMatch(setOf(0x1234), emptySet(), emptyList(), collection = { _, _ -> true }), opened)
        assertFailsWith<IOException> { runBlocking { other.open(c, LinkRoute.UsbHid(UsbIds(0x046D, 0x0AB5))) } }
        assertTrue(opened.isEmpty())
    }

    @Test
    fun openOpensTheNodeForTheRightKey() {
        node("hidraw0", "0003", "Logitech G733 Gaming Headset")
        val opened = mutableListOf<String>()
        val p = platform(match, opened)
        val c = runBlocking { p.headsets().first() }
        runBlocking { p.open(c, LinkRoute.UsbHid(UsbIds(0x046D, 0x0AB5))) }
        assertEquals(listOf("/dev/hidraw0"), opened)
    }
}
