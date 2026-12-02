package io.github.langkurst.ruru.app.eq

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Reading the playback outputs from `reg query ... /s` text, matching one to the headphones, and deciding whether APO is on it. All ids and names are made up. */
class ApoOutputsTest {
    private val root = "HKEY_LOCAL_MACHINE\\SOFTWARE\\Microsoft\\Windows\\CurrentVersion\\MMDevices\\Audio\\Render"
    private val nameKey = "{a45c254e-df1c-4efd-8020-67d146a850e0},2"
    private val ifaceKey = "{b3f8fa53-0004-438e-9003-51a46e139bfc},6"
    private val clsid = "{EACD2258-FCAC-4FF4-B36D-419E924A6D79}"

    private fun device(id: String, state: String, name: String, iface: String, apo: Boolean, nested: Boolean = false): String = buildString {
        append("\r\n$root\\{$id}\r\n    DeviceState    REG_DWORD    $state\r\n")
        append("\r\n$root\\{$id}\\FxProperties\r\n")
        if (!nested) append("    {d04e05a6-594b-4fb6-a80d-01af5eed7d1d},5    REG_SZ    ${if (apo) clsid else "{11111111-2222-3333-4444-555555555555}"}\r\n")
        else {
            append("\r\n$root\\{$id}\\FxProperties\\{aaaaaaaa-0000-0000-0000-000000000000}\\User\r\n")
            append("    {d04e05a6-594b-4fb6-a80d-01af5eed7d1d},1    REG_SZ    ${if (apo) clsid.lowercase() else "{x}"}\r\n")
        }
        append("\r\n$root\\{$id}\\Properties\r\n")
        append("    $nameKey    REG_SZ    $name\r\n    $ifaceKey    REG_SZ    $iface\r\n    {a45c254e-df1c-4efd-8020-67d146a850e0},24    REG_SZ    BTHENUM\r\n")
    }

    private val listing = "\r\n$root\r\n    ConnectorType    REG_DWORD    0x0\r\n" +
        device("00000001-0000-0000-0000-000000000001", "0x1", "Speakers", "Test Speaker Box", apo = true) +
        device("00000002-0000-0000-0000-000000000002", "0x1", "Headphones", "Test Cans", apo = false) +
        device("00000003-0000-0000-0000-000000000003", "0x1", "Headset", "Test Cans Hands-Free", apo = false, nested = true) +
        device("00000004-0000-0000-0000-000000000004", "0x4", "Digital Output", "Old Card", apo = true, nested = true) +
        device("00000005-0000-0000-0000-000000000005", "0x10000001", "Monitor", "Test Screen", apo = false)

    @Test
    fun `the listing is read into outputs with name, interface name, state and whether APO is on`() {
        val out = RenderOutputs.parse(listing)
        assertEquals(5, out.size)
        val speakers = out[0]
        assertEquals("Speakers", speakers.deviceName)
        assertEquals("Test Speaker Box", speakers.interfaceName)
        assertEquals("Speakers (Test Speaker Box)", speakers.label)
        assertTrue(speakers.active)
        assertTrue(speakers.hasApo)
        assertFalse(out[1].hasApo)
        assertTrue(out[2].hasApo.not(), "a nested FxProperties key without APO's id")
        assertFalse(out[3].active, "0x4 means not present")
        assertTrue(out[3].hasApo, "APO's id found in a nested key, in lower case")
        assertFalse(out[4].active, "only a DeviceState of exactly 1 is active")
    }

    @Test
    fun `an id found in a nested FxProperties key counts, wherever else it appears does not`() {
        val text = device("00000009-0000-0000-0000-000000000009", "0x1", "Headphones", "Test Cans", apo = true, nested = true)
        assertTrue(RenderOutputs.parse(text).single().hasApo)
        // The id under Properties (not FxProperties) is not APO being on.
        val wrongPlace = "\r\n$root\\{00000008-0000-0000-0000-000000000008}\r\n    DeviceState    REG_DWORD    0x1\r\n\r\n$root\\{00000008-0000-0000-0000-000000000008}\\Properties\r\n    {x},1    REG_SZ    $clsid\r\n"
        assertFalse(RenderOutputs.parse(wrongPlace).single().hasApo)
    }

    @Test
    fun `nothing readable gives an empty list, never an error`() {
        assertEquals(emptyList(), RenderOutputs.parse(""))
        assertEquals(emptyList(), RenderOutputs.parse("ERROR: The system was unable to find the specified registry key or value.\r\n"))
    }

    private fun out(name: String, iface: String, apo: Boolean = false, active: Boolean = true) = RenderOutput("{$name$iface}", active, name, iface, apo)

    @Test
    fun `the connected headphones are found by name, loosely`() {
        val cans = out("Headphones", "QC Ultra Headphones")
        assertTrue(ApoRouting.matches(cans, "QC Ultra Headphones"))
        assertTrue(ApoRouting.matches(cans, "  qc   ULTRA headphones "))
        assertTrue(ApoRouting.matches(cans, "Bose QC Ultra Headphones"), "the Bluetooth name may carry the maker")
        assertTrue(ApoRouting.matches(out("Headphones", "Test Cans Pro"), "test-cans pro"))
        assertFalse(ApoRouting.matches(cans, "Spare Earbuds"))
        assertFalse(ApoRouting.matches(out("Speakers", "Test Speaker Box"), "Test Cans"))
        assertFalse(ApoRouting.matches(out("Speakers", "Test Speakers"), "Test Cans"), "one shared word is not enough")
        assertFalse(ApoRouting.matches(cans, ""))
        assertFalse(ApoRouting.matches(out("Speakers", "High Definition Audio Device"), "Some Headphones"), "only generic words in common")
    }

    @Test
    fun `the stereo output is preferred to the phone-call one`() {
        val list = listOf(out("Headset", "Test Cans Hands-Free"), out("Headphones", "Test Cans"))
        assertEquals("Headphones (Test Cans)", ApoRouting.target(list, "Test Cans")?.label)
        assertNull(ApoRouting.target(list, "Other Thing"))
        assertNull(ApoRouting.target(list, null))
        assertNull(ApoRouting.target(null, "Test Cans"))
    }

    @Test
    fun `the decision, with the headphones found, not found, and nothing readable`() {
        val speakers = out("Speakers", "Test Speaker Box", apo = true)
        val cans = out("Headphones", "Test Cans", apo = false)
        // Found, APO not on it: not set up, named as Windows lists it (even though APO is on the speakers).
        assertEquals(ApoRoutingResult.NotRouted("Headphones (Test Cans)"), ApoRouting.decide(listOf(speakers, cans), "Test Cans"))
        // Found, APO on it.
        assertEquals(ApoRoutingResult.Routed, ApoRouting.decide(listOf(speakers, out("Headphones", "Test Cans", apo = true)), "Test Cans"))
        // Not found by name: APO on some other output says nothing about the headphones (never "set up"); on none, the card with no name.
        assertEquals(ApoRoutingResult.Unknown, ApoRouting.decide(listOf(speakers, cans), "Unknown Name"))
        assertEquals(ApoRoutingResult.NotRouted(null), ApoRouting.decide(listOf(cans), "Unknown Name"))
        assertEquals(ApoRoutingResult.NotRouted(null), ApoRouting.decide(listOf(cans), null))
        // A phone-call output with APO does not stand in for the stereo one.
        val handsFree = out("Headset", "Test Cans Hands-Free", apo = true)
        assertEquals(ApoRoutingResult.NotRouted("Headphones (Test Cans)"), ApoRouting.decide(listOf(handsFree, cans), "Test Cans"))
        // Outputs not in use are ignored; nothing in use or nothing readable is "can't tell".
        assertEquals(ApoRoutingResult.Unknown, ApoRouting.decide(listOf(out("Headphones", "Test Cans", active = false)), "Test Cans"))
        assertEquals(ApoRoutingResult.Unknown, ApoRouting.decide(null, "Test Cans"))
        assertEquals(ApoRoutingResult.Unknown, ApoRouting.decide(emptyList(), "Test Cans"))
    }
}
