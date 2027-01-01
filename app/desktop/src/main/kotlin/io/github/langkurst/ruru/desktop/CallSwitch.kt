package io.github.langkurst.ruru.desktop

import io.github.langkurst.ruru.app.AppModel
import io.github.langkurst.ruru.app.CallVoices
import io.github.langkurst.ruru.app.CallVoicesPreference
import io.github.langkurst.ruru.platform.windows.WinCalls
import io.github.langkurst.ruru.ui.PlatformSwitch
import io.github.langkurst.ruru.ui.res.Res
import io.github.langkurst.ruru.ui.res.desktop_call_voices
import io.github.langkurst.ruru.ui.res.desktop_call_voices_hint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch

/**
 * "Let voices in during calls", a trial for Windows, off by default. While it is on, Ruru asks Windows twice a second whether a calling
 * program is using a microphone. While it is off, it asks nothing. Demo mode never follows a real call. [rules] also says what to tell the
 * person ([CallNoticeHost] shows it).
 */
internal class CallSwitch(private val model: AppModel, private val scope: CoroutineScope, private val preference: CallVoicesPreference = CallVoicesPreference()) {
    private val on = MutableStateFlow(preference.on)

    /** The calling program seen last, for the notice. Shown on this screen only. */
    @Volatile private var caller: String? = null
    val rules = CallVoices(model.nightHeadset()) { caller }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun start() {
        if (!available) return
        val calls = combine(on, model.controller) { on, controller -> on && !controller.demo }.flatMapLatest { if (it) watch() else flowOf(false) }
        scope.launch { rules.run(calls) }
        CallNoticeHost(rules, scope).start()
    }

    /** The switch in Settings, or null on systems the trial isn't made for. */
    fun switchOrNull(): PlatformSwitch? = if (!available) null else PlatformSwitch(
        label = Res.string.desktop_call_voices,
        hint = Res.string.desktop_call_voices_hint,
        isOn = { on.value },
        set = { value ->
            preference.on = value
            on.value = value
        },
    )

    private fun watch(): Flow<Boolean> = flow {
        while (true) {
            // No answer says nothing about the call, so what was known stays.
            WinCalls.callers()?.let { users ->
                if (users.isNotEmpty()) caller = users.firstNotNullOfOrNull(WinCalls::callName)
                emit(users.isNotEmpty())
            }
            delay(LOOK_MS)
        }
    }.flowOn(Dispatchers.IO)

    private companion object {
        const val LOOK_MS = 500L
        val available = System.getProperty("os.name").orEmpty().startsWith("Windows")
    }
}
