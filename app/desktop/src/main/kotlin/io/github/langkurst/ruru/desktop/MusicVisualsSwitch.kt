package io.github.langkurst.ruru.desktop

import io.github.langkurst.ruru.app.MusicVisualsPreference
import io.github.langkurst.ruru.ui.MusicVisuals
import io.github.langkurst.ruru.ui.PlatformSwitch
import io.github.langkurst.ruru.ui.res.Res
import io.github.langkurst.ruru.ui.res.desktop_music_visuals
import io.github.langkurst.ruru.ui.res.desktop_music_visuals_hint

/** The "Music visuals" switch. Off by default; the choice is read once at start and kept when changed. */
internal fun musicVisualsSwitch(preference: MusicVisualsPreference): PlatformSwitch {
    MusicVisuals.enabled = preference.on
    return PlatformSwitch(
        label = Res.string.desktop_music_visuals,
        hint = Res.string.desktop_music_visuals_hint,
        isOn = { MusicVisuals.enabled },
        set = { on ->
            MusicVisuals.enabled = on
            preference.on = on
        },
    )
}
