package io.github.langkurst.ruru.dsp

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BuiltInPresetsTest {
    @Test
    fun `all presets are built in, unique and within limits`() {
        val all = BuiltInPresets.all
        assertEquals(all.size, all.map { it.id }.toSet().size, "ids must be unique")
        for (p in all) {
            assertTrue(p.isBuiltIn, "${p.id} must be built-in")
            assertTrue(p.bands.size <= 10, "${p.id} has ${p.bands.size} bands")
            assertTrue(p.bands.isNotEmpty(), "${p.id} has no bands")
            assertTrue(p.preampDb <= 0.0 && p.preampDb >= -15.0, "${p.id} preamp ${p.preampDb}")
            assertTrue(p.name.isNotBlank() && p.description != null)
            for (b in p.bands) {
                assertTrue(b.frequencyHz in 20.0..20000.0, "${p.id} band at ${b.frequencyHz} Hz")
                assertTrue(b.gainDb in ParametricBand.MIN_GAIN_DB..ParametricBand.MAX_GAIN_DB, "${p.id} gain ${b.gainDb}")
                assertTrue(b.q in ParametricBand.MIN_Q..ParametricBand.MAX_Q, "${p.id} q ${b.q}")
            }
        }
    }

    @Test
    fun `no built-in preset can clip with its own preamp`() {
        for (p in BuiltInPresets.all) {
            val worst = Headroom.worstCaseOvershootDb(p.bands, p.preampDb, boostDb = 0.0)
            assertTrue(worst <= 0.05, "${p.id} overshoots by $worst dB")
        }
    }

    @Test
    fun `flat really is flat`() {
        BuiltInPresets.flat.bands.forEach { assertEquals(0.0, it.gainDb, 0.0) }
        assertEquals(0.0, BuiltInPresets.flat.preampDb, 0.0)
    }

    @Test
    fun `the built-in list is the six curves set by hand`() {
        // Adding one? It has to be a curve set by hand. A curve worked out from someone's measurement of a
        // headphone goes in the shared library, once its source's terms are checked (library/seed/LICENCE-NOTES.md).
        assertEquals(listOf("flat", "bass", "vocal", "treble", "podcast", "loudness"), BuiltInPresets.all.map { it.id })
        assertNull(BuiltInPresets.byId("qc_ultra"), "taken out after 0.3.9: its source's terms don't allow it here")
    }

    @Test
    fun `byId finds presets`() {
        assertNotNull(BuiltInPresets.byId("bass"))
        assertEquals(null, BuiltInPresets.byId("nope"))
        assertEquals(null, BuiltInPresets.byId(null))
    }
}
