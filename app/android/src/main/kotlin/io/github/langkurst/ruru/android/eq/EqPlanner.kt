package io.github.langkurst.ruru.android.eq

import io.github.langkurst.ruru.dsp.DynamicsProcessingPlan
import io.github.langkurst.ruru.dsp.EqSafety
import io.github.langkurst.ruru.dsp.ProEqState

/** Produces a plan for whatever band count the phone ended up accepting. */
fun interface Planner {
    fun plan(bandCount: Int): DynamicsProcessingPlan.Plan
}

/** Turns what the Equaliser page edits into what Android's DynamicsProcessing is told. Pure. */
object EqPlanner {
    /**
     * The plan for [state]: the bands that are switched on, the preamp the limiter allows
     * ([ProEqState.effectivePreampDb]) as the effect's input gain, and the limiter on or off. Ruru has no
     * loudness boost, so that part of the plan is 0.
     *
     * Last of all the curve goes through the same rule as every imported profile ([EqSafety.limit]): its true peak may sit
     * at most [EqSafety.LIMITER_CEILING_DB] above 0 with the limiter on (what the limiter is tuned to hold) and at most 0
     * with it off. An ordinary curve is untouched; one saved before that rule existed, or a pile of resonant bands, has its
     * preamp lowered and, past the -30 dB floor, every gain scaled towards 0. A curve it still cannot hold runs flat.
     */
    fun planner(state: ProEqState, sampleRate: Int): Planner {
        val limiter = state.limiterEnabled
        val safe = EqSafety.limit(state.outputBands(), state.effectivePreampDb(), if (limiter) EqSafety.LIMITER_CEILING_DB else EqSafety.MAX_PEAK_DB)
        val bands = if (safe.safe) safe.bands else emptyList()
        val preamp = if (safe.safe) safe.preampDb else 0.0
        return Planner { n -> DynamicsProcessingPlan.plan(bands, preamp, 0.0, limiter, n, sampleRate) }
    }
}
