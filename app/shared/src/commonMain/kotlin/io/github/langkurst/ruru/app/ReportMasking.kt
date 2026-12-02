package io.github.langkurst.ruru.app

/** Facts about the system the report names, from each platform. */
internal expect fun systemUserNames(): List<String>

/** The system and its version for the report ("Windows 11 10.0.26300", "Android 15"). */
internal expect fun systemVersion(): String

/**
 * Takes what must not leave the person's device out of report text: Bluetooth addresses (with colons, with
 * dashes or bare), serial numbers, the user's name on this computer and in file paths, and the names of paired
 * devices and of a headset the person named after themselves. Each [secrets] entry is a word or phrase that is
 * replaced wherever it stands alone, whatever its case.
 *
 * It is the one place every report goes through, so a new kind of private text is added here once.
 */
class ReportMasking(
    /** Words or phrases to remove, each with what to put in its place. */
    private val secrets: List<Pair<String, String>> = emptyList(),
) {
    fun apply(text: String): String {
        var out = text
        // Longest first, so "Chris's iPhone" goes before "Chris".
        for ((secret, instead) in secrets.sortedByDescending { it.first.length }) {
            if (secret.length < MIN_SECRET) continue
            val word = Regex("(^|[^\\p{L}\\p{N}])" + Regex.escape(secret) + "(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE)
            out = word.replace(out) { it.groupValues[1] + instead }
        }
        out = SERIAL_LABEL.replace(out) { it.groupValues[1] + ": [serial removed]" }
        out = USER_PATH.replace(out) { it.groupValues[1] + "[user]" }
        out = HOME_PATH.replace(out) { it.groupValues[1] + it.groupValues[2] + "[user]" }
        out = ADDRESS.replace(out, ADDRESS_MASK)
        out = BARE_ADDRESS.replace(out) { it.groupValues[1] + ADDRESS_MASK }
        return out
    }

    companion object {
        const val ADDRESS_MASK = "xx:xx:xx:xx:xx:xx"

        /** A word shorter than this is not masked: it would blank ordinary text, and no name is that short. */
        private const val MIN_SECRET = 2

        private val ADDRESS = Regex("(?i)\\b[0-9a-f]{2}([:-][0-9a-f]{2}){5}\\b")

        /** Twelve hex digits in a row, with at least one letter and one digit (so a long number is left alone). */
        private val BARE_ADDRESS = Regex("(?i)(^|[^0-9a-z])(?=[0-9a-f]*[a-f])(?=[0-9a-f]*\\d)[0-9a-f]{12}(?![0-9a-z])")

        /** "serial: X", "Serial number = X", "S/N: X". */
        private val SERIAL_LABEL = Regex("(?i)\\b(serial(?:\\s*(?:number|no\\.?|#))?|s/n)\\s*[:=]\\s*[^\\s,;]+")

        /** `C:\Users\Name` and `C:/Users/Name`. */
        private val USER_PATH = Regex("(?i)([A-Z]:[\\\\/]+Users[\\\\/]+)[^\\\\/\\s\"']+")

        /** `/Users/name` and `/home/name`. */
        private val HOME_PATH = Regex("(^|[^A-Za-z0-9])(/(?:Users|home)/)[^/\\s\"']+")

        /**
         * The masking for [state] on this system: its serial number, the paired devices' names, a headset name that
         * is the person's own, and this system's user names. [extra] adds more (tests use it).
         */
        fun forState(state: AppState, extra: List<String> = emptyList()): ReportMasking {
            val h = state.headset
            val info = h.info
            val list = ArrayList<Pair<String, String>>()
            info?.serialNumber?.takeIf { it.isNotBlank() }?.let { list += it to "[serial removed]" }
            h.pairedDevices.forEach { d -> d.name?.takeIf { it.isNotBlank() }?.let { list += it to "[paired device]" } }
            val model = listOfNotNull(info?.modelName, info?.productName)
            for (name in listOfNotNull(info?.customName, h.connection.deviceName, (state.phase as? Phase.Connecting)?.name, (state.phase as? Phase.Failed)?.name)) {
                // A name with an owner in it ("Chris's QC Ultra"), or one the person chose ("Kitchen"), is private,
                // and so is the owner's name wherever it appears.
                if (!HeadphoneNaming.isPersonal(name, model)) continue
                HeadphoneNaming.ownerOf(name)?.let { list += it to "[owner]" }
                list += name to "[headphones]"
            }
            (systemUserNames() + extra).filter { it.isNotBlank() }.forEach { list += it to "[user]" }
            return ReportMasking(list)
        }
    }
}
