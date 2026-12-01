package io.github.langkurst.ruru.ios.sleep

import io.github.langkurst.ruru.sleep.sound.BundledRecordings
import kotlinx.coroutines.CoroutineScope

/**
 * Everything Sleep needs on an iPhone, built once: the sound output, the recordings it plays and
 * the alarm scheduling. The Sleep tab's iOS side takes these from [IosSleepServices.shared]
 * (see MainViewController, which creates them with the app's scope).
 */
class IosSleepServices(scope: CoroutineScope) {
    val recordings = IosRecordingLibrary(RECORDED_IDS)
    val audio = IosSleepAudio(scope, recordings)
    val alarms = IosSleepAlarms(scope)

    companion object {
        /**
         * The sounds that have a bundled recording (`files/sleep/<id>.m4a`): nature and home sounds, and
         * the birdsong alarm. The rest are synthesised. Matches tools/sleep-sounds/sources.json.
         */
        val RECORDED_IDS: Set<String> = BundledRecordings.IDS

        var shared: IosSleepServices? = null
            private set

        fun create(scope: CoroutineScope): IosSleepServices = shared ?: IosSleepServices(scope).also { shared = it }
    }
}
