package io.github.langkurst.ruru.desktop

import io.github.langkurst.ruru.app.AppModel
import io.github.langkurst.ruru.app.SpokenBattery
import io.github.langkurst.ruru.app.SpokenBatteryPreference
import io.github.langkurst.ruru.app.eq.ApoRouting
import io.github.langkurst.ruru.app.eq.ChildProcess
import io.github.langkurst.ruru.app.eq.RegistryOutputs
import io.github.langkurst.ruru.platform.windows.WinVoice
import io.github.langkurst.ruru.ui.PlatformSwitch
import io.github.langkurst.ruru.ui.res.Res
import io.github.langkurst.ruru.ui.res.desktop_spoken_battery
import io.github.langkurst.ruru.ui.res.desktop_spoken_battery_hint
import io.github.langkurst.ruru.ui.resolve
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/**
 * Says the headphones' battery level and connected devices out loud, with the voice this computer already has: when they connect,
 * when the switch is turned on (so the person hears what it does), and from the tray menu. Off by default. Nothing goes online and
 * nothing is sent to the headphones except the sound.
 */
internal class BatteryVoice(private val model: AppModel, private val scope: CoroutineScope, private val preference: SpokenBatteryPreference = SpokenBatteryPreference()) {
    private val on = MutableStateFlow(preference.on)

    /** Whether the switch is on: the tray menu then has "Say battery level". */
    val enabled: StateFlow<Boolean> = on.asStateFlow()
    private val speaking = Mutex()

    @OptIn(ExperimentalCoroutinesApi::class)
    fun start() {
        scope.launch { SpokenBattery(isOn = { on.value }, say = ::say).run(model.controller.flatMapLatest { it.state }) }
    }

    /** Says it now. Silent when no headphones are connected. */
    fun sayNow() {
        val reading = SpokenBattery.Reading.of(model.controller.value.state.value) ?: return
        scope.launch { say(reading) }
    }

    /** The switch in Settings, or null on a computer without a voice (some Linux systems). */
    fun switchOrNull(): PlatformSwitch? = if (!ComputerVoice.available) null else PlatformSwitch(
        label = Res.string.desktop_spoken_battery,
        hint = Res.string.desktop_spoken_battery_hint,
        isOn = { on.value },
        set = { value ->
            preference.on = value
            on.value = value
            if (value) sayNow()
        },
    )

    /** One sentence at a time: a second one asked for while the first is being said is dropped. */
    private suspend fun say(reading: SpokenBattery.Reading) {
        if (!speaking.tryLock()) return
        try {
            val text = reading.words.resolve()
            withContext(Dispatchers.IO) { ComputerVoice.speak(text, reading.headphones) }
        } finally {
            speaking.unlock()
        }
    }
}

/** The voice this computer already has. */
internal object ComputerVoice {
    /** Whether the words were [said], and whether they went straight to the headphones' own output (false: the default output). */
    class Result(val said: Boolean, val toHeadphones: Boolean)

    /** Says [text] and returns when it is done. Blocks. */
    fun speak(text: String, headphones: String): Result = when {
        os.startsWith("Windows") -> {
            val output = ApoRouting.target(RegistryOutputs.outputs(), headphones)?.id
            val result = WinVoice.speak(text, endpoint = output, language = if (translated) null else WinVoice.ENGLISH)
            Result(result.said, result.atEndpoint)
        }
        os.startsWith("Mac") -> Result(ran("/usr/bin/say", text), false)
        else -> Result(ran("spd-say", "--wait", "--language", if (translated) Locale.getDefault().language else "en", text), false)
    }

    private fun ran(vararg command: String) = ChildProcess.run(command.toList(), timeoutMs = LONGEST_MS)?.exitCode == 0

    /** False when the app has no words in this computer's language, so the sentence is in English. */
    private val translated get() = Locale.getDefault().language in LANGUAGES

    val available: Boolean by lazy {
        os.startsWith("Windows") || os.startsWith("Mac") ||
            System.getenv("PATH").orEmpty().split(File.pathSeparator).any { it.isNotBlank() && File(it, "spd-say").canExecute() }
    }

    private const val LONGEST_MS = 20_000L
    private val LANGUAGES = setOf("en", "de", "es", "fr", "it", "ja", "ko", "nl", "pl", "pt", "zh")
}
