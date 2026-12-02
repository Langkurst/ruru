package io.github.langkurst.ruru.seedbuild

import io.github.langkurst.ruru.dsp.EqProfileCodec
import io.github.langkurst.ruru.dsp.EqProfileCurve
import io.github.langkurst.ruru.dsp.EqProfileParse
import io.github.langkurst.ruru.dsp.EqResponse
import io.github.langkurst.ruru.dsp.ProEq
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class SeedTest {
    private val seed = File("../../library/seed")
    private val entries by lazy { Json.parseToJsonElement(File(seed, "autoeq.json").readText()).jsonArray.map { it.jsonObject } }

    @Test fun everyCodeDecodesWithRurusOwnDecoder() {
        assertTrue(entries.isNotEmpty())
        for (e in entries) {
            val code = e.getValue("code").jsonPrimitive.content
            assertTrue(code.startsWith(EqProfileCodec.CODE_PREFIX), code.take(20))
            val parsed = EqProfileCodec.parse(code)
            assertTrue(parsed is EqProfileParse.Ok, "${e["maker"]} ${e["model"]}: $parsed")
            val p = (parsed as EqProfileParse.Ok).profile
            assertEquals(e.getValue("maker").jsonPrimitive.content, p.maker)
            assertTrue(p.name!!.startsWith("AutoEq: "))
            assertEquals(code, p.toCode(), "code is canonical")
        }
    }

    @Test fun everyProfileKeepsTheSafetyRule() {
        for (e in entries) {
            val p = (EqProfileCodec.parse(e.getValue("code").jsonPrimitive.content) as EqProfileParse.Ok).profile
            val c = p.curve as EqProfileCurve.Parametric
            val who = "${e["maker"]} ${e["model"]}"
            assertTrue(c.preampDb <= 0.0 && c.preampDb >= ProEq.MIN_PREAMP_DB, "$who preamp ${c.preampDb}")
            assertTrue(c.bands.size in 1..ProEq.MAX_BANDS, who)
            for (b in c.bands) assertTrue(b.gainDb in -12.0..12.0, "$who gain ${b.gainDb}")
            val r = EqResponse(c.bands, preampDb = c.preampDb)
            val peak = EqResponse.logSpaced(2048, 20.0, 20000.0).maxOf { r.magnitudeDb(it) }
            assertTrue(peak <= 0.0, "$who peak after preamp $peak dB")
        }
    }

    @Test fun everyProfileCreditsAutoEqAndItsSource() {
        for (e in entries) {
            val credit = e.getValue("credit").jsonPrimitive.content
            assertTrue(credit.startsWith("AutoEq by Jaakko Pasanen"), credit)
            assertTrue("measurement by ${e.getValue("source").jsonPrimitive.content}" in credit, credit)
            assertTrue("https://" in credit, credit)
            assertEquals("AutoEq: ${e.getValue("source").jsonPrimitive.content} target", e.getValue("title").jsonPrimitive.content)
        }
    }

    @Test fun noExcludedSourceIsShipped() {
        val excluded = setOf("oratory1990", "crinacle", "Rtings", "rtings", "Innerfidelity", "Headphone.com Legacy")
        for (e in entries) assertTrue(e.getValue("source").jsonPrimitive.content !in excluded)
    }

    @Test fun everyModelIsPresentOrListedAsMissing() {
        val models = Json.parseToJsonElement(File(seed, "models.json").readText()).jsonArray.map { it.jsonObject }
        val missing = File(seed, "MISSING.md").readText().lines().filter { it.startsWith("| ") }
        fun key(maker: String, model: String, gen: String?) = "$maker|$model|${gen ?: ""}"
        val have = entries.map { key(it.getValue("maker").jsonPrimitive.content, it.getValue("model").jsonPrimitive.content, it["generation"]?.jsonPrimitive?.contentOrNull) }.toSet()
        for (m in models) {
            val k = key(m.getValue("maker").jsonPrimitive.content, m.getValue("model").jsonPrimitive.content, m["generation"]?.jsonPrimitive?.contentOrNull)
            val listed = missing.any { row ->
                val c = row.split("|").map { it.trim() }
                key(c[1], c[2], c[3].ifEmpty { null }) == k
            }
            assertTrue(k in have || listed, "$k is neither in autoeq.json nor in MISSING.md")
            assertTrue(!(k in have && listed), "$k is both")
        }
    }

    @Test fun aLoudBandIsLimitedAndTheCurveStillKeepsHeadroom() {
        val txt = "Preamp: -1.0 dB\nFilter 1: ON PK Fc 100 Hz Gain 14.0 dB Q 1.00\nFilter 2: ON HSC Fc 8000 Hz Gain 6.0 dB Q 0.70\n"
        val r = SeedConvert.convert(txt, "AutoEq: Test target", "Test", "Model", null)
        val c = r.profile.curve as EqProfileCurve.Parametric
        assertEquals(12.0, c.bands[0].gainDb)
        assertTrue(c.preampDb < -1.0, "preamp ${c.preampDb} must be lower than AutoEq's, the curve needs more headroom")
        assertTrue(r.notes.isNotEmpty())
    }

    @Test fun textThatIsNotAnAutoEqFileIsRefused() {
        assertFailsWith<Exception> { SeedConvert.convert("hello", "t", "m", "m", null) }
    }
}
