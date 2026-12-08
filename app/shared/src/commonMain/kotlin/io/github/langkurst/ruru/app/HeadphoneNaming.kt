package io.github.langkurst.ruru.app

import io.github.langkurst.ruru.core.HeadphoneState
import io.github.langkurst.ruru.vendors.DeviceFamily

/**
 * The one rule for what a headset is called, wherever its name is shown (the header, the sidebar,
 * the "waiting for" and "could not connect" sentences, the support summary):
 *
 *  0. a name the person gave it in Ruru ([HeadphoneNames]), when there is one;
 *  1. the model name the maker's protocol reports, or Ruru's model table maps from the protocol's model id
 *     (given the maker's name in front when it does not carry it: "WH-1000XM5" becomes "Sony WH-1000XM5");
 *  2. the known-name table for Bluetooth names ("LE-WH-1000XM5" is "Sony WH-1000XM5");
 *  3. the Bluetooth name cleaned up: no "LE-" prefix, no address fragment on the end, no owner at the
 *     start ("Chris's QC Ultra" is "QC Ultra"), no doubled spaces, no control characters;
 *  4. "Headphones" when nothing is left (an empty name, or one that was only an address).
 *
 * A name longer than [MAX_SHOWN] characters is cut with an ellipsis; the screens also ellipsise to fit.
 * Nothing here ever returns, or keeps, a Bluetooth address.
 */
object HeadphoneNaming {
    const val FALLBACK = "Headphones"
    const val MAX_SHOWN = 60

    private val spaces = Regex("\\s+")
    /** Control and invisible direction marks; the joiner and variation selector that emoji need are left alone. */
    private val control = Regex("[\u0000-\u001F\u007F-\u009F\u200B\u200E\u200F\u202A-\u202E\u2060\uFEFF]")
    private val lePrefix = Regex("^(?:LE[-_ ])+", RegexOption.IGNORE_CASE)

    /** "AA:BB:CC:DD:EE:FF", "AA-BB-CC-DD-EE-FF" or twelve bare hex digits, alone or in brackets. */
    private val wholeAddress = Regex("^[\\[(]?(?:[0-9A-Fa-f]{2}[:-]){5}[0-9A-Fa-f]{2}[])]?$|^[\\[(]?[0-9A-Fa-f]{12}[])]?$")

    /** An address, or the end of one, hanging off the end of a name: " (AA:BB:CC)", "_1A2B3C", " - 4F:21". It needs a separator in front, so "WF-C500" keeps its model. */
    private val trailingFragment = Regex(
        "(?:[\\s_-]+|[\\s_-]*[\\[(])(?:[0-9A-Fa-f]{2}[:-]){2,5}[0-9A-Fa-f]{2}[])]?$" +
            "|(?:[\\s_]+|[\\s_]*[\\[(])(?=[0-9A-Fa-f]*[A-Fa-f])(?=[0-9A-Fa-f]*\\d)[0-9A-Fa-f]{4,12}[])]?$",
    )

    /** "Chris's " (or the curly apostrophe) at the start: one word, then 's. */
    private val possessive = Regex("^[^\\s'’]+['’]s\\s+", RegexOption.IGNORE_CASE)

    /** The name to show for the headset in [state] (the rule above), given the person's own name for it when there is one. */
    fun display(state: AppState, rename: String? = null, bluetoothName: String? = null): String {
        val h = state.headset
        val raw = bluetoothName ?: h.info?.customName?.takeIf { it.isNotBlank() } ?: h.connection.deviceName ?: (state.phase as? Phase.Connecting)?.name
        return display(h.info?.modelName, raw, makerOf(h, raw), rename)
    }

    fun display(modelName: String?, bluetoothName: String?, family: DeviceFamily? = null, rename: String? = null): String {
        cleanRename(rename)?.let { return shorten(it) }
        modelWithMaker(modelName, family)?.let { return shorten(it) }
        val stripped = base(bluetoothName)
        known(stripped)?.let { return shorten(it) }
        return shorten(clean(bluetoothName).ifEmpty { FALLBACK })
    }

    /** Rule 3 alone: the Bluetooth name cleaned up, or "" when nothing useful is left. */
    fun clean(name: String?): String {
        var s = base(name)
        // An owner at the start only goes when something is left after it.
        possessive.find(s)?.let { m: MatchResult -> if (s.length > m.value.length) s = s.substring(m.value.length) }
        return s.trim()
    }

    /**
     * The short form of an automatic [name] for the sidebar: the maker's own abbreviation where it has one ("QuietComfort" is "QC", as Bose's own product
     * pages write it), no "Headphones" or "Headset" after the model, and no "(1st Gen)" at the end. Only a name that starts with a maker Ruru knows is
     * shortened (a name like "Living room headset" is returned whole), and then only while a maker and a model are left. A later generation keeps its
     * marker so two models never read the same: "Bose QuietComfort Ultra Headphones (1st Gen)" is "Bose QC Ultra", the 2nd Gen is "Bose QC Ultra (2nd Gen)";
     * "Sony WH-1000XM5" stays as it is. Never empty. A name the person gave the headset themselves is not passed through here; it is theirs as typed.
     */
    fun short(name: String): String {
        val trimmed = name.trim()
        if (makers.none { startsWithWord(trimmed, it) }) return trimmed
        // Every bracket is read for a generation and then dropped ("(2nd Gen) (Black)" keeps the 2nd Gen); so is a bare one at the end ("Gen 2", "II").
        var marker = ""
        var text = anyBracket.replace(trimmed) { m ->
            if (marker.isEmpty()) generationIn(m.value)?.let { marker = " ($it)" }
            ""
        }
        text = text.replace(spaces, " ").trim()
        if (marker.isEmpty()) bareGeneration.find(text)?.let { m ->
            generationIn(m.value)?.let { marker = " $it" }
            text = text.substring(0, m.range.first).trim()
        }
        var words = text.split(spaces).filter { it.isNotEmpty() }.map { if (it == "QuietComfort") "QC" else it }
        if (words.size >= 3 && words.last().lowercase() in GENERIC_ENDINGS) words = words.dropLast(1)
        if (words.size < 2) return trimmed
        return words.joinToString(" ") + marker
    }

    /** True when [text] starts with [maker] as a whole word ("Bosephone" does not start with "Bose"). */
    private fun startsWithWord(text: String, maker: String): Boolean =
        text.startsWith(maker, ignoreCase = true) && (text.length == maker.length || !text[maker.length].isLetterOrDigit())

    /** The generation marker inside [text] as it was written ("2nd Gen", "Gen 2", "II"), or null for a first generation or none. */
    private fun generationIn(text: String): String? {
        val m = generationMarker.find(text) ?: return null
        val number = m.groups[1]?.value ?: m.groups[2]?.value
        if (number != null) return if (number == "1") null else m.value
        return m.value.takeIf { it.uppercase() != "I" }
    }

    /** The makers a name may start with to be shortened: the families' own brands, and the names their products are sold under. */
    private val makers = DeviceFamily.entries.mapNotNull { it.brandName() } + listOf("Anker", "Apple", "AirPods", "Beats")

    /** "2nd Gen", "2nd Generation", "Gen 2", "Generation 2" or a roman numeral: the number is group 1 or 2. */
    private val generationMarker = Regex("(\\d+)(?:st|nd|rd|th)\\s+gen(?:eration)?|gen(?:eration)?\\s+(\\d+)|\\b(?:III|II|IV|V)\\b", RegexOption.IGNORE_CASE)

    /** A generation written without a bracket at the very end of the name. */
    private val bareGeneration = Regex("\\s+(?:\\d+(?:st|nd|rd|th)\\s+gen(?:eration)?|gen(?:eration)?\\s+\\d+|III|II|IV)$", RegexOption.IGNORE_CASE)

    private val anyBracket = Regex("\\s*\\([^)]*\\)")
    private val GENERIC_ENDINGS = setOf("headphones", "headset")

    /** A name as it will be shown in a sentence ("... is waiting"): cleaned, with the fallback, and cut when long. */
    fun sentenceName(name: String?): String = display(null, name)

    /** The name with the noise that has no meaning stripped, but the owner still in (the known table matches on this). */
    private fun base(name: String?): String {
        var s = (name ?: "").replace(control, "").replace(spaces, " ").trim()
        if (wholeAddress.matches(s)) return ""
        s = s.replace(lePrefix, "").trim()
        // The address fragment goes first, so "Chris's QC Ultra 1A2B3C" ends as "Chris's QC Ultra".
        var previous: String
        do {
            previous = s
            s = s.replace(trailingFragment, "").trim()
        } while (s != previous && s.isNotEmpty())
        if (wholeAddress.matches(s)) return ""
        return s.replace(spaces, " ")
    }

    /** The table entry for a Bluetooth name (owner stripped), or null. */
    private fun known(stripped: String): String? {
        if (stripped.isEmpty()) return null
        val noOwner = possessive.find(stripped)?.let { stripped.substring(it.value.length) } ?: stripped
        for (candidate in listOf(stripped, noOwner)) {
            KNOWN.firstNotNullOfOrNull { (pattern, name) -> pattern.find(candidate)?.let { name(it) } }?.let { return it }
        }
        return null
    }

    /** The model name from the protocol, with the maker in front when it is not in it already. Null when there is no model name. */
    private fun modelWithMaker(model: String?, family: DeviceFamily?): String? {
        val m = (model ?: "").replace(control, "").replace(spaces, " ").trim()
        if (m.isEmpty()) return null
        val brand = family?.brandName() ?: return m
        return if (m.startsWith(brand, ignoreCase = true)) m else "$brand $m"
    }

    /** What a person typed as a name for the headset: trimmed, one-spaced, at most [MAX_RENAME] characters; null when nothing is left. */
    fun cleanRename(name: String?): String? =
        (name ?: "").replace(control, "").replace(spaces, " ").trim().take(MAX_RENAME).trim().takeIf { it.isNotEmpty() }

    const val MAX_RENAME = 40

    /** At most [MAX_SHOWN] characters, with an ellipsis when cut (never in the middle of an emoji's surrogate pair). */
    fun shorten(name: String): String {
        if (name.length <= MAX_SHOWN) return name
        var end = MAX_SHOWN - 1
        if (end > 0 && name[end - 1].isHighSurrogate()) end--
        return name.substring(0, end).trimEnd() + "…"
    }

    /** The owner named at the start of "Chris's QC Ultra" ("Chris"), unless that word is a maker's name; null when there is none. */
    fun ownerOf(name: String?): String? {
        val owner = possessive.find(base(name))?.value?.substringBefore('\'')?.substringBefore('’')?.takeIf { it.isNotBlank() } ?: return null
        return owner.takeIf { DeviceFamily.forName(it) == DeviceFamily.GENERIC }
    }

    /**
     * Whether a Bluetooth [name] says something about the person (an owner in it, or a name they chose), as against
     * the maker's own or the model's. [models] are the model names the headset reported; a name inside one of them is not private.
     */
    fun isPersonal(name: String?, models: List<String> = emptyList()): Boolean {
        val stripped = base(name)
        if (stripped.isEmpty()) return false
        if (ownerOf(name) != null) return true
        if (models.any { it.isNotBlank() && (it.contains(stripped, ignoreCase = true) || stripped.contains(it, ignoreCase = true)) }) return false
        return known(stripped) == null && DeviceFamily.forName(stripped) == DeviceFamily.GENERIC
    }

    /** Which maker the headset in [h] is, as far as its names say; null when none of them tell.  */
    fun makerOf(h: HeadphoneState, bluetoothName: String? = null): DeviceFamily? {
        val info = h.info
        val names = listOf(bluetoothName, h.connection.deviceName, info?.customName, info?.productName, info?.modelName)
        names.firstNotNullOfOrNull { n -> DeviceFamily.forName(base(n)).takeIf { it != DeviceFamily.GENERIC } }?.let { return it }
        val model = info?.modelName.orEmpty()
        // Bose's BMAP version is a number ("1.2.0"); Skullcandy's Bragi session fills the same field with "BOS ...".
        if (info?.bmapVersion?.firstOrNull()?.isDigit() == true) return DeviceFamily.BOSE
        return when {
            model.contains("QuietComfort", ignoreCase = true) -> DeviceFamily.BOSE
            model.startsWith("AirPods", ignoreCase = true) || model.startsWith("Beats", ignoreCase = true) -> DeviceFamily.APPLE_ADVERT
            model.startsWith("WH-") || model.startsWith("WF-") -> DeviceFamily.SONY
            else -> null
        }
    }

    /** Names the Bluetooth stack gives that people don't recognise, and the name to show instead. */
    private val KNOWN: List<Pair<Regex, (MatchResult) -> String>> = listOf(
        Regex("^(?:Sony\\s+)?((?:WH|WF)-[A-Za-z0-9]+)$", RegexOption.IGNORE_CASE) to { m: MatchResult -> "Sony " + m.groupValues[1].uppercase() },
        Regex("^(?:Sony\\s+)?(MDR-[A-Za-z0-9]+)$", RegexOption.IGNORE_CASE) to { m: MatchResult -> "Sony " + m.groupValues[1].uppercase() },
        Regex("^Bose\\s+(?:QC|QuietComfort)\\s*Ultra\\s+(?:Headphones|HP)(?:\\s*\\(?(1st|2nd)\\s*Gen\\)?)?$", RegexOption.IGNORE_CASE) to { m: MatchResult ->
            "Bose QuietComfort Ultra Headphones" + m.groupValues[1].takeIf { it.isNotEmpty() }?.let { " (${it.lowercase()} Gen)" }.orEmpty()
        },
        Regex("^Bose\\s+(?:QC|QuietComfort)\\s*Ultra\\s+Earbuds(?:\\s*\\(?(1st|2nd)\\s*Gen\\)?)?$", RegexOption.IGNORE_CASE) to { m: MatchResult ->
            "Bose QuietComfort Ultra Earbuds" + m.groupValues[1].takeIf { it.isNotEmpty() }?.let { " (${it.lowercase()} Gen)" }.orEmpty()
        },
        Regex("^Bose\\s+(?:QC|QuietComfort)\\s*(35\\s*II|35|45|SE|Earbuds\\s*II|Earbuds)$", RegexOption.IGNORE_CASE) to { m: MatchResult ->
            "Bose QuietComfort " + m.groupValues[1].replace(Regex("\\s+"), " ").replaceFirstChar { it.uppercase() }
        },
        Regex("^Bose\\s+(?:NC|Noise Cancelling Headphones)\\s*700$", RegexOption.IGNORE_CASE) to { _: MatchResult -> "Bose Noise Cancelling Headphones 700" },
        Regex("^(Beats\\s+(?:Studio\\s*Pro|Solo\\s*[34]|Studio3|Fit\\s*Pro|Solo\\s*Buds))$", RegexOption.IGNORE_CASE) to { m: MatchResult -> m.groupValues[1].replace(Regex("\\s+"), " ") },
        Regex("^(AirPods(?:\\s*(?:Pro|Max))?(?:\\s*\\d)?)$", RegexOption.IGNORE_CASE) to { m: MatchResult -> m.groupValues[1].replace(Regex("\\s+"), " ") },
        Regex("^(?:Sennheiser\\s+)?(MOMENTUM(?:\\s+(?:4|True Wireless\\s*\\d?))?)$", RegexOption.IGNORE_CASE) to { m: MatchResult ->
            "Sennheiser " + m.groupValues[1].lowercase().replaceFirstChar { it.uppercase() }
        },
        Regex("^JBL\\s+(Tour\\s+One\\s+M2|Live\\s+\\w+|Tune\\s+\\w+)$", RegexOption.IGNORE_CASE) to { m: MatchResult -> "JBL " + m.groupValues[1].replace(Regex("\\s+"), " ") },
        Regex("^(?:Anker\\s+)?Soundcore\\s+(.+)$", RegexOption.IGNORE_CASE) to { m: MatchResult -> "Soundcore " + m.groupValues[1].trim() },
    )
}

/** The maker's name as people say it; null for a headset of no known maker. */
fun DeviceFamily.brandName(): String? = when (this) {
    DeviceFamily.BOSE -> "Bose"
    DeviceFamily.BRAGI -> "Skullcandy"
    DeviceFamily.SOUNDCORE -> "Soundcore"
    DeviceFamily.SONY -> "Sony"
    DeviceFamily.SENNHEISER -> "Sennheiser"
    DeviceFamily.JBL -> "JBL"
    DeviceFamily.APPLE_ADVERT -> null // AirPods and Beats are already named by their model
    DeviceFamily.LOGITECH -> "Logitech"
    DeviceFamily.GENERIC -> null
}
