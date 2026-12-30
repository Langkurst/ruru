package io.github.langkurst.ruru.app

import io.github.langkurst.ruru.link.LogRing

/**
 * Text a user can paste into a bug report: app and headset facts, the support tier, what the headphones
 * report (the Lab, when it was run) and the recent connection log.
 *
 * Every line goes through [ReportMasking]: Bluetooth addresses, serial numbers, the user's name on this
 * computer and the names of paired devices are taken out, and so is a headset name that has its owner in it.
 */
object ConnectionReport {
    /**
     * [lab] is the Lab's list when a scan was run (null when not). [masking] is what to take out; the default knows this
     * system's user names and what [state] says about the headset and its paired devices.
     */
    fun build(
        state: AppState,
        appVersion: String,
        lab: List<String>? = null,
        masking: ReportMasking = ReportMasking.forState(state),
        platformVersion: String = systemVersion(),
    ): String {
        val h = state.headset
        val info = h.info
        val caps = h.capabilities
        val summary = SupportSummary.of(state)
        val text = buildString {
            appendLine("Wubwob $appVersion on ${state.platformName}${if (state.demo) " (demo mode)" else ""}")
            appendLine("System: ${state.platformName} ($platformVersion)")
            appendLine("State: ${state.phase::class.simpleName}")
            appendLine("Maker: ${summary.maker ?: "unknown"}")
            appendLine("Model: ${info?.modelName ?: "unknown"} (product id ${info?.productId?.let { "0x" + it.toString(16).padStart(4, '0') } ?: "unknown"})")
            appendLine("Firmware: ${info?.firmwareVersion ?: "unknown"}, BMAP ${info?.bmapVersion ?: "unknown"}")
            appendLine("Support: ${summary.tier?.name?.lowercase()?.replace('_', ' ') ?: "none yet"}")
            appendLine("Works: ${summary.works.joinToString(", ") { it.name.lowercase().replace('_', ' ') }.ifEmpty { "nothing yet" }}")
            if (summary.missing.isNotEmpty()) {
                appendLine("Not available: ${summary.missing.joinToString(", ") { it.feature?.name?.lowercase()?.replace('_', ' ') ?: it.title.orEmpty() }}")
            }
            appendLine("Modes: ${h.modes.size}, live noise control ${caps.liveNoiseControl}, ANC switch ${caps.ancToggle}, live updates ${h.livePushEnabled}")
            appendLine()
            if (lab == null) {
                appendLine("Lab: not run")
            } else {
                appendLine("Lab (read only), ${lab.size} reads:")
                lab.forEach { appendLine(it) }
            }
            appendLine()
            appendLine("Recent log:")
            LogRing.tail(150).forEach { appendLine(it) }
        }
        return masking.apply(text)
    }
}
