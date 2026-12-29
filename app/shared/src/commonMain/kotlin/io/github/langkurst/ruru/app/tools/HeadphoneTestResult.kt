package io.github.langkurst.ruru.app.tools

import io.github.langkurst.ruru.app.AppState
import io.github.langkurst.ruru.app.Feature
import io.github.langkurst.ruru.app.HeadphoneNaming
import io.github.langkurst.ruru.app.ReportMasking
import io.github.langkurst.ruru.app.SupportSummary
import io.github.langkurst.ruru.app.eq.LibraryClient
import io.github.langkurst.ruru.vendors.DeviceFamily
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/** A setting the second test changes, one at a time. Nothing else is ever changed by the test. */
enum class TestPart(val wire: String) { MODE("mode"), BASS("bass"), VOLUME("volume") }

/** What the person said about one change, or [REFUSED] when the headphones did not take it. */
enum class Heard(val wire: String) { YES("yes"), NO("no"), SKIPPED("skipped"), REFUSED("refused") }

/** One change of the second test: what was changed, what the person heard, and whether it is back as it was. */
data class TestTry(val part: TestPart, val heard: Heard, val back: Boolean)

/**
 * Everything "Test my headphones" found, and everything that is sent when the person presses Send. The screen shows
 * each of these fields first, so a field added here has to be drawn too (HeadphoneTestTest and TestPanelTest check it).
 */
data class TestResult(
    /** One of [TestWire.MAKERS], or null when Ruru doesn't know who made the headphones. */
    val maker: String?,
    /** The model from the headphones' own protocol, never the name a person gave them; null when it is not one. */
    val model: String?,
    val firmware: String,
    /** "windows", "macos", "linux", "android" or "iphone"; null on anything else. */
    val system: String?,
    val app: String,
    /** How many questions Ruru asked, and how many the headphones answered. The answers themselves stay here. */
    val reads: Int,
    val answered: Int,
    val works: List<Feature>,
    val missing: List<Feature>,
    val tries: List<TestTry> = emptyList(),
) {
    /** False when the public list has no row this could count for. */
    val canSend: Boolean get() = maker != null && model != null && system != null
}

/** The list's answer to a result. */
data class TestAnswer(
    /** False when someone on the same connection already sent as many results as a day takes. */
    val counted: Boolean,
    /** True when the model is new to the list and a person looks at the name before it shows. */
    val waiting: Boolean = false,
    val testers: Int = 0,
    val needed: Int = 0,
)

/** The two requests of the test: what is in them, and how the answer is read. No network here. */
object TestWire {
    const val TEST_URL = "${LibraryClient.BASE}/api/test"
    const val REMOVE_URL = "${LibraryClient.BASE}/api/test/remove"
    /** The public list, for the browser. */
    const val LIST_PAGE = "${LibraryClient.BASE}/headphones/"
    const val MAX_BYTES = 64 * 1024

    /** The makers the public list has a heading for. */
    val MAKERS = setOf("Bose", "Sony", "Sennheiser", "Soundcore", "JBL", "Skullcandy", "Logitech", "Apple", "Beats")

    private val modelLike = Regex("^[A-Za-z0-9][A-Za-z0-9 .,+()/&-]{1,59}$")
    private val firmwareLike = Regex("^\\d[0-9A-Za-z.+_-]{0,23}$")
    private val buildCode = Regex("\\+g[0-9a-f]{7,10}$", RegexOption.IGNORE_CASE)
    private val addressOrSerial = Regex("[0-9a-f]{12}|\\d{7}|([0-9a-f]{2}[-._]){5}[0-9a-f]{2}", RegexOption.IGNORE_CASE)
    private val versionLike = Regex("^\\d{1,3}\\.\\d{1,3}(\\.\\d{1,3})?")
    private val spaces = Regex("\\s+")
    private val answeredLine = Regex(": \\d+ bytes")
    private val silent = listOf("no answer", "not listed", "not reported", "off or out of range")

    /** The version as the headphones gave it, or nothing when it could be a Bluetooth address or a serial number. The server checks the same way. */
    fun firmwareOf(text: String?): String =
        text?.trim()?.takeIf { firmwareLike.matches(it) && !addressOrSerial.containsMatchIn(it.replace(buildCode, "")) }.orEmpty()

    /** What a look at the headphones in [state] found, given the [lines] of the read-only scan (none when there is nothing to scan). */
    fun resultOf(state: AppState, lines: List<String>, appVersion: String, masking: () -> ReportMasking = { ReportMasking.forState(state) }): TestResult {
        val summary = SupportSummary.of(state)
        val family = HeadphoneNaming.makerOf(state.headset)
        val works = summary.works.distinct()
        val reads = lines.take(MAX_READS)
        return TestResult(
            maker = makerOf(summary),
            model = modelOf(summary, masking),
            firmware = firmwareOf(state.headset.info?.firmwareVersion),
            system = when (state.platformName) {
                "Windows" -> "windows"
                "macOS" -> "macos"
                "Linux" -> "linux"
                "Android" -> "android"
                "iPhone" -> "iphone"
                else -> null
            },
            app = versionLike.find(appVersion)?.value ?: "0.0",
            reads = reads.size,
            answered = reads.count { answered(it, family) },
            works = works,
            missing = summary.missing.mapNotNull { it.feature }.distinct() - works.toSet(),
        )
    }

    /** Whether the headphones answered this line of the scan. Logitech's list is written in words, everyone else's in bytes. */
    internal fun answered(line: String, family: DeviceFamily?): Boolean =
        if (family == DeviceFamily.LOGITECH) silent.none { it in line } else answeredLine.containsMatchIn(line)

    /** Beats use Apple's battery adverts, so Ruru files them under Apple; the public list keeps them apart. */
    internal fun makerOf(summary: SupportSummary): String? {
        val model = summary.model.orEmpty()
        val beats = summary.maker == "Apple" && (model.startsWith("Beats", ignoreCase = true) || model.startsWith("Powerbeats", ignoreCase = true))
        return if (beats) "Beats" else summary.maker?.takeIf { it in MAKERS }
    }

    /**
     * The model name, or null when it may not be one. Every maker's name comes from its own protocol or from Ruru's table, except
     * JBL headphones Ruru has no table entry for: those only tell it their Bluetooth name, which a person can change. That one is
     * cleaned of private words first, and counts only while it still starts with JBL.
     */
    internal fun modelOf(summary: SupportSummary, masking: () -> ReportMasking): String? {
        val told = summary.model?.replace(spaces, " ")?.trim() ?: return null
        val name = if (summary.maker == "JBL") masking().apply(HeadphoneNaming.clean(told)).takeIf { it.startsWith("JBL ", ignoreCase = true) } else told
        return name?.takeIf { modelLike.matches(it) }
    }

    /** The whole request, or null when [result] can't be sent. */
    fun body(install: String, result: TestResult): String? {
        if (!result.canSend) return null
        return buildJsonObject {
            put("v", 1)
            put("install", install)
            put("maker", result.maker)
            put("model", result.model)
            put("firmware", result.firmware)
            put("system", result.system)
            put("app", result.app)
            put("reads", result.reads)
            put("answered", result.answered)
            putJsonArray("works") { result.works.forEach { add(it.name.lowercase()) } }
            putJsonArray("missing") { result.missing.forEach { add(it.name.lowercase()) } }
            putJsonArray("tries") {
                result.tries.forEach {
                    addJsonObject {
                        put("what", it.part.wire)
                        put("heard", it.heard.wire)
                        put("back", it.back)
                    }
                }
            }
        }.toString()
    }

    fun removeBody(install: String, maker: String, model: String): String = buildJsonObject {
        put("install", install)
        put("maker", maker)
        put("model", model)
    }.toString()

    /** The answer to a result, or null when it can't be read. */
    fun parseAnswer(text: String): TestAnswer? {
        val root = runCatching { Json.parseToJsonElement(text) }.getOrNull() as? JsonObject ?: return null
        if (!root.flag("ok")) return null
        if (!root.flag("counted")) return TestAnswer(counted = false)
        if (root.flag("waiting")) return TestAnswer(counted = true, waiting = true)
        val testers = root.number("testers") ?: return null
        val needed = root.number("needed") ?: return null
        return TestAnswer(counted = true, testers = testers, needed = needed)
    }

    private fun JsonObject.flag(key: String): Boolean = (get(key) as? JsonPrimitive)?.let { !it.isString && it.content == "true" } ?: false
    private fun JsonObject.number(key: String): Int? = (get(key) as? JsonPrimitive)?.takeIf { !it.isString }?.content?.toIntOrNull()?.takeIf { it in 0..1_000_000 }

    /** The list takes no more than this, and no headphones are asked as much. */
    private const val MAX_READS = 300
}
