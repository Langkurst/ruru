package io.github.langkurst.ruru.app

import io.github.langkurst.ruru.core.ConnectionState
import io.github.langkurst.ruru.core.ConnectionStatus
import io.github.langkurst.ruru.core.ControlCategory
import io.github.langkurst.ruru.core.DeviceInfo
import io.github.langkurst.ruru.core.HeadphoneCapabilities
import io.github.langkurst.ruru.core.HeadphoneState
import io.github.langkurst.ruru.core.NoiseSettings
import io.github.langkurst.ruru.core.Sidetone
import io.github.langkurst.ruru.core.SupportTier
import io.github.langkurst.ruru.core.VendorControl
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What the "Your headphones support" summary says, from the capabilities and what the headset reported. */
class SupportSummaryTest {
    private fun bose(caps: HeadphoneCapabilities = HeadphoneCapabilities(tested = true), edit: (HeadphoneState) -> HeadphoneState = { it }) = AppState(
        phase = Phase.Connected,
        platformName = "Windows",
        headset = edit(
            HeadphoneState(
                connection = ConnectionState(status = ConnectionStatus.CONNECTED, deviceName = "Bose QC Ultra Headphones"),
                info = DeviceInfo(modelName = "QuietComfort Ultra Headphones (1st Gen)", bmapVersion = "1.2.0", firmwareVersion = "1.6.7"),
                capabilities = caps,
                batteryPercent = 80,
                noise = NoiseSettings(),
                sidetone = Sidetone.LOW,
                autoOffMinutes = 20,
            ),
        ),
    )

    @Test
    fun `the maker, the model and the tier come from the headset`() {
        val s = SupportSummary.of(bose())
        assertEquals("Bose", s.maker)
        assertEquals("QuietComfort Ultra Headphones (1st Gen)", s.model)
        assertEquals(SupportTier.TESTED, s.tier)
        assertEquals(SupportTier.EXPERIMENTAL, SupportSummary.of(bose(), "Linux").tier, "Tested holds only on Windows")
        assertTrue(Feature.BATTERY in s.works)
        assertTrue(Feature.NOISE in s.works)
        assertTrue(Feature.SELF_VOICE in s.works)
        assertTrue(Feature.AUTO_OFF in s.works)
    }

    @Test
    fun `a Bose setting the headphones did not report is listed greyed with the reason, not dropped`() {
        val s = SupportSummary.of(bose())
        val touch = s.missing.single { it.feature == Feature.TOUCH }
        assertEquals(Why.NOT_REPORTED, touch.why)
        assertTrue(Feature.TOUCH !in s.works)
        // Everything is either working or listed.
        val everyBoseSetting = setOf(Feature.MODES, Feature.NOISE, Feature.WIND_BLOCK, Feature.IMMERSIVE, Feature.TOUCH, Feature.SHORTCUT, Feature.MULTIPOINT, Feature.SELF_VOICE, Feature.AUTO_OFF, Feature.AUTO_PLAY, Feature.AUTO_ANSWER, Feature.VOICE_PROMPTS, Feature.PLAYBACK, Feature.DEVICES)
        assertEquals(everyBoseSetting, everyBoseSetting.filter { f -> f in s.works || s.missing.any { it.feature == f } }.toSet())
        assertTrue(s.works.none { w -> s.missing.any { it.feature == w } }, "nothing is both")
    }

    @Test
    fun `the capability flags give the reasons`() {
        val older = SupportSummary.of(bose(HeadphoneCapabilities(spatialAudio = false, windBlock = false, listeningModes = false, tested = true)))
        assertEquals(Why.NO_IMMERSIVE, older.missing.single { it.feature == Feature.IMMERSIVE }.why)
        assertEquals(Why.NO_WIND_BLOCK, older.missing.single { it.feature == Feature.WIND_BLOCK }.why)
        assertEquals(Why.NO_MODES, older.missing.single { it.feature == Feature.MODES }.why)
        val open = SupportSummary.of(bose(HeadphoneCapabilities(noiseCancelling = false, tested = true)) { it.copy(noise = null) })
        assertEquals(Why.NO_CANCELLING, open.missing.single { it.feature == Feature.NOISE }.why)
    }

    @Test
    fun `a battery only headset says it once and lists the battery as working`() {
        val airpods = AppState(
            phase = Phase.Connected,
            platformName = "Android",
            headset = HeadphoneState(
                connection = ConnectionState(status = ConnectionStatus.CONNECTED, deviceName = "Chris's AirPods Pro"),
                info = DeviceInfo(modelName = "AirPods Pro"),
                capabilities = HeadphoneCapabilities(ownSettings = false, batteryOnly = true),
                batteryPercent = 55,
            ),
        )
        val s = SupportSummary.of(airpods)
        assertEquals(SupportTier.BATTERY_ONLY, s.tier)
        assertEquals(listOf(Feature.BATTERY), s.works)
        assertEquals(listOf(Missing(Feature.SETTINGS, null, Why.BATTERY_ONLY)), s.missing)
    }

    @Test
    fun `a headset Ruru has no stack for says there is no control link`() {
        val other = AppState(
            phase = Phase.Connected,
            platformName = "Windows",
            headset = HeadphoneState(
                connection = ConnectionState(status = ConnectionStatus.CONNECTED, deviceName = "Some Speaker"),
                capabilities = HeadphoneCapabilities(ownSettings = false),
            ),
        )
        val s = SupportSummary.of(other)
        assertEquals(SupportTier.ANY_HEADSET, s.tier)
        assertNull(s.maker)
        assertEquals(Why.NO_LINK, s.missing.single().why)
    }

    @Test
    fun `a control the maker switched off keeps its place with the reason the maker gave`() {
        val sony = AppState(
            phase = Phase.Connected,
            platformName = "Windows",
            headset = HeadphoneState(
                connection = ConnectionState(status = ConnectionStatus.CONNECTED, deviceName = "LE-WH-1000XM5"),
                info = DeviceInfo(modelName = "WH-1000XM5"),
                capabilities = HeadphoneCapabilities(spatialAudio = false, windBlock = false, tested = false),
                batteryPercent = 40,
                vendorControls = listOf(
                    VendorControl("sony_auto_ambient", "Automatic ambient level", value = 0, category = ControlCategory.SOUND),
                    VendorControl("sony_auto_ambient_sensitivity", "Automatic level sensitivity", value = null, options = listOf("Low", "Standard", "High"), enabled = false, disabledReason = "Turn on Automatic ambient level first.", category = ControlCategory.SOUND),
                    VendorControl("sony_pause_when_taken_off", "Pause when taken off", value = 1),
                ),
            ),
        )
        val s = SupportSummary.of(sony)
        assertEquals("Sony", s.maker)
        assertEquals(SupportTier.EXPERIMENTAL, s.tier)
        val off = s.missing.single { it.title == "Automatic level sensitivity" }
        assertEquals("Turn on Automatic ambient level first.", off.reason)
        assertEquals(Why.TURNED_OFF, off.why)
        assertTrue(Feature.MAKER_SETTINGS in s.works)
        // Another maker is not listed Bose's settings that it never had.
        assertFalse(s.missing.any { it.feature == Feature.IMMERSIVE || it.feature == Feature.WIND_BLOCK || it.feature == Feature.SHORTCUT })
    }

    @Test
    fun `the plain text version names the maker, the model, the tier and what is missing`() {
        val text = SupportSummary.of(bose()).toText()
        assertTrue("Maker: Bose" in text)
        assertTrue("Model: QuietComfort Ultra Headphones (1st Gen)" in text)
        assertTrue("Support: tested" in text)
        assertTrue("Not available:" in text && "touch controls" in text)
    }

    @Test
    fun `every feature and every reason has words in the app`() {
        // The strings are looked up by a when over the enums; a new entry breaks the build there. This keeps the lists in step with the report.
        assertEquals(Feature.entries.size, Feature.entries.map { it.name }.toSet().size)
        assertEquals(8, Why.entries.size)
    }
}
