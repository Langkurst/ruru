package io.github.langkurst.ruru.ios.sleep

import io.github.langkurst.ruru.app.HeadsetController
import io.github.langkurst.ruru.app.settings.SettingsStore
import io.github.langkurst.ruru.app.sleep.NightHeadset
import io.github.langkurst.ruru.app.sleep.SleepEngine
import io.github.langkurst.ruru.sleep.AlarmReliability
import io.github.langkurst.ruru.sleep.OnceAlarmRules
import io.github.langkurst.ruru.sleep.SleepAlarm
import io.github.langkurst.ruru.sleep.SleepAudioEngine
import io.github.langkurst.ruru.sleep.SleepAudioRunner
import io.github.langkurst.ruru.sleep.SleepNote
import io.github.langkurst.ruru.sleep.SleepPlan
import io.github.langkurst.ruru.sleep.SleepSessionState
import io.github.langkurst.ruru.sleep.SleepSessions
import io.github.langkurst.ruru.sleep.SleepTimeline
import io.github.langkurst.ruru.sleep.sound.ChannelMode
import io.github.langkurst.ruru.sleep.sound.FadeCurve
import io.github.langkurst.ruru.sleep.sound.SoundLayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone
import kotlin.time.Clock

/**
 * The Sleep tab's [SleepEngine] on an iPhone. A night is a coroutine on the app's scope: it plays the mix through
 * [IosSleepAudio] (the app's `audio` background mode keeps it going with the screen locked), changes the
 * headphones for the night and puts them back ([NightHeadset], the same steps as Android), and ends at the
 * timeline's end, which "+N min" moves.
 *
 * Wake alarms are not rung by Ruru: the system rings them (AlarmKit, or a notification before iOS 26.1), so a
 * closed or locked app still wakes the person. No alarm is ever "Ringing" inside Ruru, which makes [stopAlarm]
 * and [snoozeAlarm] unused here.
 */
class IosSleepEngine(
    private val scope: CoroutineScope,
    private val services: IosSleepServices,
    private val headset: NightHeadset,
    private val settings: SettingsStore,
    private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() },
    private val zone: () -> TimeZone = { TimeZone.currentSystemDefault() },
) : SleepEngine {
    private val sessionFlow = MutableStateFlow<SleepSessionState>(SleepSessionState.Idle)
    private val allowedFlow = MutableStateFlow(true)

    override val session: StateFlow<SleepSessionState> = sessionFlow.asStateFlow()
    override val notes: StateFlow<List<SleepNote>> = headset.notes

    /** False when the person said no to alarms (the tab then says an alarm that is switched on waits). */
    override val alarmsAllowed: StateFlow<Boolean> = allowedFlow.asStateFlow()

    override val alarmReliability: AlarmReliability get() = services.alarms.reliability

    /** Switches an alarm off in the saved list; the Sleep tab's model supplies it. A once-only alarm that has rung is switched off through it. */
    var switchOff: (String) -> Unit = {}

    private var night: Job? = null
    private var generation = 0
    private var asked = false

    /** [stop]'s short fade: 1 normally, ramping to 0 over [STOP_FADE_MS]. It scales whatever level the night's timeline asks for, so the fade starts from where the sound is. */
    private var stopGain = 1f
    private var stopFade: Job? = null
    private val fadedAudio = object : SleepAudioEngine {
        override val events get() = services.audio.events
        override suspend fun start(layers: List<SoundLayer>, channelMode: ChannelMode, seed: Long) = services.audio.start(layers, channelMode, seed)
        override suspend fun setLayers(layers: List<SoundLayer>, channelMode: ChannelMode, seed: Long) = services.audio.setLayers(layers, channelMode, seed)
        override fun setGain(gain: Float) = services.audio.setGain(gain * stopGain)
        override fun stop() = services.audio.stop()
    }

    override fun start(plan: SleepPlan) {
        if (sessionFlow.value !is SleepSessionState.Idle) return
        val running = SleepSessions.start(plan, now())
        val mine = ++generation
        sessionFlow.value = running
        // A night that is still putting the headphones back finishes first.
        val previous = night
        night = scope.launch {
            previous?.join()
            var byPerson = true
            try {
                headset.clearNotes()
                // Not cancellable: a Stop mid-step would skip saving what to put back, and the headphones would stay changed.
                withContext(NonCancellable) { headset.begin(running.plan) }
                coroutineScope {
                    // The runner returns at the timeline's end (or at once when no sound is chosen); the loop keeps the timer going either way.
                    launch { SleepAudioRunner(fadedAudio, now).run(running.plan, ::timeline, seed = now()) }
                    while (now() < timeline().endsAtMillis) {
                        val s = sessionFlow.value
                        if (SleepSessions.noiseOffDue(s, now())) {
                            sessionFlow.value = SleepSessions.noiseOffHappened(s)
                            withContext(NonCancellable) { headset.noiseOffNow() }
                        }
                        delay(TICK_MS)
                    }
                    byPerson = false
                }
            } finally {
                // The next night waits for this one, so it always starts at full level.
                stopFade?.cancel()
                stopFade = null
                stopGain = 1f
                // A night started again right after Stop owns the state now; this one must not clear it.
                if (generation == mine) sessionFlow.value = SleepSessionState.Idle
                // Also when the person stopped it: the settings the night changed go back either way.
                withContext(NonCancellable) { headset.end(running.plan, byPerson) }
            }
        }
    }

    /** The running night's timeline; an ended one reads as over. */
    private fun timeline(): SleepTimeline = (sessionFlow.value as? SleepSessionState.Running)?.timeline ?: SleepTimeline(0L, 0L, 0L, null)

    /**
     * Ends the night with a short fade, as Android does, so a Stop is not a click. The Sleep tab goes idle at once;
     * the sounds fade over [STOP_FADE_MS] ([FadeCurve]), then the night is cancelled, which stops them and puts the
     * headphones back. A second Stop during the fade cuts it short.
     */
    override fun stop() {
        val wasRunning = sessionFlow.value is SleepSessionState.Running
        sessionFlow.value = SleepSessionState.Idle
        val current = night
        if (!wasRunning || stopFade != null || current == null) {
            stopFade?.cancel()
            current?.cancel()
            return
        }
        stopFade = scope.launch {
            val from = now()
            while (true) {
                val elapsed = now() - from
                stopGain = FadeCurve.fadeOut(elapsed, STOP_FADE_MS)
                if (elapsed >= STOP_FADE_MS) break
                delay(FADE_TICK_MS)
            }
            current.cancel()
        }
    }

    override fun extend(minutes: Int) {
        sessionFlow.value = SleepSessions.extend(sessionFlow.value, minutes, now())
    }

    override fun stopAlarm() = Unit

    override fun snoozeAlarm() = Unit

    override fun alarmsChanged(alarms: List<SleepAlarm>) {
        // The system rang a once-only alarm while Ruru was closed: it is switched off, not armed for tomorrow.
        val rung = OnceAlarmRules.expired(alarms, OnceAlarmRules.decode(settings.getString(OnceAlarmRules.KEY)), now())
        val live = if (rung.isEmpty()) alarms else alarms.map { if (it.id in rung) it.copy(enabled = false) else it }
        val arm = {
            val armed = OnceAlarmRules.encode(OnceAlarmRules.armedNow(live, now(), zone()))
            if (armed != settings.getString(OnceAlarmRules.KEY)) settings.putString(OnceAlarmRules.KEY, armed)
            services.alarms.rearm(live, now(), zone(), done = { ok -> allowedFlow.value = ok })
        }
        if (asked || live.none { it.enabled }) {
            arm()
        } else {
            // The first enabled alarm asks for the system's permission (the system remembers the answer).
            asked = true
            services.alarms.requestPermission { granted ->
                allowedFlow.value = granted
                if (granted) arm()
            }
        }
        for (id in rung) switchOff(id)
    }

    override fun openAlarmAccess() = Unit

    /** Puts back what a night changed once the headphones are connected and read (also when Ruru was closed during the night). */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun restoreWhenConnected(controllers: Flow<HeadsetController>) {
        scope.launch {
            controllers.flatMapLatest { it.state }.collect { headset.restoreWhenReady(sessionFlow.value is SleepSessionState.Running) }
        }
    }

    private companion object {
        const val TICK_MS = 500L
        const val STOP_FADE_MS = 2_000L
        const val FADE_TICK_MS = 50L
    }
}
