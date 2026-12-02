package io.github.langkurst.ruru.dsp

import kotlin.math.exp
import kotlin.math.ln

/**
 * The easing between two equaliser shapes (an import): pure maths, so the page only has to feed it the time.
 * [ease] turns elapsed time into progress (ease-out, [DURATION_MS] long); [between] gives the state to draw
 * at that progress. The sound itself changes at once; only the picture and the sliders ease.
 */
object EqMorph {
    const val DURATION_MS = 350

    /** Ease-out (cubic) progress for [elapsedMs] since the start: 0 at the start, 1 from [durationMs] on, steepest at the start. */
    fun ease(elapsedMs: Double, durationMs: Int = DURATION_MS): Double {
        if (durationMs <= 0) return 1.0
        val t = (elapsedMs / durationMs).coerceIn(0.0, 1.0)
        val u = 1.0 - t
        return 1.0 - u * u * u
    }

    /**
     * The state [eased] (0 to 1) of the way from [from] to [to]. At 0 the curve and sliders are [from]'s; at 1 (or more) the
     * result is exactly [to]. Gains, preamp and graphic sliders move in a straight line; frequency and Q move in a straight line
     * on their log scale. Bands are paired by position: a band only [to] has grows from 0 dB, a band only [from] has fades to 0 dB
     * and is gone at the end. Everything that is not a number (the mode, the on/off switch, the preset) is [to]'s.
     */
    fun between(from: ProEqState, to: ProEqState, eased: Double): ProEqState {
        if (eased >= 1.0) return to
        val p = eased.coerceIn(0.0, 1.0)
        val fromGraphic = graphicGains(from)
        val toGraphic = graphicGains(to)
        val gains = List(ProEq.GRAPHIC_BAND_COUNT) { i -> lerp(fromGraphic[i], toGraphic[i], p) }
        val a = from.activeBands()
        val b = to.activeBands()
        val bands = List(maxOf(a.size, b.size)) { i ->
            val x = a.getOrNull(i)
            val y = b.getOrNull(i)
            when {
                x != null && y != null -> ParametricBand(
                    frequencyHz = logLerp(x.frequencyHz, y.frequencyHz, p),
                    gainDb = lerp(x.gainDb, y.gainDb, p),
                    q = logLerp(x.q, y.q, p),
                    type = if (p < 0.5) x.type else y.type,
                    enabled = y.enabled,
                )
                y != null -> y.copy(gainDb = lerp(0.0, y.gainDb, p))
                else -> x!!.copy(gainDb = lerp(x.gainDb, 0.0, p))
            }
        }
        return to.copy(
            graphicGainsDb = gains,
            bands = if (to.mode == ProEqMode.PARAMETRIC) bands else to.bands,
            preampDb = lerp(from.effectivePreampDb(), to.effectivePreampDb(), p),
            autoPreamp = false,
        )
    }

    /** The ten graphic sliders of [s]: its own in the graphic editor, else read off its curve (so a change of editor still moves smoothly). */
    private fun graphicGains(s: ProEqState): List<Double> {
        if (s.mode == ProEqMode.GRAPHIC10) return ProEq.fitGains(s.graphicGainsDb)
        val r = EqResponse(s.outputBands())
        return ProEq.GRAPHIC_FREQUENCIES_HZ.map { ProEq.clampGain(r.bandsOnlyDb(it)) }
    }

    private fun lerp(a: Double, b: Double, t: Double) = a + (b - a) * t

    private fun logLerp(a: Double, b: Double, t: Double) = exp(lerp(ln(a), ln(b), t))
}
