package io.github.langkurst.ruru.app

import io.github.langkurst.ruru.app.night.NightHeadset
import io.github.langkurst.ruru.core.HeadphoneState
import io.github.langkurst.ruru.core.ListeningMode
import io.github.langkurst.ruru.core.ModeMeaning
import io.github.langkurst.ruru.core.ModeRef
import io.github.langkurst.ruru.core.ModeResolver
import io.github.langkurst.ruru.core.NoiseSettings
import io.github.langkurst.ruru.vendors.HeadsetCommand
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** What the corner of the screen says about a call, so a change nobody pressed a button for is never a surprise. */
sealed interface CallNotice {
    /** Voices are let in. [app] is the calling program's name when Ruru knows it, [now] the mode the headphones changed to and [before] the one they had. */
    data class Started(val app: String?, val now: ListeningMode, val before: ListeningMode) : CallNotice

    /** The call is over and the headphones are back in [now]. */
    data class Over(val now: ListeningMode) : CallNotice
}

/**
 * Lets voices in while the person is on a call: the headphones change to Aware when a call has gone on for [START_MS], and back to the
 * mode and noise level they had once it has been over for [END_MS]. A short gap (someone muting, a call moving between devices) changes
 * nothing.
 *
 * The person always wins. If they pick another mode during the call, or press the button in the notice ([putBack]), it stays, and nothing is
 * changed at the end. Headphones already in Aware, or with no such mode, are left alone.
 *
 * [caller] names the calling program, for the [notice]. It is asked once, when the headphones have changed.
 */
class CallVoices(private val headset: NightHeadset, private val caller: () -> String? = { null }) {
    /** What the headphones had before the call, the Aware slot they were changed to, and whether the person turned this call down. */
    private data class Held(val address: String?, val mode: Int, val noise: NoiseSettings?, val aware: Int, val declined: Boolean = false)

    private val held = MutableStateFlow<Held?>(null)
    private val said = MutableStateFlow<CallNotice?>(null)

    /** What to tell the person now, until [dismiss]. Null when there is nothing to say. */
    val notice: StateFlow<CallNotice?> = said.asStateFlow()

    fun dismiss() { said.value = null }

    /** The notice's button: the old mode comes back at once, and Ruru leaves the headphones alone for the rest of the call. */
    suspend fun putBack() {
        said.value = null
        val was = held.getAndUpdate { it?.copy(declined = true) } ?: return
        if (!was.declined) restore(was, back())
    }

    /** Runs for as long as Ruru does. [calls] says whether a call is on; it is also false while the switch is off. */
    suspend fun run(calls: Flow<Boolean>) {
        calls.distinctUntilChanged().collectLatest { on ->
            if (on) {
                delay(START_MS)
                begin()
            } else {
                delay(END_MS)
                end()
            }
        }
    }

    private suspend fun begin() {
        if (held.value != null) return // the same call, after a short gap
        // Headphones put on in the middle of a call get it too, as soon as their modes are read.
        val before = headset.headset.first(::ready)
        val aware = ModeResolver.slotFor(ModeRef(ModeMeaning.AWARE), before) ?: return
        val mode = before.currentModeIndex ?: return
        if (mode == aware) return
        // Kept before the change goes: a change can go through and still be reported as failed.
        held.value = Held(before.connection.deviceAddress, mode, before.noise, aware)
        if (!send(HeadsetCommand.SetMode(aware))) return
        said.value = CallNotice.Started(caller(), before.mode(aware) ?: return, before.mode(mode) ?: return)
    }

    private suspend fun end() {
        val was = held.value ?: return
        said.value = null // the call it speaks of is over
        val now = back()
        // Let go of before the change goes, so a call that starts meanwhile is a new one. Turned down by the person: nothing more to do.
        if (held.getAndUpdate { null }?.declined != false) return
        if (!restore(was, now)) return
        said.value = CallNotice.Over(headset.headset.first().mode(was.mode) ?: return)
    }

    /** The headphones once they can be changed, or null when they stayed away. */
    private suspend fun back(): HeadphoneState? = withTimeoutOrNull(AWAY_MS) { headset.headset.first(::ready) }

    /** Puts back what the headphones had. False when they are others [now], stayed away, or the person picked another mode. */
    private suspend fun restore(was: Held, now: HeadphoneState?): Boolean {
        if (now == null || now.connection.deviceAddress != was.address || now.currentModeIndex != was.aware) return false
        if (!send(HeadsetCommand.SetMode(was.mode))) return false
        // A noise level set by hand isn't part of the mode, so the mode alone wouldn't bring it back.
        val noise = was.noise ?: return true
        val after = headset.headset.first()
        if (after.capabilities.liveNoiseControl && after.currentModeIndex == was.mode && after.noise != noise) send(HeadsetCommand.SetNoise(noise))
        return true
    }

    private fun HeadphoneState.mode(index: Int) = modes.firstOrNull { it.index == index }

    /** Once more after a moment if the headphones refuse. A call that starts or ends meanwhile doesn't cut a change in half. */
    private suspend fun send(command: HeadsetCommand): Boolean {
        repeat(TRIES) { i ->
            if (i > 0) delay(RETRY_MS)
            if (withContext(NonCancellable) { headset.send(command) }) return true
        }
        return false
    }

    private fun ready(h: HeadphoneState) = h.isConnected && h.currentModeIndex != null && h.modes.any { it.isConfigured }

    companion object {
        const val START_MS = 700L
        const val END_MS = 2_500L
        const val RETRY_MS = 2_000L

        /** Headphones that come back later than this after a call keep the mode they have. */
        const val AWAY_MS = 600_000L
        private const val TRIES = 2
    }
}
