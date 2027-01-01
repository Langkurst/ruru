package io.github.langkurst.ruru.app

import io.github.langkurst.ruru.core.ConnectionState
import io.github.langkurst.ruru.core.ConnectionStatus
import io.github.langkurst.ruru.core.DeviceInfo
import io.github.langkurst.ruru.core.HeadphoneState
import io.github.langkurst.ruru.core.PairedDevice
import io.github.langkurst.ruru.link.LogRing
import io.github.langkurst.ruru.link.Logging
import io.github.langkurst.ruru.vendors.DeviceFamily
import io.github.langkurst.ruru.vendors.VendorRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The report and the page it opens: what is in it, and that nothing private is. The scan over every demo
 * maker feeds each report extra private text (an address in three forms, a serial, a user name in a path, the
 * name of a paired device and an owner's name) and reads the finished report back for all of it.
 */
class BugReportTest {
    private lateinit var scope: CoroutineScope

    @BeforeTest
    fun setUp() {
        Logging.sink = { _, _, _, _ -> }
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }

    @AfterTest
    fun tearDown() = scope.cancel()

    private val colonOrDash = Regex("(?i)\\b[0-9a-f]{2}([:-][0-9a-f]{2}){5}\\b")
    private val bareHex = Regex("(?i)(^|[^0-9a-z])(?=[0-9a-f]*[a-f])(?=[0-9a-f]*\\d)[0-9a-f]{12}(?![0-9a-z])")

    private fun hasDemo(family: DeviceFamily) = family == DeviceFamily.BOSE || family == DeviceFamily.APPLE_ADVERT ||
        VendorRegistry.forFamily(family)?.virtual() != null

    private fun connect(family: DeviceFamily): HeadsetController {
        val c = HeadsetController(DemoHeadsets.platform(family), scope, demo = true, advertPauseMs = 20)
        c.start()
        runBlocking { withTimeout(30_000) { c.state.first { it.phase == Phase.Connected } } }
        return c
    }

    @Test
    fun `a report from every demo maker holds no address, serial, user name or paired device name`() {
        val serial = "SN9988776655AB"
        val user = "Zelda"
        val owner = "Zelda"
        for (family in DeviceFamily.entries.filter { it != DeviceFamily.GENERIC && hasDemo(it) }) {
            val c = connect(family)
            try {
                val connected = runBlocking { withTimeout(30_000) { c.state.first { hasTier(it) } } }
                val lab = if (family == DeviceFamily.APPLE_ADVERT) null else runBlocking { withTimeout(60_000) { c.scanLab() } }
                // Private text everywhere a report reads from: the log, the Lab's lines, the state.
                LogRing.add('I', "Test", "opened C:\\Users\\$user\\AppData\\Local\\Ruru, /home/$user/.config, /Users/$user/Library for $user")
                LogRing.add('I', "Test", "peer AA:BB:CC:11:22:33 and aa-bb-cc-11-22-33 and aabbcc112233 serial: $serial")
                val info = (connected.headset.info ?: DeviceInfo()).copy(serialNumber = serial, bluetoothAddress = "AA:BB:CC:11:22:33", customName = "$owner's headphones")
                val state = connected.copy(
                    headset = connected.headset.copy(
                        info = info,
                        pairedDevices = listOf(PairedDevice("11:22:33:44:55:66", "$owner's iPhone"), PairedDevice("66:55:44:33:22:11", "Office laptop")),
                        connection = connected.headset.connection.copy(deviceAddress = "AA:BB:CC:11:22:33"),
                    ),
                )
                val labLines = (lab ?: emptyList()) + listOf("serial: $serial", "peer AA-BB-CC-00-00-02", "owner $owner")
                val text = ConnectionReport.build(state, "9.9.9", labLines, ReportMasking.forState(state, extra = listOf(user)), platformVersion = "Test 1.0")

                assertFalse(colonOrDash.containsMatchIn(text.replace(ReportMasking.ADDRESS_MASK, "")), "$family: an address in the report")
                assertFalse(bareHex.containsMatchIn(text), "$family: a bare address in the report")
                assertFalse(serial in text, "$family: the serial is in the report")
                for (secret in listOf(user, "iPhone's", "Office laptop", "$owner's")) assertFalse(text.contains(secret, ignoreCase = true), "$family: '$secret' is in the report")
                val withoutMarks = text.replace("[user]", "")
                for (name in systemUserNames().filter { it.length > 2 }) assertFalse(withoutMarks.contains(name, ignoreCase = true), "$family: the system user name '$name' is in the report")
                // What it should hold is still there.
                assertTrue(text.startsWith("Ruru 9.9.9 on "), text.take(80))
                assertTrue("System: " in text && "Test 1.0" in text, "$family: no system line")
                assertTrue("Maker: " in text && "Model: " in text && "Firmware: " in text, "$family: no headset lines")
                assertTrue("Support: " in text, "$family: no support tier")
                if (family != DeviceFamily.APPLE_ADVERT) assertTrue("Lab (read only), ${labLines.size} reads:" in text, "$family: no Lab")
                assertTrue("Recent log:" in text)
                // The headset's own facts name the maker the family says.
                family.brandName()?.let { assertTrue("Maker: $it" in text, "$family: the maker line says something else:\n${text.take(400)}") }
            } finally {
                c.stop()
            }
        }
    }

    private fun hasTier(s: AppState) = io.github.langkurst.ruru.core.SupportTier.of(s.headset) != null

    @Test
    fun `the report says when the Lab was not run`() {
        val text = ConnectionReport.build(AppState(platformName = "Test"), "0.0.0", masking = ReportMasking())
        assertTrue("Lab: not run" in text)
        assertTrue(text.startsWith("Ruru 0.0.0 on Test"))
    }

    // ---- the masking on its own

    @Test
    fun `addresses are masked in every form and ordinary numbers are left alone`() {
        val m = ReportMasking()
        val out = m.apply("a AA:BB:CC:00:11:22 b aa-bb-cc-00-11-22 c aabbcc001122 d 170000000000 e 1234567890ab f 123456789012")
        assertEquals("a ${ReportMasking.ADDRESS_MASK} b ${ReportMasking.ADDRESS_MASK} c ${ReportMasking.ADDRESS_MASK} d 170000000000 e ${ReportMasking.ADDRESS_MASK} f 123456789012", out)
    }

    @Test
    fun `serials, user paths and named secrets are removed`() {
        val m = ReportMasking(listOf("Zelda" to "[user]", "Zelda's iPhone" to "[paired device]", "SN123" to "[serial removed]"))
        assertEquals("serial: [serial removed]", m.apply("serial: ABCD1234"))
        assertEquals("Serial number: [serial removed]", m.apply("Serial number = XYZ-9"))
        assertEquals("S/N: [serial removed]", m.apply("S/N: 99"))
        assertEquals("C:\\Users\\[user]\\AppData", m.apply("C:\\Users\\Someone\\AppData"))
        assertEquals("c:/users/[user]/x", m.apply("c:/users/Someone/x"))
        assertEquals("/home/[user]/x and /Users/[user]/y", m.apply("/home/sam/x and /Users/sam/y"))
        assertEquals("[paired device] and [user]", m.apply("Zelda's iPhone and zelda"))
        assertEquals("the SN1234 case", m.apply("the SN1234 case"), "only the whole word goes")
        assertEquals("[serial removed] seen", m.apply("sn123 seen"))
        assertEquals("Zeldaic", m.apply("Zeldaic"), "a longer word is not the name")
    }

    @Test
    fun `a name the person chose is private and a maker's name is not`() {
        fun state(deviceName: String, model: String?) = AppState(
            phase = Phase.Connected,
            headset = HeadphoneState(connection = ConnectionState(status = ConnectionStatus.CONNECTED, deviceName = deviceName), info = model?.let { DeviceInfo(modelName = it) }),
        )
        assertEquals("headphones: [headphones]", ReportMasking.forState(state("Kitchen", "WH-1000XM5")).apply("headphones: Kitchen"))
        assertEquals("[owner] and [headphones]", ReportMasking.forState(state("Alex's QC Ultra", null)).apply("Alex and Alex's QC Ultra"))
        assertEquals("on Bose QC Ultra Headphones", ReportMasking.forState(state("Bose QC Ultra Headphones", "QuietComfort Ultra Headphones")).apply("on Bose QC Ultra Headphones"))
        assertEquals("on LE-WH-1000XM5", ReportMasking.forState(state("LE-WH-1000XM5", "WH-1000XM5")).apply("on LE-WH-1000XM5"))
    }

    // ---- the page Review and send opens

    private fun boseState(model: String = "QuietComfort Ultra Headphones (1st Gen)", platform: String = "Windows") = AppState(
        phase = Phase.Connected,
        platformName = platform,
        headset = HeadphoneState(
            connection = ConnectionState(status = ConnectionStatus.CONNECTED, deviceName = "Alex's QC Ultra"),
            info = DeviceInfo(modelName = model, bmapVersion = "1.2.0"),
        ),
    )

    @Test
    fun `the report page address names the form and fills a few short fields`() {
        val url = BugReportLink.headphonesReport(boseState(), "0.4.2")
        assertTrue(url.startsWith("https://github.com/Langkurst/ruru/issues/new?template=headphones-report.yml&"), url)
        assertTrue("version=0.4.2" in url)
        assertTrue("system=Windows" in url)
        assertTrue("title=Headphones%20report%3A%20Bose%20QuietComfort%20Ultra%20Headphones%20%281st%20Gen%29" in url, url)
        assertTrue("report=" in url)
        assertTrue(url.length <= BugReportLink.MAX_LENGTH)
        // Nothing private: not the Bluetooth name, not the owner's name.
        assertFalse(url.contains("Alex"), url)
        assertFalse(colonOrDash.containsMatchIn(url))
    }

    @Test
    fun `the report page address stays short and valid for a huge or odd model name and an unlisted system`() {
        val huge = BugReportLink.headphonesReport(boseState(model = "\u00fc\uD83C\uDFA7 ".repeat(900)), "1.0.0")
        assertTrue(huge.length <= BugReportLink.MAX_LENGTH, "length ${huge.length}")
        assertTrue(huge.startsWith("https://github.com/Langkurst/ruru/issues/new?template=headphones-report.yml"))
        assertFalse(huge.any { it.code > 127 || it == ' ' }, "the address is plain ASCII with spaces encoded")
        assertFalse("system=" in BugReportLink.headphonesReport(boseState(platform = "Demo"), "1.0.0"), "a system the form does not list is left out")
        // The Lab does not need to have run: a state with no headphones still gives an address.
        assertTrue(BugReportLink.headphonesReport(AppState(), "1.0.0").startsWith(BugReportLink.BASE))
    }

    @Test
    fun `percent encoding uses the UTF-8 bytes and leaves only the plain characters`() {
        assertEquals("a%20b", BugReportLink.encode("a b"))
        assertEquals("%C3%BC", BugReportLink.encode("\u00fc"))
        assertEquals("%F0%9F%8E%A7", BugReportLink.encode("\uD83C\uDFA7"))
        assertEquals("A-z_0.9~", BugReportLink.encode("A-z_0.9~"))
        assertEquals("%26%3D%3F%23%25%2F", BugReportLink.encode("&=?#%/"))
    }
}
