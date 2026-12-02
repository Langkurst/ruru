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

    /**
     * The phone-call profile of a Bluetooth device, which is not the output to equalise music on. Windows names that
     * endpoint "Headset" (the music one is "Headphones") and its hands-free marker may also be in the interface name. A
     * product that is itself called "... Headset" is not hands-free for that: only [deviceName] is looked at for "Headset".
     */
    val isHandsFree: Boolean
        get() = deviceName?.trim()?.startsWith("headset", ignoreCase = true) == true ||
            listOfNotNull(deviceName, interfaceName).any { handsFree.containsMatchIn(it) }

    private companion object {
        val handsFree = Regex("hands[- ]?free", RegexOption.IGNORE_CASE)
    }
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
        return drafts.values.map { RenderOutput(it.id, it.state == ACTIVE, it.device, it.iface, it.apo) }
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
    private val marker = Regex("hands[- ]?free|ag audio", RegexOption.IGNORE_CASE)
    private val generic = setOf("headphones", "headphone", "headset", "stereo", "bluetooth", "wireless", "the", "and", "audio", "device", "speakers", "speaker")

    private fun clean(s: String) = s.replace(marker, " ")
    private fun squash(s: String) = clean(s).lowercase().replace(plain, "")
    private fun words(s: String): Set<String> = clean(s).lowercase().split(plain).filter { it.length >= 2 && it !in generic }.toSet()

    /**
     * Whether [output] is the connected [headphone]. Only the interface name is compared (the Bluetooth or USB name): the
     * generic device name ("Headphones") is the same on every pair, so it says nothing about which one this is. The names
     * match when they are the same once case, spaces and punctuation are ignored, or when one is the other with a maker's
     * name in front ("Bose QC Ultra Headphones" and "QC Ultra Headphones"). "AirPods Pro" is not "AirPods Pro Max", and a
     * name of only generic words ("Headphones") matches nothing.
     */
    fun matches(output: RenderOutput, headphone: String): Boolean {
        val iface = output.interfaceName ?: return false
        val wa = words(iface)
        val wb = words(headphone)
        if (wa.isEmpty() || wb.isEmpty()) return false
        val a = squash(iface)
        val b = squash(headphone)
        if (a == b || wa == wb) return true
        val (short, long) = if (a.length <= b.length) a to b else b to a
        return short.length >= 4 && long.endsWith(short)
    }

    /** The output in use that is the headphones' (the stereo one before the phone-call one), or null when none matches. */
    fun target(outputs: List<RenderOutput>?, headphone: String?): RenderOutput? {
        if (outputs == null || headphone == null) return null
        val matched = outputs.filter { it.active && matches(it, headphone) }
        return matched.firstOrNull { !it.isHandsFree } ?: matched.firstOrNull()
    }

    /**
     * Routed when APO is on the headphones' output; NotRouted when it is not. When the headphones can't be found by name and
     * APO is on some other output nothing can be said (Unknown): that is never taken to mean "set up". When it is on no output
     * in use at all, the answer is NotRouted without a name.
     */
    fun decide(outputs: List<RenderOutput>?, headphone: String?): ApoRoutingResult {
        val active = outputs?.filter { it.active }.orEmpty()
        if (active.isEmpty()) return ApoRoutingResult.Unknown
        val matched = headphone?.let { h -> active.filter { matches(it, h) } }.orEmpty()
        if (matched.isNotEmpty()) {
            val stereo = matched.filter { !it.isHandsFree }.ifEmpty { matched }
            return if (stereo.any { it.hasApo }) ApoRoutingResult.Routed else ApoRoutingResult.NotRouted(stereo.first().label)
        }
        return if (active.any { it.hasApo }) ApoRoutingResult.Unknown else ApoRoutingResult.NotRouted(null)
    }
}

/** Where the list of outputs comes from. Behind an interface so tests never read the real registry. */
fun interface OutputSource {
    /** The outputs, or null when they can't be read (not Windows, or the read failed). */
    fun outputs(): List<RenderOutput>?
}

/**
 * Reads the outputs from the registry, read only and without a child process: Windows' own registry calls through JNA
 * (about a hundredth of a second). If that fails for any reason, `reg query ... /s` is read instead (seconds, so only ever
 * off the lock, in the background).
 */
object RegistryOutputs : OutputSource {
    override fun outputs(): List<RenderOutput>? {
        // A scratch folder stands in for APO (see RegistryApoLocator): the real registry says nothing about it.
        if (System.getenv("RURU_APO_CONFIG_DIR")?.isNotBlank() == true) return null
        if (!System.getProperty("os.name").orEmpty().startsWith("Windows")) return null
        runCatching { JnaRegistry.readOutputs() }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { return it }
        val out = ChildProcess.run(listOf("reg", "query", RenderOutputs.REG_PATH, "/s"), timeoutMs = 20_000) ?: return null
        if (out.exitCode != 0) return null
        return RenderOutputs.parse(out.text).takeIf { it.isNotEmpty() }
    }
}
