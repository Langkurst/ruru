package io.github.langkurst.ruru.dsp

import java.io.File
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * The app's safety rule against library/tests/fixtures/eq-safety.json, the file library/tests/safety.test.mjs holds the website
 * and server's rule (eqcore.mjs safeCurve) to. Same curves, same answers: which are played as they are (and which the library
 * accepts), the preamp, every gain, whether gains were scaled, and the true peak.
 */
class EqSafetyFixturesTest {
    private fun fixtures(): List<JsonObject> {
        // Gradle runs tests in core/dsp; walk up to the repository root.
        var dir: File? = File("").absoluteFile
        while (dir != null && !File(dir, "library/tests/fixtures/eq-safety.json").exists()) dir = dir.parentFile
        val file = File(dir ?: error("library/tests/fixtures/eq-safety.json not found"), "library/tests/fixtures/eq-safety.json")
        return Json.parseToJsonElement(file.readText()).jsonObject["cases"]!!.jsonArray.map { it.jsonObject }
    }

    private fun band(o: JsonObject) = ParametricBand(
        frequencyHz = o["freq"]!!.jsonPrimitive.double,
        gainDb = o["gain"]!!.jsonPrimitive.double,
        q = o["q"]!!.jsonPrimitive.double,
        type = when (o["type"]!!.jsonPrimitive.content) { "peak" -> FilterType.PEAK; "low_shelf" -> FilterType.LOW_SHELF; else -> FilterType.HIGH_SHELF },
        enabled = o["on"]!!.jsonPrimitive.boolean,
    )

    @Test
    fun `the app's rule gives the same answer as the website and server for every shared curve`() {
        val cases = fixtures()
        assertTrue(cases.size >= 50, "fixtures read: ${cases.size}")
        for (c in cases) {
            val name = c["name"]!!.jsonPrimitive.content
            val bands = c["bands"]!!.jsonArray.map { band(it.jsonObject) }
            val preamp = c["preamp"]!!.jsonPrimitive.double
            val ceiling = c["ceiling"]!!.jsonPrimitive.double
            val e = c["expect"]!!.jsonObject
            val l = EqSafety.limit(bands, preamp, ceiling)
            assertEquals(e["bandsPeakDb"]!!.jsonPrimitive.double, EqSafety.bandsPeakDb(bands), 1e-6, "$name: peak")
            assertEquals(e["asIs"]!!.jsonPrimitive.boolean, l.bands === bands && l.preampDb == preamp, "$name: as is")
            assertEquals(e["gainsScaled"]!!.jsonPrimitive.boolean, l.gainsScaled, "$name: gains scaled")
            assertEquals(e["safe"]!!.jsonPrimitive.boolean, l.safe, "$name: safe")
            assertEquals(e["preamp"]!!.jsonPrimitive.double, l.preampDb, 0.0, "$name: preamp")
            assertEquals(e["gains"]!!.jsonArray.map { it.jsonPrimitive.double }, l.bands.map { it.gainDb }, "$name: gains")
            assertTrue(abs(e["peakDb"]!!.jsonPrimitive.double - l.peakDb) < 1e-5, "$name: final peak")
            if (ceiling == 0.0) {
                // What the library accepts is exactly what the app adds unchanged.
                val s = EqSafety.check(EqProfile(null, null, null, null, EqProfileCurve.Parametric(preamp, bands)))
                assertEquals(e["asIs"]!!.jsonPrimitive.boolean, !s.adjusted, "$name: added unchanged")
            }
        }
    }
}
