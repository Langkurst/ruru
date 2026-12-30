package io.github.langkurst.ruru.vendors.logitech

import io.github.langkurst.ruru.core.BatteryDetail
import io.github.langkurst.ruru.core.BatteryLevel
import io.github.langkurst.ruru.core.ControlCategory
import io.github.langkurst.ruru.core.DeviceInfo
import io.github.langkurst.ruru.core.FormFactor
import io.github.langkurst.ruru.core.HeadphoneCapabilities
import io.github.langkurst.ruru.core.HeadphoneState
import io.github.langkurst.ruru.core.VendorControl
import io.github.langkurst.ruru.core.currentTimeMillis

/** What a Logitech headset has told Ruru on this connection. */
data class LogitechStatus(
    /** The device index that answered HID++ 2.0 (FF for the G733 on its receiver). */
    val device: Int? = null,
    /** "4.2": IRoot's protocol number and target software byte. */
    val protocol: String? = null,
    val features: List<HidppFeatureEntry> = emptyList(),
    /** 0005's device type (8 = headset); null when the headset has no 0005. */
    val deviceType: Int? = null,
    /** 0005's name ("G733 Gaming Headset"); null when it has none. */
    val name: String? = null,
    val battery: Int? = null,
    val charging: Boolean? = null,
    /** The battery as a voltage (1F20), when that is all the headset gives. */
    val millivolts: Int? = null,
    /** 1F20's link bit: false when the receiver is plugged in but the headset is off or out of range. */
    val linked: Boolean? = null,
    /** 8300's level, 0..100. */
    val sidetone: Int? = null,
) {
    fun has(id: Int): Boolean = features.any { it.id == id && !it.untouchable }

    fun indexOf(id: Int): Int? = features.firstOrNull { it.id == id && !it.untouchable }?.index
}

/**
 * Reads the battery replies and turns a [LogitechStatus] into the app's [HeadphoneState]: battery,
 * the sidetone level as a slider (read-only on a model Ruru doesn't know), the model and the notes.
 * No listening modes, no noise card, no EQ: none of the HID++ headsets reports noise cancelling, and
 * the EQ's layout isn't confirmed yet.
 */
object LogitechStateMapping {
    const val SIDETONE = "logitech_sidetone"

    const val SIDETONE_HINT = "How much of your own voice you hear in the headset"
    const val READ_ONLY_REASON = "Wubwob doesn't change settings on a Logitech model it doesn't know yet"

    const val SUPPORT_NOTE =
        "Experimental: built from Logitech's published HID++ documents and a virtual headset, not yet tried on real hardware."
    const val UNKNOWN_NOTE =
        "Experimental: Wubwob doesn't know this Logitech model yet, so it shows what the headset reports and changes nothing."
    const val OFF_NOTE = "The receiver is plugged in, but the headset is off or out of range."

    // ---- Battery replies ------------------------------------------------------------------

    /**
     * Battery percent from a 1F20 voltage. Li-ion under light load, 3.50 V empty to 4.05 V full;
     * Logitech publishes no curve, so this is an estimate and readings outside 3.0-5.0 V are dropped.
     */
    fun percentFromMillivolts(mv: Int): Int? {
        if (mv !in 3_000..5_000) return null
        val curve = VOLTAGE_CURVE
        if (mv >= curve.first().first) return 100
        if (mv <= curve.last().first) return 0
        for (i in 0 until curve.size - 1) {
            val (hiMv, hiPct) = curve[i]
            val (loMv, loPct) = curve[i + 1]
            if (mv in loMv..hiMv) return loPct + (mv - loMv) * (hiPct - loPct) / (hiMv - loMv)
        }
        return null
    }

    private val VOLTAGE_CURVE: List<Pair<Int, Int>> = listOf(
        4_050 to 100, 3_970 to 90, 3_900 to 80, 3_850 to 70, 3_810 to 60, 3_780 to 50,
        3_750 to 40, 3_720 to 30, 3_690 to 20, 3_620 to 10, 3_500 to 0,
    )

    /** 1F20 getAdcMeasurement: `[mV hi][mV lo][flags]`, flags bit 0 linked, 1 charging, 2 full. */
    fun foldAdc(s: LogitechStatus, r: HidppReport): LogitechStatus {
        val mv = (r.param(0) shl 8) or r.param(1)
        val flags = r.param(2)
        val linked = flags and 0x01 != 0
        if (!linked) return s.copy(linked = false, battery = null, charging = null, millivolts = null)
        val full = flags and 0x04 != 0
        return s.copy(
            linked = true,
            millivolts = mv,
            battery = if (full) 100 else percentFromMillivolts(mv),
            charging = flags and 0x02 != 0 && !full,
        )
    }

    /** 1004 getStatus: `[percent][level][charging status][external power]`; [percentIsReal] from getCapabilities bit 1. */
    fun foldUnified(s: LogitechStatus, r: HidppReport, percentIsReal: Boolean): LogitechStatus {
        val level = r.param(1)
        val percent = if (percentIsReal) r.param(0).takeIf { it in 0..100 } else when {
            level and 0x08 != 0 -> 100
            level and 0x04 != 0 -> 50
            level and 0x02 != 0 -> 20
            level and 0x01 != 0 -> 5
            else -> null
        }
        val status = r.param(2)
        return s.copy(battery = if (status == 3) 100 else percent, charging = status in CHARGING, linked = true)
    }

    /** 1000 getBatteryLevelStatus: `[percent, 0 = unknown][next level][status]`. */
    fun foldBatteryStatus(s: LogitechStatus, r: HidppReport): LogitechStatus {
        val status = r.param(2)
        val percent = r.param(0).takeIf { it in 1..100 }
        return s.copy(battery = if (status == 3) 100 else percent, charging = status in CHARGING, linked = true)
    }

    /** Charging, charging's final stage and charging slowly, in both 1000's and 1004's numbering. */
    private val CHARGING = setOf(1, 2, 4)

    // ---- Controls and state --------------------------------------------------------------------

    fun controls(s: LogitechStatus, writes: Boolean): List<VendorControl> = buildList {
        if (s.has(HidppFeatures.SIDETONE) && s.sidetone != null) {
            add(
                VendorControl(
                    SIDETONE, "Sidetone", SIDETONE_HINT,
                    value = s.sidetone.coerceIn(LogitechCommands.SIDETONE_RANGE),
                    range = LogitechCommands.SIDETONE_RANGE,
                    category = ControlCategory.GENERAL,
                    // A model Ruru doesn't know shows the level as a plain value; the support note says why.
                    readOnly = !writes,
                ),
            )
        }
    }

    fun capabilities(s: LogitechStatus, model: LogitechModel?): HeadphoneCapabilities = HeadphoneCapabilities(
        spatialAudio = false,
        ancToggle = false,
        liveNoiseControl = false,
        noiseCancelling = false,
        windBlock = false,
        editableModes = false,
        favoriteModes = false,
        listeningModes = false,
        modesOnHome = false,
        verified = false,
        formFactor = FormFactor.HEADPHONES,
        supportNote = when {
            s.linked == false -> OFF_NOTE
            model == null -> UNKNOWN_NOTE
            else -> SUPPORT_NOTE
        },
    )

    fun info(s: LogitechStatus, model: LogitechModel?, productId: Int?): DeviceInfo {
        val name = model?.fullName ?: s.name?.let { if (it.startsWith("Logitech", ignoreCase = true)) it else "Logitech $it" }
        return DeviceInfo(productName = name, modelName = name, productId = productId, bmapVersion = null)
    }

    fun apply(
        state: HeadphoneState,
        s: LogitechStatus,
        model: LogitechModel?,
        writes: Boolean,
        productId: Int?,
        now: Long = currentTimeMillis(),
    ): HeadphoneState = state.copy(
        batteryPercent = s.battery,
        isCharging = s.charging,
        battery = s.battery?.let { BatteryDetail(overall = BatteryLevel(it, charging = s.charging)) },
        modes = emptyList(),
        currentModeIndex = null,
        noise = null,
        eq = null,
        vendorControls = controls(s, writes),
        info = info(s, model, productId),
        capabilities = capabilities(s, model),
        lastUpdatedMillis = now,
    )
}
