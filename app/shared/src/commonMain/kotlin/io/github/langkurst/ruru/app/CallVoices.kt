package io.github.langkurst.ruru.app

import io.github.langkurst.ruru.app.night.NightHeadset
import io.github.langkurst.ruru.core.HeadphoneState
import io.github.langkurst.ruru.core.ModeMeaning
import io.github.langkurst.ruru.core.ModeRef
import io.github.langkurst.ruru.core.ModeResolver
import io.github.langkurst.ruru.core.NoiseSettings
import io.github.langkurst.ruru.vendors.HeadsetCommand
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Lets voices in while the person is on a call: the headphones change to Aware when a call has gone on for [START_MS], and back to the
 * mode and noise level they had once it has been over for [END_MS]. A short gap (someone muting, a call moving between devices) changes
 * nothing.
 *
 * The person always wins. If they pick another mode during the call, it stays, and nothing is put back at the end. Headphones already in
 * Aware, or with no such mode, are left alone.
 */
class CallVoices(private val headset: NightHeadset) {
    /** What the headphones had before the call, and the Aware slot they were changed to. */
    private data class Held(val address: String?, val mode: Int, val noise: NoiseSettings?, val aware: Int)

    private var held: Held? = null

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
        if (held != null) return // the same call, after a short gap
        // Headphones put on in the middle of a call get it too, as soon as their modes are read.
        val before = headset.headset.first(::ready)
        val aware = ModeResolver.slotFor(ModeRef(ModeMeaning.AWARE), before) ?: return
        val mode = before.currentModeIndex ?: return
        if (mode == aware) return
        // Kept before the change goes: a change can go through and still be reported as failed.
        held = Held(before.connection.deviceAddress, mode, before.noise, aware)
        send(HeadsetCommand.SetMode(aware))
    }

    private suspend fun end() {
        val was = held ?: return
        val now = withTimeoutOrNull(AWAY_MS) { headset.headset.first(::ready) }
        held = null
        if (now == null || now.connection.deviceAddress != was.address || now.currentModeIndex != was.aware) return
        if (!send(HeadsetCommand.SetMode(was.mode))) return
        // A noise level set by hand isn't part of the mode, so the mode alone wouldn't bring it back.
        val noise = was.noise ?: return
        val after = headset.headset.first()
        if (after.capabilities.liveNoiseControl && after.currentModeIndex == was.mode && after.noise != noise) send(HeadsetCommand.SetNoise(noise))
    }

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
        const val START_MS = 2_000L
        const val END_MS = 6_000L
        const val RETRY_MS = 2_000L

        /** Headphones that come back later than this after a call keep the mode they have. */
        const val AWAY_MS = 600_000L
        private const val TRIES = 2
    }
}
