package io.github.langkurst.ruru.dsp

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class EqSafetyTest {
    private fun profile(preamp: Double, vararg bands: ParametricBand) =
        EqProfile("P", "0.3.5", "Sony", "WH-1000XM5", EqProfileCurve.Parametric(preamp, bands.toList()))

    private fun peakOf(s: SafeEq) = EqSafety.peakDb(s.bands, s.preampDb)

    @Test
    fun `a flat profile and one whose preamp already holds it are left alone`() {
        val flat = EqSafety.check(profile(0.0))
        assertFalse(flat.adjusted)
        assertEquals(0.0, flat.preampDb)

        // A typical AutoEq file: the preamp is the peak, rounded up to 0.1.
        val bands = listOf(ParametricBand(100.0, 3.0, 0.7, FilterType.LOW_SHELF), ParametricBand(3000.0, -2.0, 1.4, FilterType.PEAK))
        val needed = ProEq.autoPreampDb(bands)
        val ok = EqSafety.check(profile(needed, *bands.toTypedArray()))
        assertFalse(ok.adjusted, "a profile that already stays under 0 dB must not be called adjusted")
        assertEquals(needed, ok.preampDb)
        assertEquals(bands, ok.bands)
    }

    @Test
    fun `the preamp is lowered until the peak is at most 0 dB`() {
        val p = profile(0.0, ParametricBand(1000.0, 8.0, 1.41), ParametricBand(60.0, 5.0, 0.7, FilterType.LOW_SHELF))
        assertTrue(EqSafety.peakDb(p.bands(), 0.0) > 5.0)
        val s = EqSafety.check(p)
        assertTrue(s.preampLowered)
        assertTrue(s.adjusted)
        assertTrue(s.preampDb < -5.0)
        assertTrue(peakOf(s) <= 0.0, "peak was ${peakOf(s)}")
        assertTrue(s.peakDb <= 0.0)
        // It is not lowered by more than it needs: the peak is close to 0.
        assertTrue(peakOf(s) > -0.2, "peak was ${peakOf(s)}")
    }

    @Test
    fun `a preamp that is already lower than needed is kept`() {
        val p = profile(-20.0, ParametricBand(1000.0, 6.0))
        val s = EqSafety.check(p)
        assertEquals(-20.0, s.preampDb)
        assertFalse(s.adjusted)
    }

    @Test
    fun `gain is held to 12 dB each way and the person is told`() {
        val p = profile(-30.0, ParametricBand(500.0, 40.0), ParametricBand(2000.0, -99.0), ParametricBand(9000.0, Double.NaN))
        val s = EqSafety.check(p)
        assertTrue(s.gainsLimited)
        assertTrue(s.bands.all { it.gainDb in -12.0..12.0 })
        assertEquals(12.0, s.bands[0].gainDb)
        assertEquals(-12.0, s.bands[1].gainDb)
        assertTrue(s.adjusted)
    }

    @Test
    fun `more than 20 bands are cut to 20`() {
        val many = List(35) { ParametricBand(100.0 + it * 50, 1.0) }
        val s = EqSafety.check(profile(-10.0, *many.toTypedArray()))
        assertEquals(ProEq.MAX_BANDS, s.bands.size)
        assertTrue(s.bandsTrimmed)
        assertTrue(peakOf(s) <= 0.0)
    }

    @Test
    fun `a hostile pile of boosts still ends at or under 0 dB inside the preamp range`() {
        // Twenty +12 dB bands on the same note is about +240 dB; the preamp alone cannot hold that.
        val pile = List(20) { ParametricBand(1000.0, 12.0, 0.5) }
        val s = EqSafety.check(profile(0.0, *pile.toTypedArray()))
        assertTrue(peakOf(s) <= 0.0, "peak was ${peakOf(s)}")
        assertTrue(s.preampDb >= ProEq.MIN_PREAMP_DB)
        assertTrue(s.gainsLimited, "the boosts had to be eased down, and the person is told")
        assertTrue(s.bands.all { it.gainDb <= 12.0 })
    }

    @Test
    fun `disabled bands do not count towards the peak`() {
        val p = profile(0.0, ParametricBand(1000.0, 12.0, enabled = false), ParametricBand(200.0, 1.0))
        val s = EqSafety.check(p)
        assertTrue(s.preampDb > -1.5)
        assertTrue(peakOf(s) <= 0.0)
    }

    @Test
    fun `checking twice gives the same answer`() {
        val p = profile(0.0, ParametricBand(80.0, 9.0, 0.7, FilterType.LOW_SHELF), ParametricBand(4000.0, 30.0))
        val once = EqSafety.check(p)
        val twice = EqSafety.check(once.profile)
        assertEquals(once.profile, twice.profile)
        assertFalse(twice.adjusted)
    }

    @Test
    fun `a headphone's own three values become a safe Pro EQ curve`() {
        val p = EqProfile("Bassy", null, "Bose", "QC Ultra", EqProfileCurve.Device(10, 0, -3))
        val s = EqSafety.check(p)
        assertIs<EqProfileCurve.Parametric>(s.profile.curve)
        assertEquals(3, s.bands.size)
        assertTrue(s.preampLowered)
        assertTrue(peakOf(s) <= 0.0)
        assertEquals("Bassy", s.profile.name)
        assertEquals("Bose QC Ultra", s.profile.madeOn)
    }

    @Test
    fun `a raw file that was out of range is reported even when the parser had already clamped it`() {
        val s = EqSafety.check(profile(-3.0, ParametricBand(1000.0, 3.0)), gainsWereOutOfRange = true)
        assertTrue(s.gainsLimited)
        assertTrue(s.adjusted)
    }

    @Test
    fun `the response drawn is the one that is applied`() {
        val s = EqSafety.check(profile(0.0, ParametricBand(1000.0, 6.0, 1.0)))
        val at1k = s.response()(1000.0)
        assertTrue(at1k <= 0.0 + 1e-6)
        assertEquals(EqResponse(s.bands, s.preampDb).magnitudeDb(1000.0), at1k, 1e-9)
    }

    @Test
    fun `resonant cut shelves are brought under 0 dB by scaling every gain towards 0 (finding A1)`() {
        // One -12 dB, Q 10 low shelf overshoots to about +17.5 dB: the preamp alone can hold it.
        val one = EqSafety.check(profile(0.0, ParametricBand(1000.0, -12.0, 10.0, FilterType.LOW_SHELF)))
        assertTrue(EqSafety.bandsPeakDb(listOf(ParametricBand(1000.0, -12.0, 10.0, FilterType.LOW_SHELF))) > 17.0)
        assertTrue(one.preampLowered && !one.gainsLimited && peakOf(one) <= 0.0, "one: ${one.preampDb} ${peakOf(one)}")
        // Twenty of them peak near +350 dB: past the -30 dB floor, so the cuts are scaled too.
        val pile = EqSafety.check(profile(-30.0, *Array(20) { ParametricBand(1000.0, -12.0, 10.0, FilterType.LOW_SHELF) }))
        assertFalse(pile.refused)
        assertTrue(pile.gainsLimited && pile.adjusted)
        assertTrue(peakOf(pile) <= 0.0, "pile: ${peakOf(pile)}")
        assertTrue(pile.bands.all { it.gainDb < 0.0 && it.gainDb > -12.0 })
        assertEquals(ProEq.MIN_PREAMP_DB, pile.preampDb)
    }

    @Test
    fun `the Android ceiling leaves an ordinary boost alone and holds a loud pile to it`() {
        val boost = listOf(ParametricBand(1000.0, 12.0))
        val l = EqSafety.limit(boost, 0.0, EqSafety.LIMITER_CEILING_DB)
        assertTrue(l.safe && l.bands === boost && l.preampDb == 0.0)
        val pile = List(20) { ParametricBand(1000.0, 12.0, 10.0) }
        val p = EqSafety.limit(pile, 0.0, EqSafety.LIMITER_CEILING_DB)
        assertTrue(p.safe && p.gainsScaled && EqSafety.peakDb(p.bands, p.preampDb) <= EqSafety.LIMITER_CEILING_DB + EqSafety.TOLERANCE_DB)
    }
}
