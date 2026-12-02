package io.github.langkurst.ruru.dsp

import java.io.File
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.test.fail
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonPrimitive

/**
 * Fuzzing every way a profile is read in the apps: [EqProfileCodec.parse] (files, codes, links, drops, the library), the AutoEq reader,
 * [EqLinks] and then [EqSafety]. 10,000 seeded mutations of valid files and codes plus hand-made hostile ones (library/THREATS.md).
 * For every input: nothing but the expected refusal is thrown, each step takes under 100 ms, a read profile is within the equaliser's
 * limits, and what [EqSafety] hands on peaks at most 0 dB on an independent, denser check. With RURU_FUZZ_CORPUS set (written by
 * library/tests/fuzz.test.mjs) the same inputs are compared with the website and server reader and the differences printed.
 */
class EqProfileFuzzTest {
    private val n = System.getenv("RURU_FUZZ")?.toIntOrNull() ?: 10_000
    private val slowMs = 100.0

    private val bases: List<EqProfile> = listOf(
        EqProfile("Warm", "0.3.4", "Sony", "WH-1000XM5", EqProfileCurve.Parametric(-6.0, listOf(
            ParametricBand(105.0, 5.0, 0.7, FilterType.LOW_SHELF), ParametricBand(1000.0, -2.0), ParametricBand(3000.0, 3.0, 2.0),
            ParametricBand(10000.0, 2.0, 0.7, FilterType.HIGH_SHELF),
        ))),
        EqProfile(null, null, null, null, EqProfileCurve.Parametric(-12.0, List(20) { i -> ParametricBand(20 * 1.4.pow(i), ((i * 7) % 25 - 12).toDouble(), 0.1 + i % 10) })),
        EqProfile("Flat", null, "Bose", "QC Ultra", EqProfileCurve.Device(3, -2, 10)),
        EqProfile("Graphic", "1", null, null, EqProfileCurve.Parametric(-12.0, ProEq.GRAPHIC_FREQUENCIES_HZ.map { ParametricBand(it, 12.0) })),
    )

    private val numbers = listOf(
        "NaN", "Infinity", "-Infinity", "-0", "0", "1e309", "-1e309", "1e-400", "0x10", "0x1p3", "1" + "9".repeat(400), "12.0000001", "-12.0000001",
        "12", "-12", "20000.0001", "19.9999", "0.0999", "10.00001", "-30.0001", "1e2", ".5", "5.", "+5", "05", "5f", "5d", "1_0", "true", "null", "\"12\"", "[]", "{}",
    )
    private val strings = listOf("\"\\u0000\"", "\"\\u202eevil\"", "\"\\ud800\"", "\"" + "x".repeat(41) + "\"", "\"" + "x".repeat(61) + "\"", "\"\\n\"", "\"\u00a0 \u00a0\"", "\"<script>\"")
    private val keys = listOf("format", "version", "name", "app", "maker", "model", "preamp", "bands", "device", "type", "freq", "gain", "q", "on", "bass", "mid", "treble")
    private val numberRe = Regex("""-?\d+(\.\d+)?([eE][+-]?\d+)?""")
    private val stringRe = Regex(""""(?:[^"\\]|\\.)*"""")
    private val bandRe = Regex("""\{"type"[^}]*\}""")

    private fun mutate(text: String, r: Random): String {
        fun at() = r.nextInt(text.length + 1)
        return when (r.nextInt(12)) {
            0 -> { val i = at(); text.substring(0, i) + text.substring(minOf(text.length, i + 1 + r.nextInt(4))) }
            1 -> { val i = at(); text.substring(0, i) + r.nextInt(128).toChar() + text.substring(i) }
            2 -> { val i = at(); text.substring(0, i) + r.nextInt(0x10000).toChar() + text.substring(i) }
            3 -> numberRe.findAll(text).toList().takeIf { it.isNotEmpty() }?.random(r)?.let { text.replaceRange(it.range, numbers.random(r)) } ?: text
            4 -> stringRe.findAll(text).toList().takeIf { it.isNotEmpty() }?.random(r)?.let { text.replaceRange(it.range, strings.random(r)) } ?: text
            5 -> { val i = text.indexOf('{', r.nextInt(text.length.coerceAtLeast(1))); if (i < 0) text else text.substring(0, i + 1) + "\"${keys.random(r)}\":${(numbers + strings).random(r)}," + text.substring(i + 1) }
            6 -> bandRe.findAll(text).toList().takeIf { it.isNotEmpty() }?.random(r)?.let { m -> text.replaceRange(m.range, List(1 + r.nextInt(25)) { m.value }.joinToString(",")) } ?: text
            7 -> { val d = 1 + r.nextInt(6000); text.replace("\"bands\":", "\"x\":${"[".repeat(d)}${"]".repeat(d)},\"bands\":") }
            8 -> { val a = at(); val b = at(); val (lo, hi) = if (a < b) a to b else b to a; text.substring(0, hi) + text.substring(lo, hi) + text.substring(hi) }
            9 -> text.replaceFirst(Regex("\"(peak|low_shelf|high_shelf)\""), listOf("\"PEAK\"", "\"notch\"", "null", "1").random(r))
            10 -> text.replaceFirst(Regex("\"gain\":"), listOf("\"gain\":\"5\",\"gain\":", "\"gain\":-0,\"gain\":", "\"on\":1,\"gain\":").random(r))
            else -> " \uFEFF" + text + listOf("", "\n", ",", "]", "}").random(r)
        }
    }

    private fun asCode(json: String, r: Random): String {
        val b64 = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(json.toByteArray())
        return listOf("RURU-EQ1:$b64", "ruru-eq1:$b64", "RURU-EQ1:$b64==", "RURU-EQ1:" + b64.chunked(7).joinToString("\n "), "RURU-EQ01:$b64", "RURU-EQ2:$b64", "RURU-EQ1:${b64.dropLast(1)}", "RURU-EQ1:$b64").random(r)
    }

    // ---- an independent response check (written here from the RBJ cookbook), over a denser grid than EqSafety's
    private fun magDb(b: ParametricBand, f: Double): Double {
        val a = 10.0.pow(b.gainDb / 40); val w0 = 2 * PI * b.frequencyHz / 48000; val al = sin(w0) / (2 * b.q); val cw = cos(w0); val sa = 2 * sqrt(a) * al
        val c = when (b.type) {
            FilterType.PEAK -> doubleArrayOf(1 + al * a, -2 * cw, 1 - al * a, 1 + al / a, -2 * cw, 1 - al / a)
            FilterType.LOW_SHELF -> doubleArrayOf(a * ((a + 1) - (a - 1) * cw + sa), 2 * a * ((a - 1) - (a + 1) * cw), a * ((a + 1) - (a - 1) * cw - sa), (a + 1) + (a - 1) * cw + sa, -2 * ((a - 1) + (a + 1) * cw), (a + 1) + (a - 1) * cw - sa)
            FilterType.HIGH_SHELF -> doubleArrayOf(a * ((a + 1) + (a - 1) * cw + sa), -2 * a * ((a - 1) + (a + 1) * cw), a * ((a + 1) + (a - 1) * cw - sa), (a + 1) - (a - 1) * cw + sa, 2 * ((a - 1) - (a + 1) * cw), (a + 1) - (a - 1) * cw - sa)
        }
        val w = 2 * PI * f / 48000
        val nr = c[0] + c[1] * cos(w) + c[2] * cos(2 * w); val ni = -(c[1] * sin(w) + c[2] * sin(2 * w))
        val dr = c[3] + c[4] * cos(w) + c[5] * cos(2 * w); val di = -(c[4] * sin(w) + c[5] * sin(2 * w))
        return 10 * log10((nr * nr + ni * ni) / (dr * dr + di * di))
    }

    private fun densePeak(bands: List<ParametricBand>, preamp: Double): Double {
        val on = bands.filter { it.enabled }
        if (on.isEmpty()) return preamp
        val fs = (0 until 8192).map { 20.0 * 1000.0.pow(it / 8191.0) } + on.flatMap { b -> listOf(-0.002, -0.001, 0.0, 0.001, 0.002).map { (b.frequencyHz * (1 + it)).coerceIn(20.0, 20000.0) } }
        return fs.maxOf { f -> on.sumOf { magDb(it, f) } } + preamp
    }

    private class Stats { var read = 0; var adjusted = 0; var scaled = 0; var slowest = 0.0; var slowestSafety = 0.0; var worstPeak = Double.NEGATIVE_INFINITY; val refused = HashMap<EqProfileError, Int>() }

    private inline fun <T> timed(stats: Stats, what: String, input: String, block: () -> T): T {
        val t = System.nanoTime()
        val v = try { block() } catch (e: Throwable) { fail("$what threw $e on ${input.take(160)}") }
        val ms = (System.nanoTime() - t) / 1e6
        if (what == "EqSafety") stats.slowestSafety = max(stats.slowestSafety, ms) else stats.slowest = max(stats.slowest, ms)
        // Reading and link checks: under 100 ms. EqSafety: no hang (1 s); its 100 ms target is the separate test below.
        assertTrue(ms < if (what == "EqSafety") 1000.0 else slowMs, "$what took $ms ms on ${input.take(160)}")
        return v
    }

    private fun checkProfile(p: EqProfile, input: String) {
        for ((v, maxLen) in listOf(p.name to PresetStore.MAX_NAME_LENGTH, p.appVersion to 24, p.maker to 60, p.model to 60)) {
            if (v != null) assertTrue(v.length <= maxLen && v.none { it.isISOControl() } && v.isNotBlank(), "text ${v.take(80)} from ${input.take(160)}")
        }
        when (val c = p.curve) {
            is EqProfileCurve.Device -> listOf(c.bass, c.mid, c.treble).forEach { assertTrue(it in -10..10, "device $it from ${input.take(160)}") }
            is EqProfileCurve.Parametric -> {
                assertTrue(c.preampDb.isFinite() && c.preampDb in -30.0..0.0 && c.bands.size <= 20, "preamp/bands from ${input.take(160)}")
                c.bands.forEach { b -> assertTrue(b.frequencyHz in 20.0..20000.0 && b.gainDb in -12.0..12.0 && b.q in 0.1..10.0, "band $b from ${input.take(160)}") }
            }
        }
    }

    private fun checkSafe(s: SafeEq, input: String, stats: Stats) {
        assertTrue(!s.refused, "EqSafety refused ${input.take(160)}")
        assertTrue(s.bands.size <= ProEq.MAX_BANDS, "bands ${s.bands.size}")
        assertTrue(s.preampDb.isFinite() && s.preampDb in ProEq.MIN_PREAMP_DB..0.0, "preamp ${s.preampDb} from ${input.take(160)}")
        s.bands.forEach { b -> assertTrue(b.gainDb.isFinite() && b.gainDb in -12.0..12.0 && b.frequencyHz in 20.0..20000.0 && b.q in 0.1..10.0, "band $b from ${input.take(160)}") }
        assertTrue(s.peakDb <= EqSafety.MAX_PEAK_DB + EqSafety.TOLERANCE_DB, "EqSafety says ${s.peakDb} dB for ${input.take(160)}")
        val peak = densePeak(s.bands, s.preampDb)
        stats.worstPeak = max(stats.worstPeak, peak)
        assertTrue(peak <= 0.05, "EqSafety passed a curve that peaks at $peak dB on a denser grid: ${input.take(160)}")
        if (s.adjusted) stats.adjusted++
        if (s.gainsLimited) stats.scaled++
    }

    private fun one(input: String, stats: Stats) {
        when (val r = timed(stats, "parse", input) { EqProfileCodec.parse(input) }) {
            is EqProfileParse.Refused -> stats.refused[r.error] = (stats.refused[r.error] ?: 0) + 1
            is EqProfileParse.Ok -> {
                stats.read++
                checkProfile(r.profile, input)
                checkSafe(timed(stats, "EqSafety", input) { EqSafety.check(r.profile) }, input, stats)
            }
        }
        // The same text as a link and as shared text must never throw either.
        timed(stats, "links", input) { EqLinks.parseImportLink("ruru://eq/import?code=$input"); EqLinks.extractCode(input) }
    }

    @Test
    fun `fuzz - mutated files, codes and hostile inputs never crash, hang or reach the equaliser unsafe`() {
        val r = Random(20261202)
        val stats = Stats()
        val hostile = listOf(
            "", " ", "{", "[]", "null", "RURU-EQ1:", "RURU-EQ:", "RURU-EQ1:====", "RURU-EQ1:A", "x".repeat(16 * 1024 + 1), "{" + " ".repeat(16 * 1024) + "}",
            "RURU-EQ1:" + "A".repeat(21_900),
            """{"format":"ruru-eq","version":1,"bands":${"[".repeat(8000)}${"]".repeat(8000)}}""",
            """{"format":"ruru-eq","version":1,"preamp":-30,"bands":[${List(20) { """{"type":"peak","freq":1000,"gain":12,"q":10}""" }.joinToString(",")}]}""",
            """{"format":"ruru-eq","version":1,"preamp":0,"bands":[${List(20) { """{"type":"low_shelf","freq":20000,"gain":12,"q":0.1}""" }.joinToString(",")}]}""",
            """{"format":"ruru-eq","version":1,"preamp":0x0,"bands":[{"type":"peak","freq":0x1p10,"gain":12f,"q":1d}]}""",
            """{"format":"ruru-eq","version":1,"preamp":0,"bands":[{"type":"peak","freq":1000,"gain":-12,"gain":12,"q":1}]}""",
            """{"format":"ruru-eq","version":1,"preamp":-1.1,"bands":[{"type":"peak","freq":1234.5,"gain":1.2,"q":10}]}""",
            """{format:"ruru-eq",version:1,device:{bass:1,mid:1,treble:1}}""",
            """{"format":"ruru-eq","version":1,"device":{"bass":10.000000000000001,"mid":-0,"treble":1e1}}""",
        )
        hostile.forEach { one(it, stats) }
        repeat(n) { i ->
            var text = bases[i % bases.size].toJson()
            repeat(1 + r.nextInt(4)) { text = mutate(text, r) }
            one(if (r.nextBoolean()) text else asCode(text, r), stats)
        }
        // Valid in shape, random in value: EqSafety decides each.
        repeat(2000) {
            val bands = List(1 + r.nextInt(25)) {
                ParametricBand(20 + r.nextDouble() * 19980, r.nextDouble() * 40 - 20, 0.1 + r.nextDouble() * 9.9, FilterType.entries.random(r), r.nextDouble() < 0.9)
            }
            val p = EqProfile(null, null, null, null, EqProfileCurve.Parametric(-r.nextDouble() * 30, bands))
            checkSafe(timed(stats, "EqSafety", "random") { EqSafety.check(p) }, "random $bands", stats)
        }
        // AutoEq text files (dropped or opened .txt): any text, never more than ParseException.
        repeat(2000) {
            val lines = List(1 + r.nextInt(30)) {
                listOf("Preamp: ${numbers.random(r)} dB", "Filter ${r.nextInt(99)}: ON ${listOf("PK", "LSC", "HSC", "LS", "PEQ").random(r)} Fc ${numbers.random(r)} Hz Gain ${numbers.random(r)} dB Q ${numbers.random(r)}",
                    "Filter 1: ON PK Fc ${r.nextInt(30000) - 100} Hz Gain ${r.nextInt(400) - 200}.${r.nextInt(10)} dB Q ${r.nextInt(50)}", "garbage \u202e").random(r)
            }.joinToString("\n")
            val preset = try { AutoEqParser.parse(lines, "x", "x") } catch (_: AutoEqParser.ParseException) { null }
            if (preset != null) checkSafe(EqSafety.check(EqProfile("x", null, null, null, EqProfileCurve.Parametric(preset.preampDb, preset.bands))), lines, stats)
        }
        println("kotlin fuzz: ${hostile.size + n + 4000} inputs, ${stats.read} read, ${stats.adjusted} adjusted by EqSafety, worst peak after EqSafety ${"%.3f".format(stats.worstPeak)} dB, slowest read ${"%.1f".format(stats.slowest)} ms, slowest EqSafety ${"%.1f".format(stats.slowestSafety)} ms, refusals ${stats.refused}; gains limited or scaled ${stats.scaled}")
    }

    /**
     * Finding P1 (library/THREATS.md): the loudest legal curves kept the UI thread busy in EqSafety for up to 178 ms (40 easing
     * steps, each a 4,096-point sweep). Now a fixed 1,024-point grid and at most 18 sweeps: a few milliseconds. Warm, best of 5.
     */
    @Test
    fun `EqSafety worst case - the loudest legal curves take a few milliseconds`() {
        val worst = listOf(
            EqProfile(null, null, null, null, EqProfileCurve.Parametric(0.0, List(20) { ParametricBand(1000.0, 12.0, 10.0) })),
            EqProfile(null, null, null, null, EqProfileCurve.Parametric(-30.0, List(20) { ParametricBand(1000.0, -12.0, 10.0, FilterType.LOW_SHELF) })),
        )
        repeat(20) { worst.forEach { EqSafety.check(it) } }
        for (w in worst) {
            val best = (1..5).minOf { val t = System.nanoTime(); EqSafety.check(w); (System.nanoTime() - t) / 1e6 }
            val s = EqSafety.check(w)
            println("EqSafety worst case: ${"%.1f".format(best)} ms warm, preamp ${s.preampDb}, peak ${s.peakDb}")
            assertTrue(s.peakDb <= EqSafety.MAX_PEAK_DB + EqSafety.TOLERANCE_DB && densePeak(s.bands, s.preampDb) <= 0.05)
            assertTrue(best < 30.0, "EqSafety took $best ms")
        }
    }

    /**
     * FINDING A1 (library/THREATS.md), fixed: a valid .ruru-eq file of resonant low shelves (each in range: -12 dB, Q 10) used to
     * pass EqSafety at +320 dB, because it eased only positive gains and stopped at the -30 dB preamp. Now every gain is scaled
     * towards 0 until the true peak fits.
     */
    @Test
    fun `FINDING A1 - resonant negative shelves are brought under 0 dB`() {
        val file = """{"format":"ruru-eq","version":1,"name":"Loud","preamp":-30,"bands":[${List(20) { """{"type":"low_shelf","freq":1000,"gain":-12,"q":10}""" }.joinToString(",")}]}"""
        val p = (EqProfileCodec.parse(file) as EqProfileParse.Ok).profile
        val s = EqSafety.check(p)
        println("A1: EqSafety preamp ${s.preampDb} dB, its own peak ${s.peakDb} dB, independent peak ${densePeak(s.bands, s.preampDb)} dB")
        assertTrue(!s.refused && s.gainsLimited && s.peakDb <= 0.05 && densePeak(s.bands, s.preampDb) <= 0.05)
    }

    /**
     * Website/server reader (JS) against the app reader (Kotlin) on the very same inputs: both must read the same inputs, and
     * read them to the same profile (finding D1). Skipped without a corpus (RURU_FUZZ_CORPUS, written by fuzz.test.mjs).
     */
    @Test
    fun `differential - the app reads what the website reads`() {
        val path = System.getenv("RURU_FUZZ_CORPUS")?.takeIf { it.isNotBlank() } ?: return
        var same = 0
        val onlyKotlin = ArrayList<String>()
        val onlyJs = ArrayList<String>()
        val different = ArrayList<String>()
        File(path).forEachLine { line ->
            if (line.isBlank()) return@forEachLine
            val o = Json.parseToJsonElement(line) as JsonObject
            val input = o["input"]!!.jsonPrimitive.content
            val js = o["ok"]!!.jsonPrimitive.boolean
            val r = EqProfileCodec.parse(input)
            val kt = r is EqProfileParse.Ok
            when {
                js == kt -> {
                    same++
                    if (r is EqProfileParse.Ok) {
                        // The website's profile, written the app's way: the same JSON when both read the same thing.
                        val jsJson = EqProfileCodec.parse(jsProfileJson(o["profile"] as JsonObject))
                        if (jsJson !is EqProfileParse.Ok || jsJson.profile.toJson() != r.profile.toJson()) different += input
                    }
                }
                kt -> onlyKotlin += "(web: ${o["error"]?.jsonPrimitive?.content}) $input"
                else -> onlyJs += "(app: ${(r as EqProfileParse.Refused).error}) $input"
            }
        }
        println("differential: $same agree (${different.size} of them read to different values), ${onlyKotlin.size} read only by the app, ${onlyJs.size} read only by the website/server")
        different.take(6).forEach { println("  different: ${it.take(220)}") }
        onlyKotlin.groupingBy { it.substringBefore(')') }.eachCount().forEach { (k, v) -> println("  app only $k): $v") }
        onlyJs.groupingBy { it.substringBefore(')') }.eachCount().forEach { (k, v) -> println("  web only $k): $v") }
        onlyKotlin.take(6).forEach { println("  app only: ${it.take(220)}") }
        onlyJs.take(6).forEach { println("  web only: ${it.take(220)}") }
        assertTrue(onlyKotlin.isEmpty() && onlyJs.isEmpty() && different.isEmpty(), "the app and the website read different things")
    }

    /** The JS reader's profile object as .ruru-eq JSON (the corpus stores {name, app, maker, model, curve}). */
    private fun jsProfileJson(p: JsonObject): String {
        val o = LinkedHashMap<String, kotlinx.serialization.json.JsonElement>()
        o["format"] = JsonPrimitive("ruru-eq"); o["version"] = JsonPrimitive(1)
        for ((k, v) in listOf("name" to "name", "app" to "app", "maker" to "maker", "model" to "model")) p[k]?.let { if (it is JsonPrimitive && it.isString) o[v] = it }
        val c = p["curve"] as JsonObject
        if (c["kind"]!!.jsonPrimitive.content == "device") o["device"] = JsonObject(mapOf("bass" to c["bass"]!!, "mid" to c["mid"]!!, "treble" to c["treble"]!!))
        else { o["preamp"] = c["preamp"]!!; o["bands"] = c["bands"]!! }
        return JsonObject(o).toString()
    }
}
