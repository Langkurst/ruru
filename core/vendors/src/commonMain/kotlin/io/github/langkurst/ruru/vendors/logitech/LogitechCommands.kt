package io.github.langkurst.ruru.vendors.logitech

import io.github.langkurst.ruru.vendors.logitech.HidppFeatures as F

/**
 * Every HID++ request Ruru builds, and nothing else: reads, plus one write (the sidetone level).
 * [LogitechWriteGuard] lets out exactly these shapes. Function numbers from Logitech's drafts
 * (IRoot, IFeatureSet, device name and type, battery status) and OpenLogi's reference (unified
 * battery, ADC measurement, sidetone; see `.plan/logitech.md` for how sure each one is).
 */
object LogitechCommands {
    /** IRoot getProtocolVersion(0, 0, ping): the reply echoes [ping]; HID++ 1.0 answers with an error. */
    fun ping(device: Int, ping: Int) = HidppRequest(device, 0, 1, bytes(0, 0, ping))

    /** IRoot getFeature(id): the reply's first byte is the index (0 = absent), then type and version. */
    fun featureIndex(device: Int, id: Int) = HidppRequest(device, 0, 0, bytes(id shr 8, id and 0xFF))

    /** IFeatureSet getCount: features besides IRoot. */
    fun featureCount(device: Int, featureSet: Int) = HidppRequest(device, featureSet, 0)

    /** IFeatureSet getFeatureId(i), i in 1..count: id (two bytes), type, version. */
    fun featureAt(device: Int, featureSet: Int, i: Int) = HidppRequest(device, featureSet, 1, bytes(i))

    fun nameLength(device: Int, index: Int) = HidppRequest(device, index, 0)

    fun nameChunk(device: Int, index: Int, from: Int) = HidppRequest(device, index, 1, bytes(from))

    fun deviceType(device: Int, index: Int) = HidppRequest(device, index, 2)

    /** 1000 getBatteryLevelStatus: percent (0 = unknown), next level, status. */
    fun batteryStatus(device: Int, index: Int) = HidppRequest(device, index, 0)

    /** 1004 getCapabilities: levels mask, flags (bit 1: the percentage is real). */
    fun unifiedCapabilities(device: Int, index: Int) = HidppRequest(device, index, 0)

    /** 1004 getStatus: percent, level, charging status, external power. */
    fun unifiedStatus(device: Int, index: Int) = HidppRequest(device, index, 1)

    /** 1F20 getAdcMeasurement: millivolts (two bytes), flags (bit 0 linked, 1 charging, 2 full). */
    fun adc(device: Int, index: Int) = HidppRequest(device, index, 0)

    /** 8300 getLevel: 0..100. */
    fun sidetoneGet(device: Int, index: Int) = HidppRequest(device, index, 0)

    /** 8300 setLevel(level), 0..100: the only write Ruru sends to a Logitech headset. */
    fun sidetoneSet(device: Int, index: Int, level: Int): HidppRequest {
        require(level in SIDETONE_RANGE) { "sidetone is 0 to 100" }
        return HidppRequest(device, index, 1, bytes(level))
    }

    val SIDETONE_RANGE: IntRange = 0..100

    /** Device type 8 in 0005's getDeviceType; the other types (mouse 3, keyboard 0, receiver 7…) are refused. */
    const val TYPE_HEADSET = 8

    /** The ids [LogitechWriteGuard] lets IRoot look up: the features Ruru uses. */
    val LOOKUPS: Set<Int> = F.USED

    private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }
}

/**
 * The one gate every HID++ request passes before it reaches the headset: an allow-list of exact
 * shapes, refuse by default. The feature index alone means nothing (each device numbers its features
 * its own way), so the guard looks the index up in the device's own table ([featureAt]) and judges the
 * feature id, the function and every parameter byte.
 *
 * It refuses: any report but Ruru's long request from Ruru's software id to the device indexes Ruru
 * uses; any feature the table doesn't list; anything to a feature on [HidppFeatures.NEVER] or flagged
 * hidden or engineering; any function or parameter Ruru doesn't build in [LogitechCommands]; and the
 * one write (sidetone) unless [writesAllowed] says this model is one Ruru changes.
 */
class LogitechWriteGuard(
    private val featureAt: (Int) -> HidppFeatureEntry?,
    private val writesAllowed: () -> Boolean,
) {
    fun isAllowed(r: HidppRequest): Boolean = isRead(r) || isWrite(r)

    fun isRead(r: HidppRequest): Boolean {
        if (!fromRuru(r)) return false
        if (r.featureIndex == 0) {
            return when (r.function) {
                0 -> ((r.param(0) shl 8) or r.param(1)) in LogitechCommands.LOOKUPS && zeroFrom(r, 2)
                1 -> r.param(0) == 0 && r.param(1) == 0 && zeroFrom(r, 3)
                else -> false
            }
        }
        val f = featureAt(r.featureIndex)?.takeUnless { it.untouchable } ?: return false
        return when (f.id) {
            HidppFeatures.FEATURE_SET -> (r.function == 0 && zeroFrom(r, 0)) || (r.function == 1 && r.param(0) in 1..0xFE && zeroFrom(r, 1))
            HidppFeatures.DEVICE_NAME -> (r.function == 0 && zeroFrom(r, 0)) || (r.function == 1 && zeroFrom(r, 1)) || (r.function == 2 && zeroFrom(r, 0))
            HidppFeatures.BATTERY_STATUS -> r.function == 0 && zeroFrom(r, 0)
            HidppFeatures.UNIFIED_BATTERY -> r.function in 0..1 && zeroFrom(r, 0)
            HidppFeatures.ADC_MEASUREMENT -> r.function == 0 && zeroFrom(r, 0)
            HidppFeatures.SIDETONE -> r.function == 0 && zeroFrom(r, 0)
            else -> false
        }
    }

    fun isWrite(r: HidppRequest): Boolean {
        if (!fromRuru(r) || r.featureIndex == 0) return false
        val f = featureAt(r.featureIndex)?.takeUnless { it.untouchable } ?: return false
        return f.id == HidppFeatures.SIDETONE && r.function == 1 && r.param(0) in LogitechCommands.SIDETONE_RANGE &&
            zeroFrom(r, 1) && writesAllowed()
    }

    private fun fromRuru(r: HidppRequest) = r.device in Hidpp.DEVICE_INDEXES && r.softwareId == Hidpp.SOFTWARE_ID

    private fun zeroFrom(r: HidppRequest, i: Int) = (i until r.params.size).all { r.params[it].toInt() == 0 }
}
