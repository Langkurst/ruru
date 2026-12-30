package io.github.langkurst.ruru.app

/**
 * The "Report a bug" page: GitHub's bug form, with a few short fields filled in. The full report is far too
 * long for an address, so Ruru puts it on the clipboard and the person pastes it into the form; the address
 * carries only the title, the version, the system, the model and a sentence saying where the report is.
 * Ruru never connects to GitHub itself. Nothing private goes in: the model comes from the protocol,
 * never from the Bluetooth name, and every field passes through [ReportMasking].
 */
object BugReportLink {
    const val BASE = "https://github.com/Langkurst/ruru/issues/new"
    const val TEMPLATE = "bug-report.yml"

    /** Browsers and servers cope with far more, but some chat apps and older stacks cut at 2000. */
    const val MAX_LENGTH = 1800

    /** The systems the form's drop-down offers; any other value would leave the field empty. */
    private val SYSTEMS = setOf("Windows", "macOS", "Linux", "Android", "iPhone")

    /** The address to open for the headset in [state] under [appVersion]; never longer than [MAX_LENGTH]. */
    fun url(state: AppState, appVersion: String, masking: ReportMasking = ReportMasking.forState(state)): String =
        form(state, appVersion, masking, TEMPLATE, "Bug: ", "happened", BODY, "headphones")

    /**
     * The Headphones report form: the title, the version and the system filled in, and the report field left for
     * the person to paste into. The model is not put in the address, because the form's drop-down only takes its own
     * wording; the report holds it.
     */
    fun headphonesReport(state: AppState, appVersion: String, masking: ReportMasking = ReportMasking.forState(state)): String =
        form(state, appVersion, masking, REPORT_TEMPLATE, "Headphones report: ", "report", REPORT_BODY, null)

    private fun form(
        state: AppState, appVersion: String, masking: ReportMasking,
        template: String, titlePrefix: String, bodyField: String, body: String, modelField: String?,
    ): String {
        val summary = SupportSummary.of(state)
        val model = listOfNotNull(summary.maker?.takeIf { summary.model?.startsWith(it, ignoreCase = true) != true }, summary.model).joinToString(" ")
        val shownModel = masking.apply(HeadphoneNaming.shorten(model))
        val fields = linkedMapOf(
            "template" to template,
            "title" to (titlePrefix + shownModel).trim(),
            "version" to appVersion,
            "system" to state.platformName.takeIf { it in SYSTEMS },
            (modelField ?: "") to shownModel.takeIf { it.isNotBlank() && modelField != null },
            bodyField to body,
        )
        var link = build(fields)
        // A very long model name is the only thing that can push it over; drop the fields that are optional.
        for (drop in listOf(modelField ?: "", bodyField)) {
            if (link.length <= MAX_LENGTH) break
            fields.remove(drop)
            link = build(fields)
        }
        return link
    }

    const val REPORT_TEMPLATE = "headphones-report.yml"

    const val REPORT_BODY = "Wubwob's full report is on my clipboard; I will paste it here."

    const val BODY = "Describe what happened here. Wubwob's full report is on my clipboard; I will paste it below."

    private fun build(fields: Map<String, String?>): String =
        BASE + "?" + fields.entries.filter { !it.value.isNullOrEmpty() }.joinToString("&") { it.key + "=" + encode(it.value!!) }

    /** Percent-encoding of the UTF-8 bytes, leaving only the unreserved characters as they are. */
    fun encode(text: String): String {
        val out = StringBuilder()
        for (b in text.encodeToByteArray()) {
            val c = b.toInt() and 0xFF
            val ch = c.toChar()
            if (c < 0x80 && (ch.isLetterOrDigit() || ch == '-' || ch == '_' || ch == '.' || ch == '~')) {
                out.append(ch)
            } else {
                out.append('%').append(HEX[c shr 4]).append(HEX[c and 0xF])
            }
        }
        return out.toString()
    }

    private const val HEX = "0123456789ABCDEF"
}
