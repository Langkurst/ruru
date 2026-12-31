package io.github.langkurst.ruru.dsp

import kotlin.io.encoding.Base64
import kotlin.io.encoding.Base64.PaddingOption
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** What an equaliser profile holds: a Pro EQ curve, or the three values of a headphone's own equaliser. */
sealed interface EqProfileCurve {
    /** A preamp and up to [ProEq.MAX_BANDS] bands, the same curve on every system that runs the Pro EQ. */
    data class Parametric(val preampDb: Double, val bands: List<ParametricBand>) : EqProfileCurve

    /** The bass, mid and treble of the headphones' own equaliser, each -10 to 10. */
    data class Device(val bass: Int, val mid: Int, val treble: Int) : EqProfileCurve
}

/**
 * A shareable equaliser profile: what it is called, which Ruru made it, which headphones it was made on, and the curve.
 * It travels as a `.ruru-eq` file ([toFileText]) or as a text code ([toCode]); both read back through [EqProfileCodec.parse].
 */
data class EqProfile(
    val name: String?,
    val appVersion: String?,
    val maker: String?,
    val model: String?,
    val curve: EqProfileCurve,
) {
    /** "Sony WH-1000XM5", or null when the profile says nothing about its headphones. */
    val madeOn: String? get() = madeOnText(maker, model)

    /** The curve as Pro EQ bands: its own, or three bands standing in for the headphones' bass, mid and treble. */
    fun bands(): List<ParametricBand> = when (val c = curve) {
        is EqProfileCurve.Parametric -> c.bands
        is EqProfileCurve.Device -> EqProfiles.deviceBands(c.bass, c.mid, c.treble)
    }

    fun preampDb(): Double = when (val c = curve) {
        is EqProfileCurve.Parametric -> c.preampDb
        is EqProfileCurve.Device -> 0.0
    }

    /** The headphones' own three values: exact for a device profile, estimated from the curve for a Pro EQ one. */
    fun deviceValues(): Triple<Int, Int, Int> = when (val c = curve) {
        is EqProfileCurve.Device -> Triple(c.bass, c.mid, c.treble)
        is EqProfileCurve.Parametric -> EqProfiles.estimateDevice(c.bands)
    }

    fun toJson(): String = EqProfileCodec.encodeJson(this)

    /** The text of a `.ruru-eq` file. */
    fun toFileText(): String = toJson() + "\n"

    /** The same profile as a short line of text to copy and paste. */
    fun toCode(): String = EqProfileCodec.CODE_PREFIX + Base64.UrlSafe.withPadding(PaddingOption.ABSENT).encode(toJson().encodeToByteArray())

    companion object {
        /**
         * "Sony WH-1000XM5": the maker in front unless the model already starts with it. The library's general profiles are filed
         * under maker "Any", model "All headphones": they were made on no headphones in particular, so they have no such line
         * (it read "Any All headphones", and adding one warned that it was made on other headphones).
         */
        fun madeOnText(maker: String?, model: String?): String? {
            val mk = maker?.trim()?.takeIf { it.isNotEmpty() }
            val md = model?.trim()?.takeIf { it.isNotEmpty() }
            return when {
                mk.equals("Any", ignoreCase = true) && md.equals("All headphones", ignoreCase = true) -> null
                mk == null -> md
                md == null -> mk
                md.startsWith(mk, ignoreCase = true) -> md
                else -> "$mk $md"
            }
        }

        /** The sound of [state] as a profile. Disabled bands are kept (switched off); values are rounded to what the writers print. */
        fun fromState(state: ProEqState, preampDb: Double, name: String?, appVersion: String?, maker: String?, model: String?): EqProfile =
            EqProfile(
                name = name?.let { PresetStore.cleanName(it) },
                appVersion = appVersion?.take(EqProfileCodec.MAX_VERSION_LENGTH)?.takeIf { it.isNotBlank() },
                maker = maker?.trim()?.take(EqProfileCodec.MAX_MAKER_LENGTH)?.takeIf { it.isNotEmpty() },
                model = model?.trim()?.take(EqProfileCodec.MAX_MAKER_LENGTH)?.takeIf { it.isNotEmpty() },
                curve = EqProfileCurve.Parametric(
                    preampDb = ProEq.round(ProEq.clampPreamp(preampDb), 10.0) + 0.0,
                    bands = state.activeBands().map { ProEq.quantise(it) },
                ),
            )
    }
}

/** Why a profile was refused. Nothing is applied when the answer is one of these. */
enum class EqProfileError {
    /** Not a Ruru profile at all (no prefix, not JSON, or the wrong kind of JSON). */
    NOT_A_PROFILE,

    /** A profile from a newer Ruru than this one. */
    NEWER_VERSION,

    /** Far more text than any profile needs. */
    TOO_BIG,

    /** More than [ProEq.MAX_BANDS] bands. */
    TOO_MANY_BANDS,

    /** A number outside what the equaliser allows. */
    OUT_OF_RANGE,

    /** The right kind of file with something missing or of the wrong type. */
    DAMAGED,
}

sealed interface EqProfileParse {
    data class Ok(val profile: EqProfile) : EqProfileParse
    data class Refused(val error: EqProfileError) : EqProfileParse
}

/** Writing and strictly reading profiles. Pure common code: the same text means the same curve on every system. */
object EqProfileCodec {
    const val FORMAT = "ruru-eq"
    const val VERSION = 1
    const val FILE_EXTENSION = "ruru-eq"
    const val CODE_PREFIX = "RURU-EQ1:"
    const val MAX_TEXT_LENGTH = 16 * 1024
    const val MAX_VERSION_LENGTH = 24
    const val MAX_MAKER_LENGTH = 60

    private const val CODE_STEM = "RURU-EQ"

    /** Reads a file's text or a code. Never throws. */
    fun parse(text: String): EqProfileParse {
        val t = text.trim().removePrefix("﻿").trim()
        if (t.length > MAX_TEXT_LENGTH) return refused(EqProfileError.TOO_BIG)
        return when {
            t.startsWith(CODE_STEM, ignoreCase = true) -> parseCode(t)
            t.startsWith("{") -> parseJson(t)
            else -> refused(EqProfileError.NOT_A_PROFILE)
        }
    }

    /** Whether [text] looks like a profile (so a caller can try another format, such as an AutoEq file, when it does not). */
    fun looksLikeProfile(text: String): Boolean {
        val t = text.trim().removePrefix("﻿").trim()
        return t.startsWith(CODE_STEM, ignoreCase = true) || t.startsWith("{")
    }

    private fun parseCode(code: String): EqProfileParse {
        val compact = code.filterNot { it.isWhitespace() }
        val colon = compact.indexOf(':')
        if (colon < 0) return refused(EqProfileError.NOT_A_PROFILE)
        val digits = compact.substring(CODE_STEM.length, colon)
        if (digits.isEmpty() || digits.length > 6 || digits.any { it !in '0'..'9' }) return refused(EqProfileError.NOT_A_PROFILE)
        val version = digits.toInt()
        if (version != VERSION) return refused(if (version > VERSION) EqProfileError.NEWER_VERSION else EqProfileError.NOT_A_PROFILE)
        val body = compact.substring(colon + 1)
        if (body.isEmpty() || body.any { !(it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' || it == '-' || it == '_' || it == '=') }) {
            return refused(EqProfileError.DAMAGED)
        }
        val bytes = runCatching { Base64.UrlSafe.withPadding(PaddingOption.PRESENT_OPTIONAL).decode(body) }.getOrNull()
            ?: return refused(EqProfileError.DAMAGED)
        if (bytes.size > MAX_TEXT_LENGTH) return refused(EqProfileError.TOO_BIG)
        val json = runCatching { bytes.decodeToString(throwOnInvalidSequence = true) }.getOrNull() ?: return refused(EqProfileError.DAMAGED)
        return parseJson(json)
    }

    private fun parseJson(json: String): EqProfileParse {
        // Only plain JSON, read the same way as the website and the server (JSON.parse in eqcore.mjs): no control characters
        // inside strings, at most MAX_DEPTH levels, and no bare words or Kotlin/Java-style numbers (0x10, .5, 5., 1_0, 5f).
        if (!plainJsonShape(json)) return refused(EqProfileError.NOT_A_PROFILE)
        val root = runCatching { Json.parseToJsonElement(json) }.getOrNull() as? JsonObject ?: return refused(EqProfileError.NOT_A_PROFILE)
        if (str(root["format"]) != FORMAT) return refused(EqProfileError.NOT_A_PROFILE)
        val version = int(root["version"]) ?: return refused(EqProfileError.DAMAGED)
        if (version > VERSION) return refused(EqProfileError.NEWER_VERSION)
        if (version != VERSION) return refused(EqProfileError.DAMAGED)

        val name = text(root, "name", PresetStore.MAX_NAME_LENGTH) ?: return refused(EqProfileError.OUT_OF_RANGE)
        val app = text(root, "app", MAX_VERSION_LENGTH) ?: return refused(EqProfileError.OUT_OF_RANGE)
        val maker = text(root, "maker", MAX_MAKER_LENGTH) ?: return refused(EqProfileError.OUT_OF_RANGE)
        val model = text(root, "model", MAX_MAKER_LENGTH) ?: return refused(EqProfileError.OUT_OF_RANGE)

        val device = root["device"]
        val bands = root["bands"]
        val curve: EqProfileCurve = when {
            device != null && bands != null -> return refused(EqProfileError.DAMAGED)
            device != null -> {
                val d = device as? JsonObject ?: return refused(EqProfileError.DAMAGED)
                val values = ArrayList<Int>(3)
                for (key in listOf("bass", "mid", "treble")) {
                    val v = number(d[key]) ?: return refused(EqProfileError.DAMAGED)
                    if (v != floor(v) || v < DEVICE_MIN || v > DEVICE_MAX) return refused(EqProfileError.OUT_OF_RANGE)
                    values += v.roundToInt()
                }
                EqProfileCurve.Device(values[0], values[1], values[2])
            }
            bands != null -> {
                val list = bands as? JsonArray ?: return refused(EqProfileError.DAMAGED)
                if (list.size > ProEq.MAX_BANDS) return refused(EqProfileError.TOO_MANY_BANDS)
                val preamp = if (root["preamp"] == null) 0.0 else number(root["preamp"]) ?: return refused(EqProfileError.DAMAGED)
                if (preamp < ProEq.MIN_PREAMP_DB || preamp > ProEq.MAX_PREAMP_DB) return refused(EqProfileError.OUT_OF_RANGE)
                val parsed = ArrayList<ParametricBand>(list.size)
                for (item in list) {
                    val o = item as? JsonObject ?: return refused(EqProfileError.DAMAGED)
                    val type = when (str(o["type"])) {
                        "peak" -> FilterType.PEAK
                        "low_shelf" -> FilterType.LOW_SHELF
                        "high_shelf" -> FilterType.HIGH_SHELF
                        else -> return refused(EqProfileError.DAMAGED)
                    }
                    val f = number(o["freq"]) ?: return refused(EqProfileError.DAMAGED)
                    val g = number(o["gain"]) ?: return refused(EqProfileError.DAMAGED)
                    val q = if (o["q"] == null) ProEq.GRAPHIC_Q else number(o["q"]) ?: return refused(EqProfileError.DAMAGED)
                    val on = if (o["on"] == null) true else bool(o["on"]) ?: return refused(EqProfileError.DAMAGED)
                    if (f < ProEq.MIN_FREQUENCY_HZ || f > ProEq.MAX_FREQUENCY_HZ) return refused(EqProfileError.OUT_OF_RANGE)
                    if (g < ProEq.MIN_GAIN_DB || g > ProEq.MAX_GAIN_DB) return refused(EqProfileError.OUT_OF_RANGE)
                    if (q < ProEq.MIN_Q || q > ProEq.MAX_Q) return refused(EqProfileError.OUT_OF_RANGE)
                    parsed += ParametricBand(frequencyHz = f, gainDb = g, q = q, type = type, enabled = on)
                }
                EqProfileCurve.Parametric(preamp, parsed)
            }
            else -> return refused(EqProfileError.DAMAGED)
        }
        return EqProfileParse.Ok(EqProfile(name.value, app.value, maker.value, model.value, curve))
    }

    internal fun encodeJson(p: EqProfile): String {
        val obj = buildJsonObject {
            put("format", FORMAT)
            put("version", VERSION)
            p.name?.let { put("name", it) }
            p.appVersion?.let { put("app", it) }
            p.maker?.let { put("maker", it) }
            p.model?.let { put("model", it) }
            when (val c = p.curve) {
                is EqProfileCurve.Parametric -> {
                    put("preamp", num(c.preampDb))
                    put(
                        "bands",
                        buildJsonArray {
                            for (b in c.bands) add(
                                buildJsonObject {
                                    put(
                                        "type",
                                        when (b.type) {
                                            FilterType.PEAK -> "peak"
                                            FilterType.LOW_SHELF -> "low_shelf"
                                            FilterType.HIGH_SHELF -> "high_shelf"
                                        },
                                    )
                                    put("freq", num(b.frequencyHz))
                                    put("gain", num(b.gainDb))
                                    put("q", num(b.q))
                                    if (!b.enabled) put("on", false)
                                },
                            )
                        },
                    )
                }
                is EqProfileCurve.Device -> put(
                    "device",
                    buildJsonObject {
                        put("bass", c.bass)
                        put("mid", c.mid)
                        put("treble", c.treble)
                    },
                )
            }
        }
        return obj.toString()
    }

    // ---- helpers

    private const val DEVICE_MIN = -10.0
    private const val DEVICE_MAX = 10.0

    private fun refused(e: EqProfileError): EqProfileParse = EqProfileParse.Refused(e)

    /** A whole number prints without the ".0". */
    private fun num(v: Double): JsonPrimitive = if (v == floor(v) && abs(v) < 1e9) JsonPrimitive(v.toLong()) else JsonPrimitive(v)

    private fun str(e: JsonElement?): String? = (e as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun bool(e: JsonElement?): Boolean? = (e as? JsonPrimitive)?.takeIf { !it.isString && it !is JsonNull }?.content?.let {
        when (it) {
            "true" -> true
            "false" -> false
            else -> null
        }
    }

    private fun int(e: JsonElement?): Int? = number(e)?.takeIf { it == floor(it) && abs(it) < 1e6 }?.toInt()

    /** A JSON number (not a string, not null); null for anything else or a value that is not finite. */
    private fun number(e: JsonElement?): Double? {
        val p = e as? JsonPrimitive ?: return null
        if (p is JsonNull || p.isString || !JSON_NUMBER.matches(p.content)) return null
        return p.content.toDoubleOrNull()?.takeIf { it.isFinite() }
    }

    /** Deepest nesting of arrays and objects a profile may have (it needs 3). The same in eqcore.mjs. */
    const val MAX_DEPTH = 32

    /** The number grammar of RFC 8259, nothing more. */
    private val JSON_NUMBER = Regex("""-?(0|[1-9][0-9]*)(\.[0-9]+)?([eE][+-]?[0-9]+)?""")

    /**
     * What JSON.parse accepts and kotlinx alone would not refuse: no raw control character inside a string, no more than
     * [MAX_DEPTH] levels of nesting, and every bare value (outside strings) true, false, null or a JSON number. kotlinx keeps any
     * bare word as a literal (0x10, .5, 5., 1_0, 5f), even one a later duplicate key replaces. Never throws.
     */
    private fun plainJsonShape(json: String): Boolean {
        var depth = 0
        var inString = false
        var escaped = false
        var token = -1
        fun tokenOk(end: Int): Boolean {
            if (token < 0) return true
            val t = json.substring(token, end)
            token = -1
            return t == "true" || t == "false" || t == "null" || JSON_NUMBER.matches(t)
        }
        for ((i, c) in json.withIndex()) {
            if (inString) {
                when {
                    escaped -> escaped = false
                    c == '\\' -> escaped = true
                    c == '"' -> inString = false
                    c < ' ' -> return false
                }
                continue
            }
            when (c) {
                '"', '[', '{', ']', '}', ',', ':', ' ', '\t', '\n', '\r' -> {
                    if (!tokenOk(i)) return false
                    when (c) {
                        '"' -> inString = true
                        '[', '{' -> if (++depth > MAX_DEPTH) return false
                        ']', '}' -> depth--
                        else -> {}
                    }
                }
                else -> if (token < 0) token = i
            }
        }
        return tokenOk(json.length)
    }

    private class Text(val value: String?)

    /** [Text] (value null when missing or blank) or null when it is the wrong type, has control characters or is longer than [max]. */
    private fun text(o: JsonObject, key: String, max: Int): Text? {
        val e = o[key] ?: return Text(null)
        if (e is JsonNull) return Text(null)
        val t = (str(e) ?: return null).trim()
        if (t.length > max || t.any { it.isISOControl() }) return null
        return Text(t.takeIf { it.isNotEmpty() })
    }
}

/** Turning profiles into Pro EQ states and presets, and the headphones' own three values to and from bands. */
object EqProfiles {
    private const val DEVICE_BASS_HZ = 150.0
    private const val DEVICE_MID_HZ = 1000.0
    private const val DEVICE_TREBLE_HZ = 6000.0

    /** Three bands that stand in for the headphones' own bass, mid and treble (one unit is about one dB). */
    fun deviceBands(bass: Int, mid: Int, treble: Int): List<ParametricBand> = listOf(
        ParametricBand(DEVICE_BASS_HZ, bass.toDouble().coerceIn(-10.0, 10.0), 0.7, FilterType.LOW_SHELF),
        ParametricBand(DEVICE_MID_HZ, mid.toDouble().coerceIn(-10.0, 10.0), 0.7, FilterType.PEAK),
        ParametricBand(DEVICE_TREBLE_HZ, treble.toDouble().coerceIn(-10.0, 10.0), 0.7, FilterType.HIGH_SHELF),
    )

    // Where the fit below listens: evenly spaced in pitch from the lowest bass most headphones play to the top of what most people hear.
    private val fitHz = EqResponse.logSpaced(48, 40.0, 14_000.0)

    /** What each of the three controls does on its own at [fitHz], for every value from -10 to 10. Worked out once, the first time it is needed. */
    private val fitShapes: List<List<DoubleArray>> by lazy {
        (0..2).map { control ->
            (-10..10).map { v ->
                val r = EqResponse(deviceBands(if (control == 0) v else 0, if (control == 1) v else 0, if (control == 2) v else 0))
                DoubleArray(fitHz.size) { r.bandsOnlyDb(fitHz[it]) }
            }
        }
    }

    /**
     * The headphones' own three values that come closest to [bands], whole numbers within -10 to 10: every combination is compared with
     * the curve and the one with the smallest squared difference wins. (Taking the average level over each range came out too weak: a
     * control's own effect fades towards the edge of its range, so +3 of bass read back as +2 or less.)
     */
    fun estimateDevice(bands: List<ParametricBand>): Triple<Int, Int, Int> {
        val r = EqResponse(bands.filter { it.enabled }.map { ProEq.clampBand(it) })
        val target = DoubleArray(fitHz.size) { r.bandsOnlyDb(fitHz[it]) }
        val (low, mid, high) = fitShapes
        var best = Triple(0, 0, 0)
        var least = Double.MAX_VALUE
        for (b in 0..20) for (m in 0..20) for (t in 0..20) {
            var sum = 0.0
            for (i in target.indices) {
                val d = target[i] - low[b][i] - mid[m][i] - high[t][i]
                sum += d * d
            }
            if (sum < least) {
                least = sum
                best = Triple(b - 10, m - 10, t - 10)
            }
        }
        return best
    }

    /** Whether [bands] are exactly the ten graphic sliders (so a profile made with sliders opens on sliders). */
    fun isGraphicLayout(bands: List<ParametricBand>): Boolean =
        bands.size == ProEq.GRAPHIC_BAND_COUNT && bands.withIndex().all { (i, b) ->
            b.enabled && b.type == FilterType.PEAK &&
                abs(b.frequencyHz - ProEq.GRAPHIC_FREQUENCIES_HZ[i]) < 0.05 && abs(b.q - ProEq.GRAPHIC_Q) < 0.005
        }

    /** [current] with the profile's sound in it: on the sliders when the bands are the ten graphic ones, else as a band list. The preset name is cleared. */
    fun applyTo(profile: EqProfile, current: ProEqState): ProEqState {
        val bands = profile.bands()
        val base = current.copy(preampDb = profile.preampDb(), autoPreamp = false, activePresetId = null)
        return if (isGraphicLayout(bands)) {
            base.copy(mode = ProEqMode.GRAPHIC10, graphicGainsDb = bands.map { it.gainDb }, bands = bands)
        } else {
            base.copy(mode = ProEqMode.PARAMETRIC, bands = bands.take(ProEq.MAX_BANDS))
        }.sanitized()
    }
}
