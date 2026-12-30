package io.github.langkurst.ruru.vendors.logitech

import io.github.langkurst.ruru.vendors.logitech.LogitechCommands as C
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The write guard: refuse by default. A device's own feature table (indexes in its own order) is
 * what the guard judges every request against.
 */
class LogitechWriteGuardTest {
    private val table = listOf(
        HidppFeatureEntry(1, HidppFeatures.FEATURE_SET, 0, 2),
        HidppFeatureEntry(2, HidppFeatures.DEVICE_NAME, 0, 3),
        HidppFeatureEntry(3, HidppFeatures.ADC_MEASUREMENT, 0, 4),
        HidppFeatureEntry(4, HidppFeatures.UNIFIED_BATTERY, 0, 2),
        HidppFeatureEntry(5, HidppFeatures.BATTERY_STATUS, 0, 0),
        HidppFeatureEntry(6, HidppFeatures.SIDETONE, 0, 0),
        HidppFeatureEntry(7, 0x00C2, 0, 0), // firmware update
        HidppFeatureEntry(8, 0x1802, 0, 0), // device reset
        HidppFeatureEntry(9, 0x1814, 0, 0), // change host
        HidppFeatureEntry(10, 0x8010, 0, 0), // G-keys (the G733's mute button)
        HidppFeatureEntry(11, 0x1E00, 0x40, 0), // hidden features, flagged hidden
        HidppFeatureEntry(12, HidppFeatures.SIDETONE, 0x20, 0), // a second sidetone flagged engineering
        HidppFeatureEntry(13, 0x8310, 0, 1), // EQ: known, not used yet
        HidppFeatureEntry(14, 0x8070, 0, 3), // lighting: known, not used yet
    ).associateBy { it.index }

    private fun guard(writes: Boolean) = LogitechWriteGuard(featureAt = { table[it] }, writesAllowed = { writes })
    private val reads = guard(writes = false)
    private val writes = guard(writes = true)

    private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

    @Test fun `every request Ruru builds passes, at both device indexes`() {
        for (dev in Hidpp.DEVICE_INDEXES) {
            val built = listOf(
                C.ping(dev, 0x5B), C.featureIndex(dev, HidppFeatures.FEATURE_SET), C.featureIndex(dev, HidppFeatures.SIDETONE),
                C.featureCount(dev, 1), C.featureAt(dev, 1, 14), C.nameLength(dev, 2), C.nameChunk(dev, 2, 16), C.deviceType(dev, 2),
                C.adc(dev, 3), C.unifiedCapabilities(dev, 4), C.unifiedStatus(dev, 4), C.batteryStatus(dev, 5), C.sidetoneGet(dev, 6),
            )
            for (r in built) {
                assertTrue(reads.isRead(r), "$r should be a read")
                assertFalse(reads.isWrite(r), "$r is not a write")
            }
            assertTrue(writes.isWrite(C.sidetoneSet(dev, 6, 0)))
            assertTrue(writes.isWrite(C.sidetoneSet(dev, 6, 100)))
        }
    }

    @Test fun `the sidetone write passes only on a model Ruru changes`() {
        assertFalse(reads.isAllowed(C.sidetoneSet(0xFF, 6, 50)), "an unknown model is read only")
        assertTrue(writes.isAllowed(C.sidetoneSet(0xFF, 6, 50)))
    }

    @Test fun `a sidetone write with a value out of range or extra bytes is refused`() {
        assertFalse(writes.isAllowed(HidppRequest(0xFF, 6, 1, bytes(101))))
        assertFalse(writes.isAllowed(HidppRequest(0xFF, 6, 1, bytes(0xFF))))
        assertFalse(writes.isAllowed(HidppRequest(0xFF, 6, 1, bytes(50, 1))))
        assertFalse(writes.isAllowed(HidppRequest(0xFF, 6, 0, bytes(50))), "a read with a stray byte")
        // Sidetone's mute functions (2 and 3) and anything past them are not Ruru's.
        for (fn in 2..15) assertFalse(writes.isAllowed(HidppRequest(0xFF, 6, fn)), "sidetone fn $fn")
    }

    @Test fun `nothing at all reaches firmware, reset, host, G-key, hidden or engineering features`() {
        val payloads = listOf(ByteArray(0), bytes(1), bytes(0, 1), bytes(0xFF, 0xFF, 0xFF))
        for (index in listOf(7, 8, 9, 10, 11, 12)) for (fn in 0..15) for (p in payloads) {
            val r = HidppRequest(0xFF, index, fn, p)
            assertFalse(writes.isAllowed(r), "feature ${hex4(table.getValue(index).id)} fn $fn")
        }
    }

    @Test fun `known features Ruru doesn't use yet stay closed, reads included`() {
        for (index in listOf(13, 14)) for (fn in 0..15) assertFalse(writes.isAllowed(HidppRequest(0xFF, index, fn)), "index $index fn $fn")
    }

    @Test fun `an index the device didn't list is refused`() {
        assertFalse(writes.isAllowed(HidppRequest(0xFF, 15, 0)))
        assertFalse(LogitechWriteGuard(featureAt = { null }, writesAllowed = { true }).isAllowed(C.sidetoneSet(0xFF, 6, 50)))
    }

    @Test fun `IRoot answers only Ruru's two questions, and only about features Ruru uses`() {
        assertFalse(writes.isAllowed(C.featureIndex(0xFF, 0x00C2)), "looking up firmware update")
        assertFalse(writes.isAllowed(C.featureIndex(0xFF, 0x8310)), "looking up a feature Wubwob doesn't use")
        assertFalse(writes.isAllowed(HidppRequest(0xFF, 0, 0, bytes(0x83, 0x00, 1))))
        assertFalse(writes.isAllowed(HidppRequest(0xFF, 0, 1, bytes(1, 0, 0x5B))))
        for (fn in 2..15) assertFalse(writes.isAllowed(HidppRequest(0xFF, 0, fn)), "IRoot fn $fn")
    }

    @Test fun `only Ruru's software id and device indexes pass`() {
        assertFalse(writes.isAllowed(HidppRequest(0xFF, 6, 0, softwareId = 1)))
        assertFalse(writes.isAllowed(HidppRequest(0x02, 6, 0)))
        assertFalse(writes.isAllowed(HidppRequest(0x00, 6, 0)))
    }

    @Test fun `feature set and name reads take only their own index arguments`() {
        assertFalse(writes.isAllowed(HidppRequest(0xFF, 1, 1, bytes(0))), "feature 0 is IRoot, read through IRoot")
        assertFalse(writes.isAllowed(HidppRequest(0xFF, 1, 1, bytes(3, 1))))
        assertFalse(writes.isAllowed(HidppRequest(0xFF, 1, 2)))
        assertFalse(writes.isAllowed(HidppRequest(0xFF, 2, 3)))
        assertFalse(writes.isAllowed(HidppRequest(0xFF, 3, 1)), "ADC has one read")
        assertFalse(writes.isAllowed(HidppRequest(0xFF, 4, 2)), "unified battery's other functions")
    }
}
