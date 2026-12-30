package io.github.langkurst.ruru.app

import io.github.langkurst.ruru.core.ControlCategory
import io.github.langkurst.ruru.core.HeadphoneState
import io.github.langkurst.ruru.core.SupportTier
import io.github.langkurst.ruru.vendors.DeviceFamily

/** What the "Your headphones support" summary can say about. Each has a name in the strings (`compat_feature_*`). */
enum class Feature {
    BATTERY, MODES, NOISE, WIND_BLOCK, IMMERSIVE, EQUALISER, TOUCH, SHORTCUT, MULTIPOINT, SELF_VOICE, AUTO_OFF,
    AUTO_PLAY, AUTO_ANSWER, VOICE_PROMPTS, PLAYBACK, DEVICES, MAKER_SETTINGS,

    /** Everything beyond the battery, for a headset Ruru can only read the battery of or has no control link for. */
    SETTINGS,
}

/** Why a feature is not there: one line each (`compat_why_*`). */
enum class Why { NOT_REPORTED, NO_MODES, NO_CANCELLING, NO_WIND_BLOCK, NO_IMMERSIVE, BATTERY_ONLY, NO_LINK, TURNED_OFF }

/** A known setting these headphones don't have (or have turned off), drawn greyed out with its reason. */
data class Missing(
    val feature: Feature?,
    /** The maker's own title, for one of its controls that is switched off ([feature] is null then). */
    val title: String?,
    val why: Why,
    /** The reason in the maker's words, when its mapping gave one; it goes before [why]. */
    val reason: String? = null,
)

/**
 * The connected headphones as the "Your headphones support" summary shows them: the maker and model, the
 * support tier, what works, and what a maker or model is known to have that these headphones don't, with
 * the reason. Built from the capabilities and what the headset has reported, so every screen agrees.
 */
data class SupportSummary(
    val maker: String?,
    val model: String?,
    val tier: SupportTier?,
    val works: List<Feature>,
    val missing: List<Missing>,
) {
    /** The summary as plain English lines, for the bug report. */
    fun toText(): String = buildString {
        appendLine("Maker: ${maker ?: "unknown"}")
        appendLine("Model: ${model ?: "unknown"}")
        appendLine("Support: ${tier?.name?.lowercase()?.replace('_', ' ') ?: "none yet"}")
        appendLine("Works: ${works.joinToString(", ") { it.english() }.ifEmpty { "nothing yet" }}")
        if (missing.isNotEmpty()) appendLine("Not available: ${missing.joinToString("; ") { (it.feature?.english() ?: it.title.orEmpty()) + " (" + (it.reason ?: it.why.english()) + ")" }}")
    }

    companion object {
        /** The summary for [state] on the system called [platformName] (the tier depends on it). */
        fun of(state: AppState, platformName: String = state.platformName): SupportSummary {
            val h = state.headset
            val caps = h.capabilities
            val family = HeadphoneNaming.makerOf(h)
            val maker = family?.brandName() ?: if (family == DeviceFamily.APPLE_ADVERT) "Apple" else null
            val model = h.info?.modelName?.takeIf { it.isNotBlank() }
            val tier = SupportTier.of(h, platformName)
            val works = ArrayList<Feature>()
            val missing = ArrayList<Missing>()

            fun has(feature: Feature, present: Boolean, whyNot: Why = Why.NOT_REPORTED) {
                if (present) works += feature else missing += Missing(feature, null, whyNot)
            }

            if (!caps.ownSettings || caps.batteryOnly) {
                // Ruru reads the battery and nothing else of these headphones; say that once, not feature by feature.
                if (h.batteryPercent != null || h.battery != null) works += Feature.BATTERY
                missing += Missing(Feature.SETTINGS, null, if (caps.ownSettings || caps.batteryOnly) Why.BATTERY_ONLY else Why.NO_LINK)
                return SupportSummary(maker, model, tier, works, missing)
            }

            val bose = family == DeviceFamily.BOSE
            val brandControls = h.vendorControls.filter { it.enabled && !it.readOnly }
            val ownEq = h.eq != null || h.vendorControls.any { it.id.contains("eq", ignoreCase = true) && it.enabled }

            if (h.batteryPercent != null || h.battery != null) works += Feature.BATTERY else if (bose) missing += Missing(Feature.BATTERY, null, Why.NOT_REPORTED)

            // The capability flags are the maker's own answers, so they decide for every maker; the plain
            // "this headset did not report it" lines are only for the makers whose settings are a fixed known list.
            val hasModes = caps.listeningModes && h.modes.isNotEmpty()
            if (hasModes) works += Feature.MODES else if (!caps.listeningModes || bose) missing += Missing(Feature.MODES, null, if (!caps.listeningModes) Why.NO_MODES else Why.NOT_REPORTED)
            val hasNoise = h.noise != null && caps.noiseCancelling
            if (hasNoise) works += Feature.NOISE else if (!caps.noiseCancelling || bose) missing += Missing(Feature.NOISE, null, if (!caps.noiseCancelling) Why.NO_CANCELLING else Why.NOT_REPORTED)
            if (bose) {
                has(Feature.WIND_BLOCK, hasNoise && caps.windBlock, if (!caps.windBlock) Why.NO_WIND_BLOCK else Why.NOT_REPORTED)
                has(Feature.IMMERSIVE, hasNoise && caps.spatialAudio, if (!caps.spatialAudio) Why.NO_IMMERSIVE else Why.NOT_REPORTED)
            }
            if (ownEq) works += Feature.EQUALISER else if (bose) missing += Missing(Feature.EQUALISER, null, Why.NOT_REPORTED)
            val touch = h.touchControlsEnabled != null || h.vendorControls.any { it.category == ControlCategory.CONTROLS && it.enabled }
            if (touch) works += Feature.TOUCH else if (bose) missing += Missing(Feature.TOUCH, null, Why.NOT_REPORTED)
            if (bose) {
                has(Feature.SHORTCUT, h.allShortcutButtons.isNotEmpty())
                has(Feature.MULTIPOINT, h.multipointEnabled != null)
                has(Feature.SELF_VOICE, h.sidetone != null)
                has(Feature.AUTO_OFF, h.autoOffMinutes != null)
                has(Feature.AUTO_PLAY, h.autoPlayPause != null)
                has(Feature.AUTO_ANSWER, h.autoAnswer != null)
                has(Feature.VOICE_PROMPTS, h.voicePrompts != null)
                has(Feature.PLAYBACK, h.volume != null || h.supportedTransportControls.isNotEmpty())
                has(Feature.DEVICES, h.pairedDevices.isNotEmpty())
            } else {
                if (h.autoOffMinutes != null) works += Feature.AUTO_OFF
                if (h.volume != null || h.supportedTransportControls.isNotEmpty()) works += Feature.PLAYBACK
                if (h.pairedDevices.isNotEmpty()) works += Feature.DEVICES
            }
            val brandOnly = brandControls.any { c -> c.category != ControlCategory.SOUND && !c.id.contains("eq", ignoreCase = true) }
            if (brandControls.isNotEmpty() && (!bose || brandOnly)) works += Feature.MAKER_SETTINGS
            // A control the maker's mapping switched off keeps its place, greyed, with the reason it gave.
            h.vendorControls.filter { !it.enabled }.forEach { c ->
                missing += Missing(null, c.title, Why.TURNED_OFF, reason = c.disabledReason)
            }
            return SupportSummary(maker, model, tier, works.distinct(), missing)
        }
    }
}

private fun Feature.english(): String = when (this) {
    Feature.BATTERY -> "battery"
    Feature.MODES -> "listening modes"
    Feature.NOISE -> "noise level"
    Feature.WIND_BLOCK -> "wind block"
    Feature.IMMERSIVE -> "immersive audio"
    Feature.EQUALISER -> "equaliser"
    Feature.TOUCH -> "touch controls"
    Feature.SHORTCUT -> "shortcut button"
    Feature.MULTIPOINT -> "multipoint"
    Feature.SELF_VOICE -> "self voice"
    Feature.AUTO_OFF -> "auto off"
    Feature.AUTO_PLAY -> "auto play and pause"
    Feature.AUTO_ANSWER -> "auto answer"
    Feature.VOICE_PROMPTS -> "voice prompts"
    Feature.PLAYBACK -> "volume and playback"
    Feature.DEVICES -> "paired devices"
    Feature.MAKER_SETTINGS -> "maker settings"
    Feature.SETTINGS -> "settings and controls"
}

private fun Why.english(): String = when (this) {
    Why.NOT_REPORTED -> "not reported by the headphones"
    Why.NO_MODES -> "no listening modes on this firmware"
    Why.NO_CANCELLING -> "no noise cancelling"
    Why.NO_WIND_BLOCK -> "no separate wind block"
    Why.NO_IMMERSIVE -> "no immersive audio"
    Why.BATTERY_ONLY -> "Wubwob only reads the battery"
    Why.NO_LINK -> "no control link for this maker"
    Why.TURNED_OFF -> "not available right now"
}
