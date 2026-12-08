package io.github.langkurst.ruru.app

import io.github.langkurst.ruru.app.settings.MemorySettingsStore
import io.github.langkurst.ruru.core.ConnectionState
import io.github.langkurst.ruru.core.ConnectionStatus
import io.github.langkurst.ruru.core.DeviceInfo
import io.github.langkurst.ruru.core.HeadphoneState
import io.github.langkurst.ruru.vendors.DeviceFamily
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The one naming rule, with the odd names real systems hand out. */
class HeadphoneNamingTest {
    private fun shown(bluetooth: String?, model: String? = null, family: DeviceFamily? = null, rename: String? = null) =
        HeadphoneNaming.display(model, bluetooth, family, rename)

    @Test
    fun `the protocol's model name comes first and gets its maker in front`() {
        assertEquals("Bose QuietComfort Ultra Headphones (1st Gen)", shown("Chris's QC Ultra", "QuietComfort Ultra Headphones (1st Gen)", DeviceFamily.BOSE))
        assertEquals("Sony WH-1000XM5", shown("LE-WH-1000XM5", "WH-1000XM5", DeviceFamily.SONY))
        // Not twice, when the model already carries the maker.
        assertEquals("Soundcore Sleep A30", shown("Sleep A30", "Soundcore Sleep A30", DeviceFamily.SOUNDCORE))
        // AirPods are already named by their model.
        assertEquals("AirPods Pro", shown("Chris's AirPods Pro", "AirPods Pro", DeviceFamily.APPLE_ADVERT))
        // No maker known: the model as it is.
        assertEquals("Mystery 9", shown("x", "Mystery 9", null))
    }

    @Test
    fun `the known-name table turns the system's own names into the ones people use`() {
        assertEquals("Sony WH-1000XM5", shown("LE-WH-1000XM5"))
        assertEquals("Sony WH-1000XM5", shown("WH-1000XM5"))
        assertEquals("Sony WF-1000XM4", shown("LE-wf-1000xm4"))
        assertEquals("Sony WH-1000XM4", shown("LE-LE-WH-1000XM4"))
        assertEquals("Sony WF-C500", shown("WF-C500"), "the end of a model name is not an address")
        assertEquals("Bose QuietComfort Ultra Headphones", shown("Bose QC Ultra Headphones"))
        assertEquals("Bose QuietComfort Ultra Headphones (2nd Gen)", shown("Bose QC Ultra Headphones 2nd Gen"))
        assertEquals("Bose QuietComfort Ultra Headphones (1st Gen)", shown("Bose QuietComfort Ultra Headphones (1st Gen)"))
        assertEquals("Bose QuietComfort Ultra Earbuds", shown("Bose QC Ultra Earbuds"))
        assertEquals("Bose QuietComfort 45", shown("Bose QC45"))
        assertEquals("AirPods Pro", shown("Chris's AirPods Pro"))
    }

    @Test
    fun `a Bluetooth name is cleaned up when the table has nothing for it`() {
        assertEquals("QC Ultra", shown("Chris's QC Ultra"))
        assertEquals("QC Ultra", shown("Chris’s QC Ultra"))
        assertEquals("QC Ultra", shown("Chris's   QC  Ultra "))
        assertEquals("My Buds", shown("LE-My Buds"))
        assertEquals("My Buds", shown("My Buds (AA:BB:CC)"))
        assertEquals("My Buds", shown("My Buds_1A2B3C"))
        assertEquals("My Buds", shown("My Buds 4F:21:9C:00"))
        assertEquals("QC Ultra", shown("Chris's QC Ultra 1A2B3C"))
        assertEquals("Tune 500", shown("Tune 500"), "a plain number is part of the name")
        assertEquals("Elite 85h", shown("Elite 85h"))
        assertEquals("QC Ultra", shown("QC\u0000 Ultra\n"))
        assertEquals("Chris's", shown("Chris's"), "an owner with nothing after is left as the name")
    }

    @Test
    fun `a name that is only an address, or nothing, is Headphones`() {
        for (name in listOf("AA:BB:CC:DD:EE:FF", "aa-bb-cc-dd-ee-ff", "AABBCCDDEEFF", "LE-AA:BB:CC:DD:EE:FF", "(AA:BB:CC:DD:EE:FF)", "", "   ", "LE-", null)) {
            assertEquals("Headphones", shown(name), "name: $name")
        }
    }

    @Test
    fun `emoji are kept, and very long names are cut with an ellipsis that never splits one`() {
        assertEquals("🎧 Bose QC 🎧", shown("🎧 Bose QC 🎧"))
        assertEquals("🎧", shown("🎧"))
        val long = shown("A".repeat(200))
        assertEquals(HeadphoneNaming.MAX_SHOWN, long.length)
        assertTrue(long.endsWith("…"))
        val emoji = shown("🎧".repeat(100))
        assertTrue(emoji.endsWith("…"))
        assertTrue(emoji.length <= HeadphoneNaming.MAX_SHOWN)
        assertFalse(emoji.dropLast(1).last().isHighSurrogate(), "an emoji was cut in half")
        // A long model name is cut the same way.
        assertTrue(shown("x", "M".repeat(300), DeviceFamily.SONY).length <= HeadphoneNaming.MAX_SHOWN)
    }

    @Test
    fun `the person's own name wins, tidied, and a blank one is no name`() {
        assertEquals("Kitchen cans", shown("LE-WH-1000XM5", "WH-1000XM5", DeviceFamily.SONY, "  Kitchen   cans "))
        assertEquals("Sony WH-1000XM5", shown("LE-WH-1000XM5", "WH-1000XM5", DeviceFamily.SONY, "   "))
        assertEquals(HeadphoneNaming.MAX_RENAME, HeadphoneNaming.cleanRename("x".repeat(90))!!.length)
        assertNull(HeadphoneNaming.cleanRename(" \n "))
    }

    @Test
    fun `no shown name ever holds an address`() {
        val address = Regex("(?i)(?:[0-9a-f]{2}[:-]){5}[0-9a-f]{2}")
        for (name in listOf("AA:BB:CC:DD:EE:FF", "Buds AA:BB:CC:DD:EE:FF", "Buds (AA-BB-CC-DD-EE-FF)", "LE-AA:BB:CC:DD:EE:FF")) {
            assertFalse(address.containsMatchIn(shown(name)), name)
        }
    }

    @Test
    fun `owners are found, and a maker's own word is not an owner`() {
        assertEquals("Chris", HeadphoneNaming.ownerOf("Chris's QC Ultra"))
        assertNull(HeadphoneNaming.ownerOf("QC Ultra"))
        assertTrue(HeadphoneNaming.isPersonal("Chris's QC Ultra"))
        assertTrue(HeadphoneNaming.isPersonal("Kitchen"))
        assertFalse(HeadphoneNaming.isPersonal("Bose QC Ultra Headphones"))
        assertFalse(HeadphoneNaming.isPersonal("LE-WH-1000XM5"))
        assertFalse(HeadphoneNaming.isPersonal("Kitchen cans", listOf("Kitchen cans Pro")))
        assertFalse(HeadphoneNaming.isPersonal("AA:BB:CC:DD:EE:FF"))
    }

    @Test
    fun `the state's own names feed the rule`() {
        fun state(model: String?, name: String?, custom: String? = null, bmap: String? = null) = AppState(
            phase = Phase.Connected,
            headset = HeadphoneState(
                connection = ConnectionState(status = ConnectionStatus.CONNECTED, deviceName = name),
                info = if (model == null && custom == null) null else DeviceInfo(modelName = model, customName = custom, bmapVersion = bmap),
            ),
        )
        assertEquals("Bose QuietComfort Ultra Headphones", HeadphoneNaming.display(state("QuietComfort Ultra Headphones", "Chris's QC Ultra", bmap = "1.2.0")))
        assertEquals("QC Ultra", HeadphoneNaming.display(state(null, "Chris's QC Ultra")))
        assertEquals("Sony WH-1000XM5", HeadphoneNaming.display(state(null, "LE-WH-1000XM5")))
        assertEquals("Headphones", HeadphoneNaming.display(state(null, "AA:BB:CC:DD:EE:FF")))
        assertEquals("Headphones", HeadphoneNaming.display(state(null, null)))
    }

    // ---- the person's names, per headset key

    @Test
    fun `a rename is kept under a key that is the same for LE and plain names and never holds an address`() {
        val names = HeadphoneNames(MemorySettingsStore())
        val key = names.keyOf("LE-WH-1000XM5", "WH-1000XM5")
        assertNotNull(key)
        assertEquals(key, names.keyOf("WH-1000XM5", null))
        assertEquals(key, names.keyOf("Chris's WH-1000XM5", null))
        names.rename(key, "  Kitchen   cans ")
        assertEquals("Kitchen cans", names.renameOf(key))
        names.rename(key, "")
        assertNull(names.renameOf(key))
        // An address is never a key; the model name stands in, or there is no key.
        assertNull(names.keyOf("AA:BB:CC:DD:EE:FF", null))
        assertEquals("model qc ultra", names.keyOf("AA:BB:CC:DD:EE:FF", "QC Ultra"))
        assertNull(names.keyOf(null, null))
        assertTrue(names.keyOf("A".repeat(300), null)!!.length <= 50)
        names.rename(null, "Nothing") // no key, nothing happens
    }

    @Test
    fun `a rename shows wherever the name is shown, and survives a new session on the same settings`() {
        val store = MemorySettingsStore()
        val state = AppState(
            phase = Phase.Connected,
            headset = HeadphoneState(connection = ConnectionState(status = ConnectionStatus.CONNECTED, deviceName = "LE-WH-1000XM5"), info = DeviceInfo(modelName = "WH-1000XM5")),
        )
        val first = HeadphoneNames(store)
        assertEquals("Sony WH-1000XM5", first.displayName(state))
        val before = first.changes.value
        first.rename(first.keyOf(state), "Desk cans")
        assertTrue(first.changes.value > before, "screens that read the name are told")
        assertEquals("Desk cans", first.displayName(state))
        assertEquals("Desk cans", HeadphoneNames(store).displayName(state))
        // Another headset is not renamed by it.
        val other = state.copy(headset = state.headset.copy(connection = ConnectionState(status = ConnectionStatus.CONNECTED, deviceName = "LE-WH-1000XM4"), info = DeviceInfo(modelName = "WH-1000XM4")))
        assertEquals("Sony WH-1000XM4", first.displayName(other))
    }

    @Test
    fun `the short name for the sidebar drops the generation and the generic ending and shortens QuietComfort`() {
        assertEquals("Bose QC Ultra", HeadphoneNaming.short("Bose QuietComfort Ultra Headphones"))
        assertEquals("Bose QC Ultra", HeadphoneNaming.short("Bose QuietComfort Ultra Headphones (1st Gen)"))
        assertEquals("Sony WH-1000XM5", HeadphoneNaming.short("Sony WH-1000XM5"))
        assertEquals("Anker Soundcore Q45", HeadphoneNaming.short("Anker Soundcore Q45 Headset"))
    }

    @Test
    fun `the short name only shortens a name that starts with a maker Ruru knows`() {
        assertEquals("Living room headset", HeadphoneNaming.short("Living room headset"))
        assertEquals("Desk QuietComfort Headphones", HeadphoneNaming.short("Desk QuietComfort Headphones"))
        assertEquals("Bose Noise Cancelling Headphones 700", HeadphoneNaming.short("Bose Noise Cancelling Headphones 700"))
    }

    @Test
    fun `the short name keeps a later generation so two models never read the same`() {
        assertEquals("Bose QC Ultra", HeadphoneNaming.short("Bose QuietComfort Ultra Headphones (1st Gen)"))
        assertEquals("Bose QC Ultra (2nd Gen)", HeadphoneNaming.short("Bose QuietComfort Ultra Headphones (2nd Gen)"))
        assertTrue(HeadphoneNaming.short("Bose QuietComfort Ultra Headphones (1st Gen)") != HeadphoneNaming.short("Bose QuietComfort Ultra Headphones (2nd Gen)"))
    }

    @Test
    fun `the maker has to be a whole word at the start`() {
        assertEquals("Bosephone Pro Headset", HeadphoneNaming.short("Bosephone Pro Headset"))
        assertEquals("Applesauce Max Headphones", HeadphoneNaming.short("Applesauce Max Headphones"))
        assertEquals("Bose QC Ultra", HeadphoneNaming.short("Bose QuietComfort Ultra Headphones"))
        assertEquals("Beats Studio Pro", HeadphoneNaming.short("Beats Studio Pro"))
    }

    @Test
    fun `the short name keeps a generation wherever and however it is written`() {
        assertEquals("Bose QC Ultra (Gen 2)", HeadphoneNaming.short("Bose QuietComfort Ultra Headphones (Gen 2)"))
        assertEquals("Bose QC Ultra Gen 2", HeadphoneNaming.short("Bose QuietComfort Ultra Headphones Gen 2"))
        assertEquals("Bose QC Ultra 2nd Gen", HeadphoneNaming.short("Bose QuietComfort Ultra Headphones 2nd Gen"))
        assertEquals("Bose QC Ultra (2nd Gen)", HeadphoneNaming.short("Bose QuietComfort Ultra Headphones (2nd Gen)"))
        assertEquals("Bose QC Ultra II", HeadphoneNaming.short("Bose QuietComfort Ultra Headphones II"))
        assertEquals("Bose QC Ultra", HeadphoneNaming.short("Bose QuietComfort Ultra Headphones (Gen 1)"))
        assertEquals("Bose QC Ultra", HeadphoneNaming.short("Bose QuietComfort Ultra Headphones Gen 1"))
    }

    @Test
    fun `every bracket is read, so a colour after the generation does not hide it`() {
        assertEquals("Bose QC Ultra (2nd Gen)", HeadphoneNaming.short("Bose QuietComfort Ultra Headphones (2nd Gen) (Black)"))
        assertEquals("Bose QC Ultra (2nd Gen)", HeadphoneNaming.short("Bose QuietComfort Ultra Headphones (Black) (2nd Gen)"))
        assertEquals("Sony WH-1000XM5", HeadphoneNaming.short("Sony WH-1000XM5 (Black)"))
    }

    @Test
    fun `the short name is never empty and a name that would shrink to one word stays whole`() {
        assertEquals("Headphones", HeadphoneNaming.short("Headphones"))
        assertEquals("Sony Headphones", HeadphoneNaming.short("Sony Headphones"))
        assertEquals("Desk cans", HeadphoneNaming.short("Desk cans"))
        assertEquals("", HeadphoneNaming.short(""))
    }
}
