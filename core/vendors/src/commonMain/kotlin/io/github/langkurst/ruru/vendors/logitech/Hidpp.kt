package io.github.langkurst.ruru.vendors.logitech

/**
 * HID++ 2.0 as Logitech's public drafts describe it (HID++ 2.0 draft 2012-06-04 and the x0000/x0001
 * feature documents; see `.plan/logitech.md`), written for Ruru from those documents.
 *
 * A message is one HID report: `[report id][device index][feature index][function << 4 | software id]
 * [parameters…]`, big-endian. Short reports (`10`) are 7 bytes, long (`11`) 20 and very long (`12`) 64.
 * Ruru only ever sends long reports: the G733's collection takes nothing else, and every HID++ 2.0
 * device takes them. It reads all three.
 */
object Hidpp {
    const val SHORT = 0x10
    const val LONG = 0x11
    const val VERY_LONG = 0x12
    const val SHORT_SIZE = 7
    const val LONG_SIZE = 20
    const val VERY_LONG_SIZE = 64

    /** A HID++ 2.0 error: this feature index in byte 2. */
    const val ERROR_2 = 0xFF

    /** A HID++ 1.0 error (a receiver): this sub id in byte 2. */
    const val ERROR_1 = 0x8F

    /** The receiver itself, or a device on a cable or its own LIGHTSPEED receiver (the G733 answers here). */
    const val DIRECT = 0xFF

    /** The first slot behind a receiver; tried when [DIRECT] stays silent. */
    const val FIRST_SLOT = 0x01

    /** The device indexes Ruru talks to, in the order it tries them. */
    val DEVICE_INDEXES: List<Int> = listOf(DIRECT, FIRST_SLOT)

    /**
     * The software id a request is built with, in its low nibble. 0 is reserved for the device's own
     * notifications, so a reply (which echoes it) can never be mistaken for one.
     */
    const val SOFTWARE_ID = 0x0A

    /**
     * The software ids Ruru sends with: [HidppConnection] gives each request the next one in turn, so a
     * reply that arrives after its request timed out carries another id than the request now waiting
     * and is never taken for its answer (two reads of the feature table look alike otherwise).
     */
    val SOFTWARE_IDS: IntRange = 0x08..0x0F

    /** HID++ 2.0 error codes, from the draft's table. */
    fun errorName(code: Int): String = when (code) {
        0 -> "no error"
        1 -> "unknown"
        2 -> "invalid argument"
        3 -> "out of range"
        4 -> "hardware error"
        5 -> "not available now"
        6 -> "invalid feature index"
        7 -> "invalid function"
        8 -> "busy"
        9 -> "unsupported"
        else -> "error $code"
    }

    const val ERR_NOT_AVAILABLE = 5
    const val ERR_BUSY = 8
}

/** A request Ruru builds. [params] are at most 16 bytes; the rest of the long report is zero. */
class HidppRequest(
    val device: Int,
    val featureIndex: Int,
    val function: Int,
    val params: ByteArray = ByteArray(0),
    val softwareId: Int = Hidpp.SOFTWARE_ID,
) {
    init {
        require(device in 0..0xFF && featureIndex in 0..0xFE) { "device or feature index out of range" }
        require(function in 0..0x0F && softwareId in 1..0x0F) { "function or software id out of range" }
        require(params.size <= Hidpp.LONG_SIZE - 4) { "a long report carries 16 parameter bytes" }
    }

    /** The long report as it goes out, 20 bytes. */
    fun encode(): ByteArray = ByteArray(Hidpp.LONG_SIZE).also { r ->
        r[0] = Hidpp.LONG.toByte()
        r[1] = device.toByte()
        r[2] = featureIndex.toByte()
        r[3] = ((function shl 4) or softwareId).toByte()
        params.copyInto(r, 4)
    }

    /** Unsigned parameter [i], 0 past the end. */
    fun param(i: Int): Int = if (i < params.size) params[i].toInt() and 0xFF else 0

    /** The same request with another software id. */
    fun withSoftwareId(id: Int): HidppRequest = HidppRequest(device, featureIndex, function, params, id)

    override fun toString(): String = "dev ${hex(device)} feature ${hex(featureIndex)} fn $function"
}

/** A report the headset sent, decoded but kept whole: errors and notifications read the same bytes differently. */
class HidppReport private constructor(private val bytes: ByteArray) {
    val reportId: Int get() = u(0)
    val device: Int get() = u(1)
    val featureIndex: Int get() = u(2)
    val function: Int get() = u(3) shr 4
    val softwareId: Int get() = u(3) and 0x0F

    /** Unsigned parameter [i] (byte 4 + i), 0 past the end. */
    fun param(i: Int): Int = u(4 + i)

    val paramCount: Int get() = bytes.size - 4

    /** A HID++ 2.0 error reply: `[rid][dev][FF][failed feature index][fn|swid][code]`. */
    val isError: Boolean get() = featureIndex == Hidpp.ERROR_2

    /** A HID++ 1.0 error reply (a receiver, or a device that only speaks 1.0): `[10][dev][8F][sub id][address][code]`. */
    val isLegacyError: Boolean get() = featureIndex == Hidpp.ERROR_1

    val errorCode: Int get() = u(5)

    /** Something the device sent by itself (software id 0), not a reply. */
    val isNotification: Boolean get() = !isError && !isLegacyError && softwareId == 0

    /** True when this is the reply (or the error reply) to [r]. */
    fun answers(r: HidppRequest): Boolean {
        if (device != r.device) return false
        val fnSwid = (r.function shl 4) or r.softwareId
        return when {
            isError || isLegacyError -> u(3) == r.featureIndex && u(4) == fnSwid
            else -> featureIndex == r.featureIndex && u(3) == fnSwid
        }
    }

    private fun u(i: Int): Int = if (i < bytes.size) bytes[i].toInt() and 0xFF else 0

    override fun toString(): String = when {
        isError -> "dev ${hex(device)} error ${Hidpp.errorName(errorCode)} for feature ${hex(u(3))}"
        isLegacyError -> "dev ${hex(device)} HID++ 1.0 error $errorCode"
        else -> "dev ${hex(device)} feature ${hex(featureIndex)} fn $function${if (isNotification) " (event)" else ""}"
    }

    companion object {
        /**
         * The report, or null when it isn't HID++ (another report id, or shorter than its id says).
         * A longer buffer (Windows pads to the collection's input length) is cut to the report's size.
         */
        fun decode(report: ByteArray): HidppReport? {
            if (report.isEmpty()) return null
            val size = when (report[0].toInt() and 0xFF) {
                Hidpp.SHORT -> Hidpp.SHORT_SIZE
                Hidpp.LONG -> Hidpp.LONG_SIZE
                Hidpp.VERY_LONG -> Hidpp.VERY_LONG_SIZE
                else -> return null
            }
            if (report.size < size) return null
            return HidppReport(report.copyOf(size))
        }
    }
}

internal fun hex(v: Int): String = v.toString(16).padStart(2, '0').uppercase()

internal fun hex4(v: Int): String = v.toString(16).padStart(4, '0').uppercase()

/** One row of the device's feature table, as IFeatureSet reports it. */
data class HidppFeatureEntry(val index: Int, val id: Int, val type: Int, val version: Int) {
    val obsolete: Boolean get() = type and 0x80 != 0

    /** Logitech's x0000 document: "should not be known/managed/used by end user configuration SW". */
    val hidden: Boolean get() = type and 0x40 != 0

    /** For Logitech's own testing and manufacturing. */
    val engineering: Boolean get() = type and 0x20 != 0

    /** Ruru sends nothing to a feature that is hidden, engineering-only or on [HidppFeatures.NEVER]. */
    val untouchable: Boolean get() = hidden || engineering || id in HidppFeatures.NEVER
}

/**
 * The feature ids Ruru knows, the few it uses and the ones it must never send anything to. Ids and
 * names from Logitech's drafts and OpenLogi's Apache-2.0 HID++ reference (openlogi.org/hidpp).
 */
object HidppFeatures {
    const val ROOT = 0x0000
    const val FEATURE_SET = 0x0001
    const val DEVICE_NAME = 0x0005
    const val BATTERY_STATUS = 0x1000
    const val UNIFIED_BATTERY = 0x1004
    const val ADC_MEASUREMENT = 0x1F20
    const val SIDETONE = 0x8300

    /** The features Ruru sends anything to (besides IRoot at index 0). */
    val USED: Set<Int> = setOf(FEATURE_SET, DEVICE_NAME, BATTERY_STATUS, UNIFIED_BATTERY, ADC_MEASUREMENT, SIDETONE)

    /**
     * Never sent anything, whatever the device reports: firmware update and DFU (00C0-00C3, 00D0,
     * 00D1), firmware properties (1F1F), reset (1802), out-of-box state (1805), device properties
     * (1806), manufacturing tests (1800), pairing slots and host switching (1DF0, 1814), identity
     * (0004, 0021), friendly-name writes (0007), hidden features (1E00), onboard profiles (8100),
     * charging control (1010) and G-keys (8010: taking it over diverts the G733's mute button).
     */
    val NEVER: Set<Int> = setOf(
        0x00C0, 0x00C1, 0x00C2, 0x00C3, 0x00D0, 0x00D1, 0x1F1F, 0x1802, 0x1805, 0x1806, 0x1800,
        0x1DF0, 0x1814, 0x0004, 0x0021, 0x0007, 0x1E00, 0x8100, 0x1010, 0x8010,
    )

    /** The name the probe and the Lab print for [id]; null for one Ruru doesn't know. */
    fun name(id: Int): String? = when (id) {
        ROOT -> "Root"
        FEATURE_SET -> "Feature set"
        0x0002 -> "Feature info"
        0x0003 -> "Device information"
        0x0004 -> "Unit id"
        DEVICE_NAME -> "Device name and type"
        0x0007 -> "Friendly name"
        0x0020 -> "Configuration change"
        0x0021 -> "Unique random id"
        0x00C0, 0x00C1, 0x00C2, 0x00C3, 0x00D0, 0x00D1 -> "Firmware update"
        BATTERY_STATUS -> "Battery status"
        0x1001 -> "Battery voltage"
        UNIFIED_BATTERY -> "Unified battery"
        0x1010 -> "Charging control"
        0x1800 -> "Generic test"
        0x1802 -> "Device reset"
        0x1805 -> "Out-of-box state"
        0x1806 -> "Device properties"
        0x1814 -> "Change host"
        0x1DF0 -> "Remaining pairings"
        0x1E00 -> "Hidden features"
        0x1F1F -> "Firmware properties"
        ADC_MEASUREMENT -> "Battery voltage (ADC)"
        0x8010 -> "G-keys"
        0x8070 -> "Colour LED effects"
        0x8071 -> "RGB effects"
        0x8100 -> "Onboard profiles"
        SIDETONE -> "Sidetone"
        0x8310 -> "Equaliser"
        0x8320 -> "Headset output"
        else -> null
    }
}
