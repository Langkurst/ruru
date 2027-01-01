package io.github.langkurst.ruru.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.langkurst.ruru.app.MiniPlayerPreference
import io.github.langkurst.ruru.ui.PlatformSwitch
import io.github.langkurst.ruru.ui.res.Res
import io.github.langkurst.ruru.ui.res.desktop_mini_player
import io.github.langkurst.ruru.ui.res.desktop_mini_player_hint

/** Whether the mini player shows while the window is minimised. Off by default; the choice is kept. */
internal object MiniPlayerSetting {
    private val preference = MiniPlayerPreference()
    var on by mutableStateOf(preference.on)
        private set

    val switch = PlatformSwitch(
        label = Res.string.desktop_mini_player,
        hint = Res.string.desktop_mini_player_hint,
        isOn = { on },
        set = { value ->
            on = value
            preference.on = value
        },
    )
}
