package io.github.langkurst.ruru.dsp

import kotlin.math.abs
import kotlin.math.floor

/**
 * What a profile turns into once it is safe to play: the curve to show the person and to apply, and what had to change.
 * [profile] always holds a Pro EQ curve (a headphone's own three values become three bands). [peakDb] is the highest point
 * of the curve with the preamp in, and is never above 0.
 */
data class SafeEq(
    val profile: EqProfile,
    /** A band asked for more than +12 or less than -12 dB (or the profile was so loud its gains had to be eased down together). */
    val gainsLimited: Boolean,
    /** The profile had more than [ProEq.MAX_BANDS] bands; the first ones were kept. */
    val bandsTrimmed: Boolean,
    /** The preamp was lowered so the curve cannot rise above 0 dB. */
    val preampLowered: Boolean,
    val preampBeforeDb: Double,
    val peakDb: Double,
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
 * The one safety rule every way of adding a profile goes through (a file, a code, a drop, a link, the library):
 *  - each band's gain is held to -12 to +12 dB;
 *  - at most [ProEq.MAX_BANDS] bands are kept;
 *  - the preamp is set so the highest point of the whole curve is at most 0 dB, so a profile cannot clip the sound.
 * A profile whose own preamp already keeps it at or under 0 dB comes back unchanged. Pure and deterministic, the same on every system.
 */
object EqSafety {
    const val MAX_PEAK_DB = 0.0

    /** A peak this close to 0 is left alone: files carry their preamp to 0.1 dB, so this is rounding, not clipping. */
    const val TOLERANCE_DB = 0.005

    private const val GRID_POINTS = 4096

    /** Never loops for ever: a curve too loud for the lowest preamp has its boosts eased down by a third per step. */
    private const val MAX_EASE_STEPS = 40

    fun check(profile: EqProfile, gainsWereOutOfRange: Boolean = false): SafeEq {
        val source = profile.bands()
        val kept = source.take(ProEq.MAX_BANDS)
        var bands = kept.map { ProEq.clampBand(it) }
        var gainsLimited = gainsWereOutOfRange || kept.indices.any { i -> !sameGain(kept[i].gainDb, bands[i].gainDb) }
        val given = ProEq.clampPreamp(profile.preampDb())
        var preamp = given
        var peak = peakDb(bands, preamp)
        if (peak > MAX_PEAK_DB + TOLERANCE_DB) {
            var steps = 0
            while (true) {
                val wanted = lowered(preamp, peak)
                if (wanted >= ProEq.MIN_PREAMP_DB || steps >= MAX_EASE_STEPS) {
                    preamp = wanted.coerceIn(ProEq.MIN_PREAMP_DB, ProEq.MAX_PREAMP_DB)
                    break
                }
                // Even the lowest preamp cannot hold it: ease every boost down together and look again.
                bands = bands.map { if (it.gainDb > 0.0) it.copy(gainDb = ProEq.round(it.gainDb * 0.67, 10.0)) else it }
                gainsLimited = true
                steps += 1
                peak = peakDb(bands, preamp)
                if (peak <= MAX_PEAK_DB + TOLERANCE_DB) break
            }
        }
        val finalPeak = peakDb(bands, preamp)
        val lowered = preamp < given - 1e-9
        val safe = EqProfile(
            name = profile.name,
            appVersion = profile.appVersion,
            maker = profile.maker,
            model = profile.model,
            curve = EqProfileCurve.Parametric(preamp, bands),
        )
        return SafeEq(safe, gainsLimited, source.size > kept.size, lowered, given, finalPeak)
    }

    /** The highest point (dB) of [bands] with [preampDb] in, over 20 Hz to 20 kHz and at each band's own centre. */
    fun peakDb(bands: List<ParametricBand>, preampDb: Double): Double {
        val active = bands.filter { it.enabled }
        if (active.isEmpty()) return preampDb
        val response = EqResponse(active, preampDb)
        var peak = Double.NEGATIVE_INFINITY
        for (f in EqResponse.logSpaced(GRID_POINTS, ProEq.MIN_FREQUENCY_HZ, ProEq.MAX_FREQUENCY_HZ)) {
            val g = response.magnitudeDb(f)
            if (g > peak) peak = g
        }
        for (b in active) {
            val g = response.magnitudeDb(b.frequencyHz)
            if (g > peak) peak = g
        }
        return peak
    }

    /** The preamp that brings a curve that peaks at [peak] (with [preamp] in) down to 0, rounded down to 0.1 dB with a little margin. */
    private fun lowered(preamp: Double, peak: Double): Double = floor((preamp - peak - 0.01) * 10.0) / 10.0

    private fun sameGain(a: Double, b: Double) = a.isFinite() && abs(a - b) < 1e-9
}
