package io.github.langkurst.ruru.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.prefs.Preferences

/** "Mini player when minimised": off until the person turns it on. Kept per user with java.util.prefs. */
class MiniPlayerPreference(private val prefs: Preferences? = PrefsRoot.node("mini")) {
    var on: Boolean
        get() = runCatching { prefs?.getBoolean(KEY, false) }.getOrNull() ?: false
        set(value) {
            runCatching { prefs?.putBoolean(KEY, value); prefs?.flush() }
        }

    private companion object {
        const val KEY = "miniPlayer"
    }
}
