package io.github.langkurst.ruru.vendors.logitech

import io.github.langkurst.ruru.core.HeadphoneCommandException
import io.github.langkurst.ruru.core.HeadphoneState
import io.github.langkurst.ruru.link.ByteTransport
import io.github.langkurst.ruru.link.ExplainedConnectException
import io.github.langkurst.ruru.link.HeadsetCandidate
import io.github.langkurst.ruru.link.HeadsetLink
import io.github.langkurst.ruru.link.HidCollection
import io.github.langkurst.ruru.link.LinkRoute
import io.github.langkurst.ruru.link.Logging
import io.github.langkurst.ruru.link.RouteKind
import io.github.langkurst.ruru.link.UsbIds
import io.github.langkurst.ruru.link.Words
import io.github.langkurst.ruru.vendors.DeviceFamily
import io.github.langkurst.ruru.vendors.HeadsetCommand
import io.github.langkurst.ruru.vendors.VendorRegistry
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The real Logitech stack ([LogitechVendor] route and session, [HidppConnection] with its write
 * guard, [LogitechStateMapping]) against a [VirtualLogitech] reached through a fake USB HID link that
 * keeps what a platform's HID transport does: one whole report per write and per chunk.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LogitechEndToEndTest {
    @BeforeTest
    fun quiet() {
        Logging.sink = { _, _, _, _ -> }
    }

    /** A USB HID collection that takes 20-byte long reports only, as the G733's FF43 collection does. */
    private class FakeHid(unit: VirtualLogitech) : ByteTransport {
        private val inner = VirtualLogitechTransport(unit)
        val writes = mutableListOf<ByteArray>()
        override val isConnected: Boolean get() = inner.isConnected
        override val incoming: Flow<ByteArray> get() = inner.incoming
        override suspend fun write(bytes: ByteArray) {
            assertEquals(Hidpp.LONG_SIZE, bytes.size, "the collection takes long reports only")
            assertEquals(Hidpp.LONG, bytes[0].toInt())
            writes += bytes
            inner.write(bytes)
        }
        override fun close() = inner.close()
    }

    private class Rig(val unit: VirtualLogitech, val hid: FakeHid, val session: LogitechSession) {
        var state = HeadphoneState()
    }

    private fun candidate(unit: VirtualLogitech) =
        HeadsetCandidate("hid:x", unit.name, connected = true, link = HeadsetLink.USB, usb = unit.usb)

    private suspend fun TestScope.rig(unit: VirtualLogitech = VirtualLogitech(VirtualLogitech.Profile.G733), start: Boolean = true): Rig {
        val c = candidate(unit)
        val vendor = assertNotNull(VendorRegistry.forFamily(DeviceFamily.resolve(null, null, c.name, c.uuids)))
        assertEquals(LogitechVendor, vendor)
        val route = assertIs<LinkRoute.UsbHid>(vendor.route(c, setOf(RouteKind.USB_HID, RouteKind.GATT)))
        assertEquals(unit.usb, route.ids)
        val hid = FakeHid(unit)
        val session = assertIs<LogitechSession>(vendor.session(hid, backgroundScope, c))
        val r = Rig(unit, hid, session)
        backgroundScope.launch { session.pushes.collect { p -> session.onPush(p, r.state)?.let { r.state = it } } }
        testScheduler.runCurrent()
        if (start) r.state = session.start(r.state)
        testScheduler.runCurrent()
        return r
    }

    // ---- Route ----------------------------------------------------------------------------------

    @Test fun `only a USB candidate with Logitech's ids is opened, never a Bluetooth one or the G435`() {
        val g733 = VirtualLogitech(VirtualLogitech.Profile.G733)
        assertIs<LinkRoute.UsbHid>(LogitechVendor.route(candidate(g733), setOf(RouteKind.USB_HID)))
        assertNull(LogitechVendor.route(candidate(g733), setOf(RouteKind.GATT, RouteKind.RFCOMM_SERVICE)), "a system without USB HID opens nothing")
        assertNull(LogitechVendor.route(HeadsetCandidate("bt", "Logitech G435", true), RouteKind.entries.toSet()), "Bluetooth: never opened")
        val g435 = HeadsetCandidate("hid:y", "Logitech G435 Wireless Gaming Headset", true, link = HeadsetLink.USB, usb = UsbIds(0x046D, 0x0ACB))
        assertNull(LogitechVendor.route(g435, RouteKind.entries.toSet()), "the G435 speaks another protocol")
        val other = HeadsetCandidate("hid:z", "Logitech Something", true, link = HeadsetLink.USB, usb = UsbIds(0x1234, 0x0AB5))
        assertNull(LogitechVendor.route(other, RouteKind.entries.toSet()))
    }

    @Test fun `the names the platforms give are Logitech's, and nobody else's`() {
        for (n in listOf("Logitech G733 Gaming Headset", "Logitech PRO X Wireless Gaming Headset", "Logi Zone Wired", "Astro A50")) {
            assertEquals(DeviceFamily.LOGITECH, DeviceFamily.resolve(null, null, n, emptyList()), n)
        }
        for (n in listOf("Bose QC Ultra Headphones", "JBL Wave Buds 2", "WH-1000XM5", "Logic Pro speakers", "Astro")) {
            assertFalse(DeviceFamily.resolve(null, null, n, emptyList()) == DeviceFamily.LOGITECH, n)
        }
    }

    @Test fun `the match lists a headset's long-report collection and never a mouse receiver or the G435`() {
        val m = LogitechVendor.HID_MATCH
        fun c(pid: Int, product: String, page: Int, usage: Int) = HidCollection(UsbIds(0x046D, pid), product, page, usage, "Logitech")
        assertTrue(m.offers(c(0x0AB5, "G733 Gaming Headset", 0xFF43, 0x0202)))
        assertFalse(m.offers(c(0x0AB5, "G733 Gaming Headset", 0xFF00, 0x0001)), "short reports only")
        assertFalse(m.offers(c(0x0AB5, "G733 Gaming Headset", 0x000C, 0x0001)), "its volume keys")
        assertFalse(m.offers(c(0xC52B, "USB Receiver", 0xFF00, 0x0002)), "a mouse's Unifying receiver")
        assertFalse(m.offers(c(0xC548, "USB Receiver", 0xFF43, 0x0202)), "a Bolt receiver")
        assertFalse(m.offers(c(0x0ACB, "G435 Wireless Gaming Headset", 0xFF43, 0x0202)), "the G435, whatever its pages")
        assertTrue(m.offers(c(0x0FF0, "Some New Gaming Headset", 0xFF43, 0x0602)), "an unknown headset, read only")
        val list = m.candidates(listOf(c(0x0AB5, "G733 Gaming Headset", 0xFF00, 0x0002), c(0x0AB5, "G733 Gaming Headset", 0xFF43, 0x0202))) { "${it.usagePage}" }
        assertEquals(listOf("${0xFF43}"), list.map { it.key }, "FF43 is preferred over a receiver-style FF00 collection")
    }

    // ---- Connect ----------------------------------------------------------------------------------

    @Test fun `connect discovers the G733's features and shows battery and sidetone, no noise cancelling`() = runTest {
        val r = rig()
        val s = r.session.status.value
        assertEquals(0xFF, s.device)
        assertEquals("4.2", s.protocol)
        assertEquals(VirtualLogitech.Profile.G733.features.size, s.features.size)
        assertEquals(8, s.deviceType)
        assertEquals("G733 Gaming Headset", s.name)
        assertEquals(LogitechModel.G733, r.session.model)
        assertTrue(r.session.writes)

        val st = r.state
        assertEquals(84, st.batteryPercent, "3.93 V on the curve")
        assertEquals(false, st.isCharging)
        val sidetone = st.vendorControls.single()
        assertEquals(LogitechStateMapping.SIDETONE, sidetone.id)
        assertEquals(40, sidetone.value)
        assertEquals(0..100, sidetone.range)
        assertFalse(sidetone.readOnly)
        assertFalse(st.capabilities.noiseCancelling)
        assertFalse(st.capabilities.ancToggle)
        assertFalse(st.capabilities.listeningModes)
        assertNull(st.noise)
        assertTrue(st.modes.isEmpty())
        assertEquals("Logitech G733 LIGHTSPEED", st.info?.modelName)
        assertEquals(LogitechStateMapping.SUPPORT_NOTE, st.capabilities.supportNote)
    }

    @Test fun `discovery sends nothing to firmware, hidden, G-key, EQ or lighting features`() = runTest {
        val r = rig()
        r.state = r.session.run(HeadsetCommand.SetVendorControl(LogitechStateMapping.SIDETONE, 70), r.state)
        r.state = r.session.pollBattery(r.state)
        r.session.scanLab()
        val touched = r.unit.received.mapNotNull { it.featureId }.toSet()
        assertEquals(
            setOf(HidppFeatures.ROOT, HidppFeatures.FEATURE_SET, HidppFeatures.DEVICE_NAME, HidppFeatures.ADC_MEASUREMENT, HidppFeatures.SIDETONE),
            touched,
        )
        assertTrue(r.unit.received.none { it.featureId == null }, "never an index the device didn't list")
        // The only write is sidetone fn 1.
        val writes = r.unit.received.filter { it.featureId == HidppFeatures.SIDETONE && it.function == 1 }
        assertEquals(listOf(70), writes.map { it.params[0] })
    }

    @Test fun `change sidetone, then read it back on a new connection`() = runTest {
        val unit = VirtualLogitech(VirtualLogitech.Profile.G733)
        val r = rig(unit)
        r.state = r.session.run(HeadsetCommand.SetVendorControl(LogitechStateMapping.SIDETONE, 65), r.state)
        assertEquals(65, r.state.vendorControls.single().value)
        assertEquals(65, unit.sidetone)
        r.session.close()
        val again = rig(unit)
        assertEquals(65, again.state.vendorControls.single().value)
    }

    @Test fun `a value out of range or another setting is refused before anything is sent`() = runTest {
        val r = rig()
        val before = r.hid.writes.size
        assertFailsWith<HeadphoneCommandException> { r.session.run(HeadsetCommand.SetVendorControl(LogitechStateMapping.SIDETONE, 101), r.state) }
        assertFailsWith<HeadphoneCommandException> { r.session.run(HeadsetCommand.SetVendorControl("logitech_eq", 1), r.state) }
        assertFailsWith<HeadphoneCommandException> { r.session.run(HeadsetCommand.PowerOff, r.state) }
        assertFailsWith<HeadphoneCommandException> { r.session.run(HeadsetCommand.SetNoise(io.github.langkurst.ruru.core.NoiseSettings()), r.state) }
        assertEquals(before, r.hid.writes.size)
    }

    // ---- An unknown model ----------------------------------------------------------------------

    @Test fun `an unknown model is discovered and read, its sidetone shown read only and never written`() = runTest {
        val unit = VirtualLogitech(VirtualLogitech.Profile.UNKNOWN)
        val r = rig(unit)
        assertNull(r.session.model)
        assertFalse(r.session.writes)
        assertEquals(72, r.state.batteryPercent, "the unified battery's own percentage")
        val sidetone = r.state.vendorControls.single()
        assertTrue(sidetone.readOnly)
        assertEquals(LogitechStateMapping.UNKNOWN_NOTE, r.state.capabilities.supportNote)
        assertEquals("Logitech Gaming Headset", r.state.info?.modelName)
        val e = assertFailsWith<HeadphoneCommandException> { r.session.run(HeadsetCommand.SetVendorControl(LogitechStateMapping.SIDETONE, 10), r.state) }
        assertEquals(LogitechStateMapping.READ_ONLY_REASON, e.message)
        assertTrue(unit.received.none { it.featureId == HidppFeatures.SIDETONE && it.function != 0 }, "no sidetone write ever reached it")
        assertEquals(40, unit.sidetone)
    }

    @Test fun `even a direct guard check refuses the unknown model's write`() = runTest {
        val r = rig(VirtualLogitech(VirtualLogitech.Profile.UNKNOWN))
        val index = r.session.status.value.indexOf(HidppFeatures.SIDETONE)!!
        assertFailsWith<HeadphoneCommandException> { r.session.conn.request(LogitechCommands.sidetoneSet(0xFF, index, 10)) }
    }

    // ---- Battery and the headset going away ----------------------------------------------------

    @Test fun `a receiver whose headset is off says so, and the battery comes back by itself`() = runTest {
        val unit = VirtualLogitech(VirtualLogitech.Profile.G733).apply { headsetOn = false }
        val r = rig(unit)
        assertNull(r.state.batteryPercent)
        assertEquals(LogitechStateMapping.OFF_NOTE, r.state.capabilities.supportNote)
        unit.headsetOn = true
        unit.millivolts = 3_780
        unit.charging = true
        unit.link?.invoke(unit.batteryEvent()!!)
        testScheduler.runCurrent()
        assertEquals(50, r.state.batteryPercent)
        assertEquals(true, r.state.isCharging)
        assertEquals(LogitechStateMapping.SUPPORT_NOTE, r.state.capabilities.supportNote)
    }

    @Test fun `the battery poll reads the battery and nothing else`() = runTest {
        val r = rig()
        val before = r.unit.received.size
        r.unit.millivolts = 3_700
        r.state = r.session.pollBattery(r.state)
        assertEquals(listOf(HidppFeatures.ADC_MEASUREMENT), r.unit.received.drop(before).map { it.featureId })
        assertEquals(23, r.state.batteryPercent)
    }

    // ---- Refusals at connect --------------------------------------------------------------------

    /** A device that speaks only HID++ 1.0 (a receiver): it answers the ping with a 1.0 error. */
    private class LegacyOnly : ByteTransport {
        private val ch = kotlinx.coroutines.channels.Channel<ByteArray>(kotlinx.coroutines.channels.Channel.UNLIMITED)
        override val isConnected = true
        override val incoming: Flow<ByteArray> = kotlinx.coroutines.flow.flow { for (b in ch) emit(b) }
        override suspend fun write(bytes: ByteArray) {
            ch.trySend(byteArrayOf(0x10, bytes[1], 0x8F.toByte(), bytes[2], bytes[3], 0x01, 0x00))
        }
        override fun close() { ch.close() }
    }

    @Test fun `a device that only speaks HID++ 1_0 is refused for good`() = runTest {
        val session = LogitechSession(HidppConnection(LegacyOnly(), backgroundScope), productId = 0x0AB5)
        val e = assertFailsWith<ExplainedConnectException> { session.start(HeadphoneState()) }
        assertEquals(Words(LogitechStrings.MESSAGE_OLD_PROTOCOL), e.words)
        assertFalse(e.retry)
    }

    /** Nothing answers at all: a receiver with its headset off that doesn't even relay the ping. */
    private class Silent : ByteTransport {
        val writes = mutableListOf<ByteArray>()
        override val isConnected = true
        override val incoming: Flow<ByteArray> = kotlinx.coroutines.flow.flow { kotlinx.coroutines.awaitCancellation() }
        override suspend fun write(bytes: ByteArray) { writes += bytes }
        override fun close() {}
    }

    @Test fun `silence at both device indexes asks to turn the headset on, and sends only pings`() = runTest {
        val t = Silent()
        val session = LogitechSession(HidppConnection(t, backgroundScope), productId = 0x0AB5)
        val e = assertFailsWith<ExplainedConnectException> { session.start(HeadphoneState()) }
        assertEquals(Words(LogitechStrings.MESSAGE_NO_ANSWER), e.words)
        assertTrue(e.retry)
        assertEquals(setOf(0xFF, 0x01), t.writes.map { it[1].toInt() and 0xFF }.toSet())
        assertTrue(t.writes.all { it[2].toInt() == 0 && (it[3].toInt() and 0xF0) == 0x10 }, "IRoot fn 1 only")
    }

    // ---- The report the probe and the Lab print -------------------------------------------------

    @Test fun `the report lists every feature with what Ruru does with it, and no address or serial`() = runTest {
        val r = rig()
        val lines = r.session.scanLab()
        assertTrue(lines.first().startsWith("Model: Logitech G733 LIGHTSPEED (USB product 0AB5)"))
        assertTrue(lines.any { it.contains("00C2 Firmware update") && it.contains("never sent") })
        assertTrue(lines.any { it.contains("1E00 Hidden features") && it.contains("hidden") })
        assertTrue(lines.any { it.contains("8300 Sidetone") && it.contains("read by Wubwob") })
        assertTrue(lines.any { it.startsWith("Battery: 84%") })
        assertTrue(lines.any { it == "Sidetone: 40" })
        assertTrue(lines.none { Regex("([0-9A-Fa-f]{2}[:-]){5}[0-9A-Fa-f]{2}").containsMatchIn(it) })
    }
}
