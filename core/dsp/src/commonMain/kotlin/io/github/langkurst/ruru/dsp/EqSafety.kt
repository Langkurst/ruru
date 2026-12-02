package io.github.langkurst.ruru.dsp

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.truncate

/**
 * What a profile turns into once it is safe to play: the curve to show the person and to apply, and what had to change.
 * [profile] always holds a Pro EQ curve (a headphone's own three values become three bands). [peakDb] is the highest point
 * of the curve with the preamp in, and is never above 0 unless [refused] is true.
 */
data class SafeEq(
    val profile: EqProfile,
    /** A band asked for more than +12 or less than -12 dB, or the curve was so loud every gain had to be scaled towards 0 together. */
    val gainsLimited: Boolean,
    /** The profile had more than [ProEq.MAX_BANDS] bands; the first ones were kept. */
    val bandsTrimmed: Boolean,
    /** The preamp was lowered so the curve cannot rise above 0 dB. */
    val preampLowered: Boolean,
    val preampBeforeDb: Double,
    val peakDb: Double,
    /** The curve could not be brought to 0 dB within the preamp's range: it must not be added or played. */
    val refused: Boolean = false,
) {
    val preampDb: Double get() = profile.preampDb()
    val bands: List<ParametricBand> get() = profile.bands()

    /** True when what is shown differs from what was asked for, which the person is told in a short note. */
    val adjusted: Boolean get() = gainsLimited || bandsTrimmed || preampLowered

    /** The same curve as a function of frequency, preamp included, for drawing. */
    fun response(): (Double) -> Double {
        val r = EqResponse(bands, preampDb)
        return { f -> r.magnitudeDb(f) }
    }
}

/**
 * The one safety rule every way of adding a profile goes through (a file, a code, a drop, a link, the library), and the
 * Android engine's last check before it runs a curve:
 *  - each band's gain is held to -12 to +12 dB, and at most [ProEq.MAX_BANDS] bands are kept;
 *  - the true peak of the combined response (every band's own biquad, so a resonant shelf's overshoot counts) is found on a
 *    fixed 1,024-point grid, at each band's centre and by refining the four highest bumps;
 *  - when the peak is above 0 dB the preamp is lowered; when even the lowest preamp (-30 dB) cannot hold it, every gain,
 *    cuts as well as boosts, is scaled towards 0 together until it can;
 *  - a curve that still cannot be held is refused ([SafeEq.refused]), never played.
 * A profile whose own preamp already keeps it at or under 0 dB comes back unchanged. Pure and deterministic, the same on every
 * system, and the same rule, step for step, as `safeCurve` in library/src/eqcore.mjs (the website and the server); the shared
 * fixtures in library/tests/fixtures/eq-safety.json hold both to it. About 20 sweeps at most, a few milliseconds.
 */
object EqSafety {
    const val MAX_PEAK_DB = 0.0

    /**
     * A peak this close to 0 is left alone: files carry their preamp to 0.1 dB, so this is rounding, not clipping. The same as
     * PEAK_SLACK_DB in eqcore.mjs, so every curve the library accepts is added unchanged.
     */
    const val TOLERANCE_DB = 0.05

    /** Fixed grid size (log-spaced 20 Hz to 20 kHz at 48 kHz), the same in eqcore.mjs. */
    const val GRID_POINTS = 1024

    /**
     * How far above 0 dB Android may run a curve with its limiter on: the limiter is tuned (50:1 above -2 dBFS) to hold a
     * +12 dB overshoot under full scale ([DynamicsProcessingPlan.LimiterParams]). With the limiter off the ceiling is 0.
     */
    const val LIMITER_CEILING_DB = 12.0

    private const val REFINE_PEAKS = 4
    private const val REFINE_STEPS = 24
    private const val SCALE_STEPS = 16
    private const val MARGIN_DB = 0.01
    private const val SAMPLE_RATE = Biquad.DEFAULT_SAMPLE_RATE

    /** A curve made safe: [bands] and [preampDb] to run, whether gains were scaled, and the true peak with the preamp in. */
    data class Limited(val bands: List<ParametricBand>, val preampDb: Double, val gainsScaled: Boolean, val peakDb: Double, val ceilingDb: Double) {
        val safe: Boolean get() = peakDb <= ceilingDb + TOLERANCE_DB
    }

    fun check(profile: EqProfile, gainsWereOutOfRange: Boolean = false): SafeEq {
        val source = profile.bands()
        val kept = source.take(ProEq.MAX_BANDS)
        val clamped = kept.map { ProEq.clampBand(it) }
        val given = ProEq.clampPreamp(profile.preampDb())
        val l = limit(clamped, given, MAX_PEAK_DB)
        val gainsLimited = gainsWereOutOfRange || l.gainsScaled || kept.indices.any { i -> !sameGain(kept[i].gainDb, clamped[i].gainDb) }
        val safe = EqProfile(
            name = profile.name,
            appVersion = profile.appVersion,
            maker = profile.maker,
            model = profile.model,
            curve = EqProfileCurve.Parametric(l.preampDb, l.bands),
        )
        return SafeEq(safe, gainsLimited, source.size > kept.size, l.preampDb < given - 1e-9, given, l.peakDb, refused = !l.safe)
    }

    /**
     * [bands] (already within the equaliser's limits) and [preampDb] brought to a true peak of at most [ceilingDb]: first by
     * lowering the preamp (to 0.1 dB, never below [ProEq.MIN_PREAMP_DB]), then by scaling every gain towards 0. A curve that
     * already fits comes back as it is. Check [Limited.safe] before running the result.
     */
    fun limit(bands: List<ParametricBand>, preampDb: Double, ceilingDb: Double = MAX_PEAK_DB): Limited {
        val peak = bandsPeakDb(bands)
        if (peak + preampDb <= ceilingDb + TOLERANCE_DB) return Limited(bands, preampDb, false, peak + preampDb, ceilingDb)
        val wanted = lowered(ceilingDb, peak)
        if (wanted >= ProEq.MIN_PREAMP_DB) {
            val pre = minOf(wanted, preampDb)
            return Limited(bands, pre, false, peak + pre, ceilingDb)
        }
        // Even the lowest preamp cannot hold it: scale every gain (cuts too: a resonant cut shelf overshoots upwards) towards 0.
        val budget = ceilingDb - ProEq.MIN_PREAMP_DB - MARGIN_DB
        var lo = 0.0
        var hi = 1.0
        var best = scaled(bands, 0.0)
        var bestPeak = bandsPeakDb(best)
        repeat(SCALE_STEPS) {
            val mid = (lo + hi) / 2
            val b = scaled(bands, mid)
            val p = bandsPeakDb(b)
            if (p <= budget) { lo = mid; best = b; bestPeak = p } else hi = mid
        }
        val pre = minOf(preampDb, maxOf(ProEq.MIN_PREAMP_DB, lowered(ceilingDb, bestPeak)))
        return Limited(best, pre, true, bestPeak + pre, ceilingDb)
    }

    /** The highest point (dB) of [bands] with [preampDb] in: the true peak, as [limit] measures it. */
    fun peakDb(bands: List<ParametricBand>, preampDb: Double): Double = bandsPeakDb(bands) + preampDb

    /** The true peak of the switched-on [bands] alone (0 for none): the grid, every band's centre, and the top bumps refined. */
    fun bandsPeakDb(bands: List<ParametricBand>): Double {
        val sections = bands.filter { it.enabled }.map { Biquad().configure(it, SAMPLE_RATE) }
        if (sections.isEmpty()) return 0.0
        val g = Grid.values
        val n = g.freqs.size
        val db = DoubleArray(n) { i -> sumDb(sections, g.cos1[i], g.sin1[i], g.cos2[i], g.sin2[i]) }
        var peak = Double.NEGATIVE_INFINITY
        for (v in db) if (v > peak) peak = v
        for (b in bands) if (b.enabled) peak = maxOf(peak, at(sections, b.frequencyHz))
        // Refine the highest local maxima: a narrow bump can sit between two grid points.
        val maxima = (0 until n).filter { i -> (i == 0 || db[i] >= db[i - 1]) && (i == n - 1 || db[i] >= db[i + 1]) }
            .sortedWith(compareByDescending<Int> { db[it] }.thenBy { it })
            .take(REFINE_PEAKS)
        for (i in maxima) {
            var a = g.logs[maxOf(0, i - 1)]
            var b = g.logs[minOf(n - 1, i + 1)]
            var c = b - INV_PHI * (b - a)
            var d = a + INV_PHI * (b - a)
            var fc = at(sections, exp(c))
            var fd = at(sections, exp(d))
            repeat(REFINE_STEPS) {
                if (fc >= fd) { b = d; d = c; fd = fc; c = b - INV_PHI * (b - a); fc = at(sections, exp(c)) }
                else { a = c; c = d; fc = fd; d = a + INV_PHI * (b - a); fd = at(sections, exp(d)) }
            }
            peak = maxOf(peak, fc, fd)
        }
        return peak
    }

    private val INV_PHI = (sqrt(5.0) - 1) / 2

    private fun at(sections: List<Biquad>, f: Double): Double {
        val w = 2 * PI * f / SAMPLE_RATE
        return sumDb(sections, cos(w), sin(w), cos(2 * w), sin(2 * w))
    }

    /** Sum in dB of the sections' magnitudes, as one product of power ratios and one log (the maths of [Biquad.magnitudeDb]). */
    private fun sumDb(sections: List<Biquad>, c1: Double, s1: Double, c2: Double, s2: Double): Double {
        var ratio = 1.0
        var extra = 0.0
        for (s in sections) {
            val nr = s.b0 + s.b1 * c1 + s.b2 * c2
            val ni = -(s.b1 * s1 + s.b2 * s2)
            val dr = 1.0 + s.a1 * c1 + s.a2 * c2
            val di = -(s.a1 * s1 + s.a2 * s2)
            val num = nr * nr + ni * ni
            val den = dr * dr + di * di
            if (den <= 0.0 || num <= 0.0) extra += if (num <= 0.0) -200.0 else 200.0 else ratio *= num / den
        }
        return 10.0 * log10(ratio) + extra
    }

    /** [bands] with every gain times [s], cut towards 0 to 0.1 dB. */
    private fun scaled(bands: List<ParametricBand>, s: Double) = bands.map { it.copy(gainDb = truncate(it.gainDb * s * 10.0) / 10.0 + 0.0) }

    /** The preamp that brings a curve whose bands peak at [peak] down to [ceiling], rounded down to 0.1 dB with a little margin. */
    private fun lowered(ceiling: Double, peak: Double): Double = floor((ceiling - peak - MARGIN_DB) * 10.0) / 10.0

    private fun sameGain(a: Double, b: Double) = a.isFinite() && abs(a - b) < 1e-9

    /** The fixed grid's frequencies and trig, worked out once. */
    private object Grid {
        class Values(val freqs: DoubleArray, val logs: DoubleArray, val cos1: DoubleArray, val sin1: DoubleArray, val cos2: DoubleArray, val sin2: DoubleArray)

        val values: Values by lazy {
            val lo = ln(ProEq.MIN_FREQUENCY_HZ)
            val step = (ln(ProEq.MAX_FREQUENCY_HZ) - lo) / (GRID_POINTS - 1)
            val logs = DoubleArray(GRID_POINTS) { lo + step * it }
            val freqs = DoubleArray(GRID_POINTS) { exp(logs[it]) }
            val w = DoubleArray(GRID_POINTS) { 2 * PI * freqs[it] / SAMPLE_RATE }
            Values(freqs, logs, DoubleArray(GRID_POINTS) { cos(w[it]) }, DoubleArray(GRID_POINTS) { sin(w[it]) }, DoubleArray(GRID_POINTS) { cos(2 * w[it]) }, DoubleArray(GRID_POINTS) { sin(2 * w[it]) })
        }
    }
}
