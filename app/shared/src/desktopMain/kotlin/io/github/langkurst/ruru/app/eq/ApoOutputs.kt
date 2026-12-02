package io.github.langkurst.ruru.app.eq

/**
 * One Windows playback output as the registry lists it under MMDevices\Audio\Render. [deviceName] is what Windows
 * calls it ("Headphones"), [interfaceName] the hardware or Bluetooth name ("QC Ultra Headphones"), and [hasApo] says
 * whether Equalizer APO's filter is set on it (its CLSID is among the output's FxProperties).
 */
class RenderOutput(
    val id: String,
    val active: Boolean,
    val deviceName: String?,
    val interfaceName: String?,
    val hasApo: Boolean,
) {
    /** How Windows' own lists show it: "Headphones (QC Ultra Headphones)". */
    val label: String?
        get() = when {
            !deviceName.isNullOrBlank() && !interfaceName.isNullOrBlank() -> "$deviceName ($interfaceName)"
            !deviceName.isNullOrBlank() -> deviceName
            else -> interfaceName?.takeIf { it.isNotBlank() }
        }

    /** The phone-call profile of a Bluetooth headset, which is not the output to equalise music on. */
    val isHandsFree: Boolean
        get() = listOfNotNull(deviceName, interfaceName).any { it.contains("hands-free", true) || it.contains("handsfree", true) || it.contains("headset", true) }
}

/**
 * Reads the list of outputs from `reg query ... /s` text. Pure text in, list out: nothing here touches the registry, and
 * nothing is ever written to it (writing Windows' audio keys as an administrator can break the sound).
 */
object RenderOutputs {
    const val APO_CLSID = "{EACD2258-FCAC-4FF4-B36D-419E924A6D79}"
    const val REG_PATH = "HKLM\\SOFTWARE\\Microsoft\\Windows\\CurrentVersion\\MMDevices\\Audio\\Render"
    private const val DEVICE_NAME = "{a45c254e-df1c-4efd-8020-67d146a850e0},2"
    private const val INTERFACE_NAME = "{b3f8fa53-0004-438e-9003-51a46e139bfc},6"
    private const val ACTIVE = 1L
    private const val STATE_MASK = 0xFL

    private val key = Regex(
        """^HKEY_LOCAL_MACHINE\\SOFTWARE\\Microsoft\\Windows\\CurrentVersion\\MMDevices\\Audio\\Render\\(\{[0-9A-Fa-f-]+\})(?:\\(.*))?$""",
        RegexOption.IGNORE_CASE,
    )
    private val value = Regex("""^\s+(\S.*?)\s+(REG_[A-Z_]+)(?:\s+(.*))?$""")

    private class Draft(val id: String) {
        var state = 0L
        var device: String? = null
        var iface: String? = null
        var apo = false
    }

    fun parse(text: String): List<RenderOutput> {
        val drafts = LinkedHashMap<String, Draft>()
        var draft: Draft? = null
        var section = ""
        for (raw in text.lineSequence()) {
            val line = raw.trimEnd()
            if (line.isEmpty()) continue
            val k = key.matchEntire(line)
            if (k != null) {
                draft = drafts.getOrPut(k.groupValues[1].lowercase()) { Draft(k.groupValues[1]) }
                section = k.groupValues[2].substringBefore('\\').lowercase()
                continue
            }
            if (line.startsWith("HKEY_")) {
                draft = null
                continue
            }
            val d = draft ?: continue
            val v = value.matchEntire(line) ?: continue
            val name = v.groupValues[1]
            val data = v.groupValues[3]
            when (section) {
                "" -> if (name.equals("DeviceState", true)) d.state = data.trim().removePrefix("0x").removePrefix("0X").toLongOrNull(16) ?: 0L
                "properties" -> when {
                    name.equals(DEVICE_NAME, true) -> d.device = data.trim().ifEmpty { null }
                    name.equals(INTERFACE_NAME, true) -> d.iface = data.trim().ifEmpty { null }
                }
                "fxproperties" -> if (data.contains(APO_CLSID, ignoreCase = true)) d.apo = true
            }
        }
        return drafts.values.map { RenderOutput(it.id, (it.state and STATE_MASK) == ACTIVE, it.device, it.iface, it.apo) }
    }
}

/** What the registry says about Equalizer APO and the headphones' output. */
sealed interface ApoRoutingResult {
    /** Could not tell (no list, or no output in use): the page says nothing about it. */
    data object Unknown : ApoRoutingResult

    /** APO is on the headphones' output (or, when the headphones can't be matched, on some output in use). */
    data object Routed : ApoRoutingResult

    /** APO is installed but not on the headphones' output; [name] is the output as Windows lists it, null when it can't be told. */
    data class NotRouted(val name: String?) : ApoRoutingResult
}

/** The pure decisions about which output is the headphones' and whether APO is on it. */
object ApoRouting {
    private val plain = Regex("[^\\p{L}\\p{N}]+")
    private val generic = setOf("headphones", "headphone", "headset", "hands", "free", "handsfree", "stereo", "bluetooth", "wireless", "the", "and", "audio", "device", "speakers", "speaker")

    private fun squash(s: String) = s.lowercase().replace(plain, "")
    private fun words(s: String): Set<String> = s.lowercase().split(plain).filter { it.length >= 2 && it !in generic }.toSet()

    /** Whether [output] is the connected [headphone] (compared loosely: case, spaces and punctuation do not matter). */
    fun matches(output: RenderOutput, headphone: String): Boolean {
        val wanted = squash(headphone)
        if (wanted.isEmpty()) return false
        val wantedWords = words(headphone)
        return listOfNotNull(output.interfaceName, output.deviceName, output.label).any { name ->
            val have = squash(name)
            if (have.isEmpty()) return@any false
            if ((have.length >= 4 && wanted.contains(have)) || (wanted.length >= 4 && have.contains(wanted))) return@any true
            val haveWords = words(name)
            val shared = wantedWords.intersect(haveWords).size
            shared > 0 && shared >= (if (wantedWords.size == 1 && haveWords.size == 1) 1 else 2)
        }
    }

    /** The output in use that is the headphones' (the stereo one before the phone-call one), or null when none matches. */
    fun target(outputs: List<RenderOutput>?, headphone: String?): RenderOutput? {
        if (outputs == null || headphone == null) return null
        val matched = outputs.filter { it.active && matches(it, headphone) }
        return matched.firstOrNull { !it.isHandsFree } ?: matched.firstOrNull()
    }

    fun decide(outputs: List<RenderOutput>?, headphone: String?): ApoRoutingResult {
        val active = outputs?.filter { it.active }.orEmpty()
        if (active.isEmpty()) return ApoRoutingResult.Unknown
        val matched = headphone?.let { h -> active.filter { matches(it, h) } }.orEmpty()
        if (matched.isNotEmpty()) {
            val stereo = matched.filter { !it.isHandsFree }.ifEmpty { matched }
            return if (stereo.any { it.hasApo }) ApoRoutingResult.Routed else ApoRoutingResult.NotRouted(stereo.first().label)
        }
        // The headphones can't be found by name: APO on any output in use is as much as can be said.
        return if (active.any { it.hasApo }) ApoRoutingResult.Routed else ApoRoutingResult.NotRouted(null)
    }
}

/** Where the list of outputs comes from. Behind an interface so tests never read the real registry. */
fun interface OutputSource {
    /** The outputs, or null when they can't be read (not Windows, or the read failed). */
    fun outputs(): List<RenderOutput>?
}

/** `reg query` (read only, no administrator rights needed) on the MMDevices key. */
object RegistryOutputs : OutputSource {
    override fun outputs(): List<RenderOutput>? {
        // A scratch folder stands in for APO (see RegistryApoLocator): the real registry says nothing about it.
        if (System.getenv("RURU_APO_CONFIG_DIR")?.isNotBlank() == true) return null
        if (!System.getProperty("os.name").orEmpty().startsWith("Windows")) return null
        val out = ChildProcess.run(listOf("reg", "query", RenderOutputs.REG_PATH, "/s"), timeoutMs = 8_000) ?: return null
        if (out.exitCode != 0) return null
        return RenderOutputs.parse(out.text).takeIf { it.isNotEmpty() }
    }
}
