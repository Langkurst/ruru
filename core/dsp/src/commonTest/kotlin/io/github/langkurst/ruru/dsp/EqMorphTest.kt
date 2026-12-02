package io.github.langkurst.ruru.dsp

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class EqMorphTest {
    private val flat = ProEqState(mode = ProEqMode.GRAPHIC10)
    private val loud = ProEqState(
        mode = ProEqMode.GRAPHIC10,
        graphicGainsDb = listOf(6.0, 4.0, 2.0, 0.0, -2.0, 0.0, 2.0, 4.0, 6.0, 8.0),
        autoPreamp = false,
        preampDb = -6.0,
    )

    @Test
    fun easeStartsAtZeroEndsAtOneAndNeverGoesBack() {
        assertEquals(0.0, EqMorph.ease(0.0))
        assertEquals(1.0, EqMorph.ease(EqMorph.DURATION_MS.toDouble()))
        assertEquals(1.0, EqMorph.ease(10_000.0))
        assertEquals(0.0, EqMorph.ease(-5.0))
        var last = 0.0
        for (ms in 0..EqMorph.DURATION_MS step 10) {
            val v = EqMorph.ease(ms.toDouble())
            assertTrue(v >= last, "went back at $ms ms")
            last = v
        }
    }

    @Test
    fun easeOutIsFastAtTheStartAndSlowAtTheEnd() {
        val firstTenth = EqMorph.ease(35.0) - EqMorph.ease(0.0)
        val lastTenth = EqMorph.ease(350.0) - EqMorph.ease(315.0)
        assertTrue(firstTenth > lastTenth * 5)
        assertTrue(EqMorph.ease(175.0) > 0.8, "half the time should be most of the way")
    }

    @Test
    fun durationIsAbout350Ms() {
        assertEquals(350, EqMorph.DURATION_MS)
        assertEquals(1.0, EqMorph.ease(0.0, durationMs = 0))
    }

    @Test
    fun theEndsAreExact() {
        assertEquals(loud, EqMorph.between(flat, loud, 1.0))
        assertEquals(loud, EqMorph.between(flat, loud, 3.0))
        val atStart = EqMorph.between(flat, loud, 0.0)
        assertEquals(flat.graphicGainsDb, atStart.graphicGainsDb)
        assertEquals(flat.effectivePreampDb(), atStart.effectivePreampDb(), 1e-9)
    }

    @Test
    fun slidersMoveInAStraightLine() {
        val mid = EqMorph.between(flat, loud, 0.5)
        for (i in 0 until 10) assertEquals(loud.graphicGainsDb[i] / 2, mid.graphicGainsDb[i], 1e-9)
        assertEquals(-3.0, mid.effectivePreampDb(), 1e-9)
    }

    @Test
    fun theCurveMovesFromOldToNewWithoutOvershoot() {
        val points = listOf(100.0, 1000.0, 10_000.0)
        var last = points.map { flat.response(it) }
        for (step in 1..10) {
            val s = EqMorph.between(flat, loud, step / 10.0)
            val now = points.map { s.response(it) }
            // each point moves toward its target and never past it
            for (k in points.indices) {
                val target = loud.response(points[k])
                val start = flat.response(points[k])
                val lo = minOf(start, target) - 0.01
                val hi = maxOf(start, target) + 0.01
                assertTrue(now[k] in lo..hi, "point ${points[k]} left its range at step $step: ${now[k]}")
                assertTrue(abs(now[k] - target) <= abs(last[k] - target) + 0.5, "point ${points[k]} moved away at step $step")
            }
            last = now
        }
    }

    @Test
    fun nonNumbersAreTheTargets() {
        val to = loud.copy(enabled = true, limiterEnabled = false, activePresetId = "user-1")
        val mid = EqMorph.between(flat, to, 0.4)
        assertTrue(mid.enabled)
        assertEquals(false, mid.limiterEnabled)
        assertEquals("user-1", mid.activePresetId)
        assertEquals(ProEqMode.GRAPHIC10, mid.mode)
    }

    private fun band(f: Double, g: Double, q: Double = 1.0, t: FilterType = FilterType.PEAK) = ParametricBand(f, g, q, t)

    @Test
    fun bandsPairUpAndTheLogScaleIsUsed() {
        val a = ProEqState(mode = ProEqMode.PARAMETRIC, bands = listOf(band(100.0, 0.0, 1.0)), autoPreamp = false)
        val b = ProEqState(mode = ProEqMode.PARAMETRIC, bands = listOf(band(10_000.0, 8.0, 4.0)), autoPreamp = false)
        val mid = EqMorph.between(a, b, 0.5).bands.single()
        assertEquals(1000.0, mid.frequencyHz, 1e-6) // geometric middle, not 5050
        assertEquals(4.0, mid.gainDb, 1e-9)
        assertEquals(2.0, mid.q, 1e-9)
    }

    @Test
    fun extraBandsGrowAndFadeAndAreGoneAtTheEnd() {
        val one = ProEqState(mode = ProEqMode.PARAMETRIC, bands = listOf(band(100.0, 4.0)), autoPreamp = false)
        val three = ProEqState(mode = ProEqMode.PARAMETRIC, bands = listOf(band(100.0, 4.0), band(1000.0, 6.0), band(8000.0, -6.0)), autoPreamp = false)
        val growing = EqMorph.between(one, three, 0.5).bands
        assertEquals(3, growing.size)
        assertEquals(3.0, growing[1].gainDb, 1e-9)
        assertEquals(-3.0, growing[2].gainDb, 1e-9)
        val fading = EqMorph.between(three, one, 0.5).bands
        assertEquals(3, fading.size)
        assertEquals(3.0, fading[1].gainDb, 1e-9)
        assertEquals(1, EqMorph.between(three, one, 1.0).bands.size)
    }

    @Test
    fun changingEditorStillMovesSmoothly() {
        val graphicTarget = loud
        val parametric = ProEqState(mode = ProEqMode.PARAMETRIC, bands = ProEq.bandsFromGraphic(List(10) { 0.0 }), autoPreamp = false)
        val mid = EqMorph.between(parametric, graphicTarget, 0.5)
        assertEquals(ProEqMode.GRAPHIC10, mid.mode)
        assertEquals(3.0, mid.graphicGainsDb[0], 0.2)
        // and the other way: a graphic start going to bands
        val toBands = loud.copy(mode = ProEqMode.PARAMETRIC, bands = listOf(band(1000.0, 5.0)))
        val m2 = EqMorph.between(loud, toBands, 0.25)
        assertEquals(ProEqMode.PARAMETRIC, m2.mode)
        assertEquals(10, m2.bands.size)
    }

    @Test
    fun theDrawnCurveAlwaysHasFiniteValues() {
        for (step in 0..20) {
            val s = EqMorph.between(flat, loud, step / 20.0)
            for (p in s.curve(64)) assertTrue(p.gainDb.isFinite())
        }
    }
}
