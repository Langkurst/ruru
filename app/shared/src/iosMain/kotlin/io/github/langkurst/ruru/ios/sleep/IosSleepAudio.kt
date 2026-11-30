package io.github.langkurst.ruru.ios.sleep

import io.github.langkurst.ruru.sleep.SleepAudioEngine
import io.github.langkurst.ruru.sleep.SleepAudioEvent
import io.github.langkurst.ruru.sleep.sound.ChannelMode
import io.github.langkurst.ruru.sleep.sound.SleepLoopRender
import io.github.langkurst.ruru.sleep.sound.SleepSounds
import io.github.langkurst.ruru.sleep.sound.SoundLayer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.get
import kotlinx.cinterop.set
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import platform.AVFAudio.AVAudioEngine
import platform.AVFAudio.AVAudioEngineConfigurationChangeNotification
import platform.AVFAudio.AVAudioFormat
import platform.AVFAudio.AVAudioPCMBuffer
import platform.AVFAudio.AVAudioPlayerNode
import platform.AVFAudio.AVAudioPlayerNodeBufferLoops
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryOptionMixWithOthers
import platform.AVFAudio.AVAudioSessionCategoryPlayback
import platform.AVFAudio.AVAudioSessionInterruptionNotification
import platform.AVFAudio.AVAudioSessionInterruptionOptionKey
import platform.AVFAudio.AVAudioSessionInterruptionOptionShouldResume
import platform.AVFAudio.AVAudioSessionInterruptionTypeBegan
import platform.AVFAudio.AVAudioSessionInterruptionTypeEnded
import platform.AVFAudio.AVAudioSessionInterruptionTypeKey
import platform.AVFAudio.AVAudioSessionRouteChangeNotification
import platform.AVFAudio.AVAudioSessionRouteChangeReasonKey
import platform.AVFAudio.AVAudioSessionRouteChangeReasonNewDeviceAvailable
import platform.AVFAudio.AVAudioSessionRouteChangeReasonOldDeviceUnavailable
import platform.AVFAudio.AVAudioSessionSetActiveOptionNotifyOthersOnDeactivation
import platform.AVFAudio.setActive
import platform.Foundation.NSNotification
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSNumber
import platform.Foundation.NSOperationQueue
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * The sleep sounds on an iPhone: an AVAudioEngine playing a pre-rendered loop of the mix
 * ([SleepLoopRender], 60 to 90 seconds, seamless). A looping buffer keeps playing with the screen
 * locked and the app in the background (the app's `audio` background mode), where a live render
 * callback on a Kotlin thread would be a risk. The level is the main mixer's output volume,
 * smoothed here, so the runner's fades never step.
 *
 * What the system does to the audio is handled here, not left to the Sleep screen:
 *  - a call, Siri or another app taking the audio pauses the sounds, and they resume when the
 *    system says they may ([SleepAudioEvent.INTERRUPTED] / [SleepAudioEvent.RESUMED]);
 *  - the earbuds or headphones going away stops the sounds rather than letting them play from the
 *    phone's speaker, and they come back with the earbuds ([SleepAudioEvent.OUTPUT_LOST]);
 *  - the engine's own configuration changes (a sample-rate switch on a new route) restart it.
 *
 * Other apps' audio keeps playing (mix with others); the iPhone's volume buttons stay the person's.
 */
@OptIn(ExperimentalForeignApi::class)
class IosSleepAudio(
    private val scope: CoroutineScope,
    private val recordings: IosRecordingLibrary? = null,
) : SleepAudioEngine {
    private val engine = AVAudioEngine()
    private val format = AVAudioFormat(standardFormatWithSampleRate = SleepSounds.SAMPLE_RATE.toDouble(), channels = 2u)
    private val sharedEvents = MutableSharedFlow<SleepAudioEvent>(extraBufferCapacity = 8)
    private val observers = ArrayList<Any>()

    private var voice: Voice? = null
    private var running = false
    private var heldBySystem = false
    private var outputLost = false

    private var targetGain = 0f
    private var currentGain = 0f
    private var smoothing: Job? = null

    override val events: Flow<SleepAudioEvent> = sharedEvents.asSharedFlow()

    private class Voice(val node: AVAudioPlayerNode)

    override suspend fun start(layers: List<SoundLayer>, channelMode: ChannelMode, seed: Long) {
        recordings?.let { SleepSounds.recordings = it }
        activateSession()
        engine.mainMixerNode.outputVolume = 0f
        currentGain = 0f
        targetGain = 0f
        val next = makeVoice(layers, channelMode, seed)
        next.node.volume = 1f
        voice = next
        startEngine()
        next.node.play()
        running = true
        observeSystem()
    }

    override suspend fun setLayers(layers: List<SoundLayer>, channelMode: ChannelMode, seed: Long) {
        if (!running) return start(layers, channelMode, seed)
        val old = voice
        val next = makeVoice(layers, channelMode, seed)
        next.node.volume = 0f
        voice = next
        next.node.play()
        // An equal-power cross-fade, so a change of mix never cuts and the loudness holds.
        val steps = CROSSFADE_MS / STEP_MS
        for (i in 1..steps) {
            val x = i.toDouble() / steps * PI / 2.0
            next.node.volume = sin(x).toFloat()
            old?.node?.volume = cos(x).toFloat()
            delay(STEP_MS.toLong())
        }
        old?.let { drop(it) }
    }

    override fun setGain(gain: Float) {
        targetGain = if (gain.isNaN()) 0f else gain.coerceIn(0f, 1f)
        if (smoothing?.isActive == true) return
        smoothing = scope.launch {
            while (abs(targetGain - currentGain) > EPSILON) {
                currentGain += (targetGain - currentGain) * SMOOTHING
                engine.mainMixerNode.outputVolume = currentGain
                delay(STEP_MS.toLong())
            }
            currentGain = targetGain
            engine.mainMixerNode.outputVolume = currentGain
        }
    }

    override fun stop() {
        smoothing?.cancel()
        smoothing = null
        running = false
        heldBySystem = false
        outputLost = false
        voice?.let { drop(it) }
        voice = null
        engine.stop()
        removeObservers()
        runCatching {
            AVAudioSession.sharedInstance().setActive(
                false,
                withOptions = AVAudioSessionSetActiveOptionNotifyOthersOnDeactivation,
                error = null,
            )
        }
    }

    // --- Building the sound ------------------------------------------------------------------

    private suspend fun makeVoice(layers: List<SoundLayer>, mode: ChannelMode, seed: Long): Voice {
        val lib = recordings
        val samples = withContext(Dispatchers.Default) {
            lib?.prepare(layers.map { it.id })
            val seconds = SleepLoopRender.loopSeconds(layers.any { lib?.ids?.contains(it.id) == true })
            SleepLoopRender.render(layers, mode, seed, seconds)
        }
        val frames = samples.size / 2
        val buffer = AVAudioPCMBuffer(pCMFormat = format, frameCapacity = frames.toUInt())
        buffer.frameLength = frames.toUInt()
        val channels = buffer.floatChannelData!!
        val left = channels[0]!!
        val right = channels[1]!!
        for (i in 0 until frames) {
            left[i] = samples[2 * i]
            right[i] = samples[2 * i + 1]
        }
        val node = AVAudioPlayerNode()
        engine.attachNode(node)
        engine.connect(node, to = engine.mainMixerNode, format = format)
        node.scheduleBuffer(buffer, atTime = null, options = AVAudioPlayerNodeBufferLoops, completionHandler = null)
        return Voice(node)
    }

    private fun drop(v: Voice) {
        v.node.stop()
        engine.detachNode(v.node)
    }

    private fun activateSession() {
        val session = AVAudioSession.sharedInstance()
        session.setCategory(AVAudioSessionCategoryPlayback, withOptions = AVAudioSessionCategoryOptionMixWithOthers, error = null)
        session.setActive(true, error = null)
    }

    private fun startEngine() {
        if (!engine.running) engine.prepare()
        if (!engine.running) engine.startAndReturnError(null)
    }

    // --- What the system does to the audio -----------------------------------------------------

    private fun observeSystem() {
        if (observers.isNotEmpty()) return
        val center = NSNotificationCenter.defaultCenter
        val main = NSOperationQueue.mainQueue
        observers += center.addObserverForName(AVAudioSessionInterruptionNotification, null, main) { onInterruption(it) }
        observers += center.addObserverForName(AVAudioSessionRouteChangeNotification, null, main) { onRouteChange(it) }
        observers += center.addObserverForName(AVAudioEngineConfigurationChangeNotification, engine, main) { onConfigurationChange() }
    }

    private fun removeObservers() {
        val center = NSNotificationCenter.defaultCenter
        observers.forEach { center.removeObserver(it) }
        observers.clear()
    }

    private fun onInterruption(n: NSNotification?) {
        val info = n?.userInfo ?: return
        when ((info[AVAudioSessionInterruptionTypeKey] as? NSNumber)?.unsignedIntegerValue) {
            AVAudioSessionInterruptionTypeBegan -> {
                heldBySystem = true
                sharedEvents.tryEmit(SleepAudioEvent.INTERRUPTED)
            }
            AVAudioSessionInterruptionTypeEnded -> {
                val options = (info[AVAudioSessionInterruptionOptionKey] as? NSNumber)?.unsignedIntegerValue ?: 0uL
                val mayResume = options and AVAudioSessionInterruptionOptionShouldResume != 0uL
                heldBySystem = false
                if (mayResume && running && !outputLost) resume(SleepAudioEvent.RESUMED)
            }
        }
    }

    private fun onRouteChange(n: NSNotification?) {
        if (!running) return
        val reason = (n?.userInfo?.get(AVAudioSessionRouteChangeReasonKey) as? NSNumber)?.unsignedIntegerValue
        when (reason) {
            AVAudioSessionRouteChangeReasonOldDeviceUnavailable -> {
                // The earbuds went away: stop here, or the sounds would come out of the phone's speaker.
                outputLost = true
                voice?.node?.pause()
                sharedEvents.tryEmit(SleepAudioEvent.OUTPUT_LOST)
            }
            AVAudioSessionRouteChangeReasonNewDeviceAvailable -> {
                if (outputLost && !heldBySystem) {
                    outputLost = false
                    resume(SleepAudioEvent.RESUMED)
                }
            }
        }
    }

    private fun onConfigurationChange() {
        if (!running || heldBySystem || outputLost) return
        resume(null)
    }

    private fun resume(event: SleepAudioEvent?) {
        runCatching {
            activateSession()
            engine.startAndReturnError(null)
            voice?.node?.play()
        }
        if (event != null) sharedEvents.tryEmit(event)
    }

    private companion object {
        const val CROSSFADE_MS = 1_500
        const val STEP_MS = 50
        const val SMOOTHING = 0.15f
        const val EPSILON = 1e-4f
    }
}
