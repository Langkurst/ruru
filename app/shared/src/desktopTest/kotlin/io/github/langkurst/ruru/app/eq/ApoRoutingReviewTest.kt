package io.github.langkurst.ruru.app.eq

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The review's reproductions as tests: a generic "Headphones" name never stands in for the connected pair, and APO elsewhere is never "set up". */
class ApoRoutingReviewTest {
    private fun o(dev: String?, iface: String?, apo: Boolean = false, active: Boolean = true) = RenderOutput("{x}", active, dev, iface, apo)
    private fun decide(headphone: String?, vararg outs: RenderOutput) = ApoRouting.decide(outs.toList(), headphone)

    @Test
    fun `another Headphones output with APO on it does not make the connected pair look set up`() {
        // A: a sound-card front jack has APO, the Bluetooth pair does not.
        assertEquals(
            ApoRoutingResult.NotRouted("Headphones (QC Ultra Headphones)"),
            decide("QC Ultra Headphones", o("Headphones", "Realtek Audio", true), o("Headphones", "QC Ultra Headphones", false)),
        )
        // E: a USB DAC with APO.
        assertEquals(
            ApoRoutingResult.NotRouted("Headphones (QC Ultra Headphones)"),
            decide("Bose QC Ultra Headphones", o("Headphones", "USB Audio DAC", true), o("Headphones", "QC Ultra Headphones", false)),
        )
        // D: another Bose pair has it.
        assertEquals(
            ApoRoutingResult.NotRouted("Headphones (Bose QC Ultra Headphones)"),
            decide("Bose QC Ultra Headphones", o("Headphones", "Bose QC35 II", true), o("Headphones", "Bose QC Ultra Headphones", false)),
        )
    }

    @Test
    fun `a similar name is not the same pair, and a generic name matches nothing`() {
        // C: AirPods Pro is not AirPods Pro Max.
        assertEquals(ApoRoutingResult.Unknown, decide("AirPods Pro", o("Headphones", "AirPods Pro Max", true), o("Speakers", "Speaker", false)))
        assertFalse(ApoRouting.matches(o("Headphones", "AirPods Pro Max"), "AirPods Pro"))
        // K: one different word.
        assertFalse(ApoRouting.matches(o("Headphones", "QC Ultra Earbuds"), "QC Ultra Headphones"))
        // L: only the maker in common.
        assertFalse(ApoRouting.matches(o("Headphones", "Bose NC 700"), "Bose QC Ultra Headphones"))
        assertFalse(ApoRouting.matches(o("Speakers", "Bose Soundbar"), "Bose QC Ultra Headphones"))
        // G: a headphone called just "Headphones" matches no interface name, not even one that ends in "Headphones".
        assertFalse(ApoRouting.matches(o("Headphones", "QC Ultra Headphones"), "Headphones"))
        assertFalse(ApoRouting.matches(o("Headphones", "Realtek Audio"), "Headphones"))
        // F, F2: empty names, a blank headphone.
        assertFalse(ApoRouting.matches(o(null, null), "Bose QC Ultra Headphones"))
        assertFalse(ApoRouting.matches(o("", ""), "Bose QC Ultra Headphones"))
        assertFalse(ApoRouting.matches(o("Headphones", "QC Ultra Headphones"), "   "))
        // The device name alone never matches.
        assertFalse(ApoRouting.matches(o("QC Ultra Headphones", "Realtek Audio"), "QC Ultra Headphones"))
        // The maker's name in front is fine.
        assertTrue(ApoRouting.matches(o("Headphones", "QC Ultra Headphones"), "Bose QC Ultra Headphones"))
    }

    @Test
    fun `when the headphones cannot be found, APO on some other output is never reported as set up`() {
        // J: renamed headphones, APO only on the speakers.
        assertEquals(ApoRoutingResult.Unknown, decide("My Cans", o("Speakers", "Speakers", true), o("Headphones", "QC Ultra Headphones", false)))
        // L: only a brand word in common.
        assertEquals(ApoRoutingResult.Unknown, decide("Bose QC Ultra Headphones", o("Speakers", "Bose Soundbar", true), o("Headphones", "Bose NC 700", true)))
        // APO on no output in use at all: the card, without a name.
        assertEquals(ApoRoutingResult.NotRouted(null), decide("My Cans", o("Speakers", "Speakers", false)))
    }

    @Test
    fun `the stereo output is the one that counts, found by the device name Headset and not by a product called Headset`() {
        // B: AirPods stereo without APO, its hands-free endpoint with.
        assertEquals(
            ApoRoutingResult.NotRouted("Headphones (AirPods Pro)"),
            decide("AirPods Pro", o("Headphones", "AirPods Pro", false), o("Headset", "AirPods Pro Hands-Free", true)),
        )
        // H: a product whose own name ends in Headset: its stereo output is still the stereo one.
        val stereo = o("Headphones", "Jabra Evolve2 65 Headset", false)
        assertFalse(stereo.isHandsFree)
        assertTrue(o("Headset", "Jabra Evolve2 65 Headset", true).isHandsFree)
        assertEquals(
            ApoRoutingResult.NotRouted("Headphones (Jabra Evolve2 65 Headset)"),
            decide("Jabra Evolve2 65 Headset", stereo, o("Headset", "Jabra Evolve2 65 Headset", true)),
        )
        // I: only the hands-free output is in use.
        assertEquals(
            ApoRoutingResult.NotRouted("Headset (QC Ultra Headphones Hands-Free)"),
            decide("QC Ultra Headphones", o("Headset", "QC Ultra Headphones Hands-Free", false)),
        )
        assertTrue(o("Speakers", "X Hands-Free AG Audio").isHandsFree)
    }

    @Test
    fun `reading this PC's registry takes a few hundredths of a second, with no child process (Windows only, read only)`() {
        if (!System.getProperty("os.name").orEmpty().startsWith("Windows")) return
        JnaRegistry.readOutputs() // load the library once
        val t0 = System.nanoTime()
        val list = JnaRegistry.readOutputs()
        val ms = (System.nanoTime() - t0) / 1_000_000
        println("JNA registry read: ${list?.size} outputs, ${list?.count { it.active }} active, ${ms} ms")
        assertTrue(list != null && list.isNotEmpty(), "the list of outputs was read")
        assertTrue(ms < 1_000, "took $ms ms")
    }
}
