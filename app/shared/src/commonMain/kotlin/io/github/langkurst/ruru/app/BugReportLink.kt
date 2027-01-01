package io.github.langkurst.ruru.app

/**
 * The page "Review and send" opens: GitHub's Headphones report form, with a few short fields filled in. The full report is far too
 * long for an address, so Ruru puts it on the clipboard and the person pastes it into the form; the address
 * carries only the title, the version, the system and a sentence saying where the report is.
 * Ruru never connects to GitHub itself. Nothing private goes in: the model comes from the protocol,
 * never from the Bluetooth name, and every field passes through [ReportMasking].
 */
object BugReportLink {
    const val BASE = "https://github.com/Langkurst/ruru/issues/new"
    const val TEMPLATE = "headphones-report.yml"

    /** Browsers and servers cope with far more, but some chat apps and older stacks cut at 2000. */
    const val MAX_LENGTH = 1800

    /** The systems the form's drop-down offers; any other value would leave the field empty. */
    private val SYSTEMS = setOf("Windows", "macOS", "Linux", "Android", "iPhone")

    /**
     * The address to open for the headset in [state] under [appVersion]; never longer than [MAX_LENGTH]. The title, the version and the
     * system are filled in, and the report field is left for the person to paste into. The model has no field of its own in the address,
     * because the form's drop-down only takes its own wording; the report holds it.
     */
    fun headphonesReport(state: AppState, appVersion: String, masking: ReportMasking = ReportMasking.forState(state)): String {
        val summary = SupportSummary.of(state)
        val model = listOfNotNull(summary.maker?.takeIf { summary.model?.startsWith(it, ignoreCase = true) != true }, summary.model).joinToString(" ")
        val shownModel = masking.apply(HeadphoneNaming.shorten(model))
        val fields = linkedMapOf(
            "template" to TEMPLATE,
            "title" to ("Headphones report: " + shownModel).trim(),
            "version" to appVersion,
            "system" to state.platformName.takeIf { it in SYSTEMS },
            "report" to BODY,
        )
        var link = build(fields)
        // A very long model name is the only thing that can push it over; the field that only says where the report is goes first.
        if (link.length > MAX_LENGTH) {
            fields.remove("report")
            link = build(fields)
        }
        return link
    }

    const val BODY = "Ruru's full report is on my clipboard; I will paste it here."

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
