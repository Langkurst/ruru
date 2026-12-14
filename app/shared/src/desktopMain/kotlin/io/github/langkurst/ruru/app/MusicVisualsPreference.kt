package io.github.langkurst.ruru.app

import java.util.prefs.Preferences

/** "Music visuals": off unless the person turns it on. Kept per user with java.util.prefs. */
class MusicVisualsPreference(private val prefs: Preferences? = PrefsRoot.node("music")) {
    var on: Boolean
        get() = runCatching { prefs?.getBoolean(KEY, false) }.getOrNull() ?: false
        set(value) {
            runCatching { prefs?.putBoolean(KEY, value); prefs?.flush() }
        }

    private companion object {
        const val KEY = "musicVisuals"
    }
}
