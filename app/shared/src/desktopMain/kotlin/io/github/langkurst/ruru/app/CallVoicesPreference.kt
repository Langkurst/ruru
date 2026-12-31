package io.github.langkurst.ruru.app

import java.util.prefs.Preferences

/** "Let voices in during calls": off unless the person turns it on. Kept per user with java.util.prefs. */
class CallVoicesPreference(private val prefs: Preferences? = PrefsRoot.node("calls")) {
    var on: Boolean
        get() = runCatching { prefs?.getBoolean(KEY, false) }.getOrNull() ?: false
        set(value) {
            runCatching { prefs?.putBoolean(KEY, value); prefs?.flush() }
        }

    private companion object {
        const val KEY = "letVoicesIn"
    }
}
