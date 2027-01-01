package io.github.langkurst.ruru.app.eq

import io.github.langkurst.ruru.app.settings.SettingsStore
import io.github.langkurst.ruru.core.HeadphoneEq
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** A library setting playing through the headphones' own bass, mid and treble. */
data class DeviceHearingUi(
    /** The row's code, so the page can mark the row that is being heard. */
    val code: String,
    val title: String,
    val secondsLeft: Int,
    /** What the headphones are set to while it plays. */
    val trial: HeadphoneEq,
    /** What they were set to before, and go back to. */
    val before: HeadphoneEq,
)

/** A setting that has just ended: the headphones were told to go back to [before], and report [trial] until they have answered. */
data class HearingReturn(val before: HeadphoneEq, val trial: HeadphoneEq)

/**
 * Hearing a library setting where the full equaliser cannot play it: the headphones' own bass, mid and treble are set to the closest
 * match for [ms] (30 seconds) and then put back. It sends only the equaliser command the Sound page's sliders send, changes that one
 * setting, and always returns it: on [putBack], when the time runs out, and when the page is left ([stop]). [keep] leaves the new values in.
 *
 * While a setting plays, the values from before are also kept in the settings. If the app is closed or the headphones drop part way
 * ([lost]), [recover] puts them back the next time the Library page meets the headphones with the trial values still in; if they
 * were changed in between, it leaves them alone.
 *
 * Every call comes from the page (the main thread) and the timer runs in [scope], which is the page's own.
 */
class LibraryHearing(
    private val settings: SettingsStore,
    private val scope: CoroutineScope,
    private val ms: Long = HEAR_MS,
    private val tickMs: Long = 1_000,
) {
    private val current = MutableStateFlow<DeviceHearingUi?>(null)
    val ui: StateFlow<DeviceHearingUi?> = current
    private val ending = MutableStateFlow<HearingReturn?>(null)
    val returning: StateFlow<HearingReturn?> = ending
    private var job: Job? = null
    private var send: ((HeadphoneEq) -> Unit)? = null

    /**
     * Play [trial] for the row with [code]. [now] is what the headphones are set to; a second setting started while one plays keeps the
     * values from before the first, so Put mine back always returns the person's own sound. So does one started just after another ended,
     * while the headphones still report that one's values. [send] writes to the headphones.
     */
    fun start(code: String, title: String, trial: HeadphoneEq, now: HeadphoneEq, send: (HeadphoneEq) -> Unit) {
        val before = own(now, current.value, ending.value)
        ending.value = null
        job?.cancel()
        this.send = send
        settings.putString(KEY, encode(before, trial))
        current.value = DeviceHearingUi(code, title, secondsFor(ms), trial, before)
        send(trial)
        job = scope.launch {
            var left = ms
            while (left > 0) {
                val step = minOf(tickMs, left)
                delay(step)
                left -= step
                if (left > 0) current.update { it?.copy(secondsLeft = secondsFor(left)) }
            }
            job = null
            end(restore = true)
        }
    }

    /** The person's own sound comes back and nothing is kept. */
    fun putBack() {
        end(restore = true)
    }

    /** The trial values stay in the headphones. Returns what was playing, or null when nothing was. */
    fun keep(): DeviceHearingUi? = end(restore = false)

    /** The page is going away: the same as [putBack]. */
    fun stop() {
        end(restore = true)
    }

    /** The headphones dropped while a setting played: nothing can be sent now, so the values from before stay remembered for [recover]. */
    fun lost() {
        if (current.value == null) return
        job?.cancel()
        job = null
        send = null
        current.value = null
    }

    /**
     * Called when the Library page meets connected headphones set to [now]: if a trial was cut short and its values are still in,
     * the values from before are sent with [send]. Anything else (a change made since, or nothing remembered) sends nothing.
     */
    fun recover(now: HeadphoneEq, send: (HeadphoneEq) -> Unit) {
        if (current.value != null) return
        val (before, trial) = decode(settings.getString(KEY)) ?: return
        settings.remove(KEY)
        if (now == trial && before != trial) {
            awaitAnswer(before, trial)
            send(before)
        }
    }

    /** Until the headphones answer, or [ANSWER_MS] pass: ones that refuse keep the trial values, and after this the page says so. */
    private fun awaitAnswer(before: HeadphoneEq, trial: HeadphoneEq) {
        val back = HearingReturn(before, trial)
        ending.value = back
        scope.launch {
            delay(ANSWER_MS)
            ending.compareAndSet(back, null)
        }
    }

    private fun end(restore: Boolean): DeviceHearingUi? {
        val was = current.value ?: return null
        job?.cancel()
        job = null
        if (restore && was.before != was.trial) awaitAnswer(was.before, was.trial)
        current.value = null
        settings.remove(KEY)
        if (restore && was.before != was.trial) send?.invoke(was.before)
        send = null
        return was
    }

    private fun secondsFor(left: Long): Int = ((left + 999) / 1000).toInt()

    companion object {
        /** How long a setting plays before the person's own sound comes back. The same as the full equaliser's trial. */
        const val HEAR_MS = 30_000L
        internal const val KEY = "library.hearing"

        /** How long the headphones get to answer that they are back on the person's own values. */
        internal const val ANSWER_MS = 4_000L

        /** The person's own values when the headphones report [now], while a setting plays and until the headphones have answered after it. */
        fun own(now: HeadphoneEq, playing: DeviceHearingUi?, returning: HearingReturn?): HeadphoneEq =
            playing?.before ?: returning?.takeIf { it.trial == now }?.before ?: now

        internal fun encode(before: HeadphoneEq, trial: HeadphoneEq): String =
            listOf(before.bass, before.mid, before.treble, trial.bass, trial.mid, trial.treble).joinToString(",")

        /** The remembered values from before and the trial's, or null when nothing (or nothing readable) is remembered. */
        internal fun decode(text: String?): Pair<HeadphoneEq, HeadphoneEq>? {
            val v = text?.split(',')?.map { it.trim().toIntOrNull() ?: return null } ?: return null
            if (v.size != 6 || v.any { it !in -10..10 }) return null
            return HeadphoneEq(v[0], v[1], v[2]) to HeadphoneEq(v[3], v[4], v[5])
        }

        /** The headphones' own three values that come closest to a library row's curve, inside what these headphones allow; null when the code cannot be read. */
        fun closestOwn(code: String, range: IntRange): HeadphoneEq? {
            val profile = (io.github.langkurst.ruru.dsp.EqProfileCodec.parse(code) as? io.github.langkurst.ruru.dsp.EqProfileParse.Ok)?.profile ?: return null
            val (bass, mid, treble) = profile.deviceValues()
            return HeadphoneEq(bass.coerceIn(range), mid.coerceIn(range), treble.coerceIn(range))
        }
    }
}
