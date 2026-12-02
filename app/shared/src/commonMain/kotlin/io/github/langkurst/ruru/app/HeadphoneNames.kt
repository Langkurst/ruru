package io.github.langkurst.ruru.app

import io.github.langkurst.ruru.app.settings.SettingsStore
import io.github.langkurst.ruru.app.settings.createSettingsStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The names a person has given their headsets in Ruru, kept per headset key and never per address.
 * The key comes from the headset's cleaned Bluetooth name, else its model name, so it is the same
 * whether the system calls it "LE-WH-1000XM5" or "WH-1000XM5", and no address is ever stored.
 * The naming rule itself is [HeadphoneNaming]; this only holds the person's choice on top of it.
 */
class HeadphoneNames(private val store: SettingsStore) {
    private val revision = MutableStateFlow(0)

    /** Counts up whenever a name is set or cleared, so a screen that reads it redraws. */
    val changes: StateFlow<Int> = revision

    /** The key for the headset in [state], or null when it has neither a usable Bluetooth name nor a model name. */
    fun keyOf(state: AppState): String? {
        val h = state.headset
        val bluetooth = h.info?.customName?.takeIf { it.isNotBlank() } ?: h.connection.deviceName ?: (state.phase as? Phase.Connecting)?.name
        return keyOf(bluetooth, h.info?.modelName)
    }

    fun keyOf(bluetoothName: String?, modelName: String?): String? =
        simplify(HeadphoneNaming.clean(bluetoothName)) ?: simplify(modelName)?.let { "model $it" }

    /** The person's name for the headset with [key], or null. */
    fun renameOf(key: String?): String? =
        key?.let { HeadphoneNaming.cleanRename(store.getString(PREFIX + it)) }

    /** Saves [name] for [key]; a blank [name] goes back to the automatic name. Does nothing without a key. */
    fun rename(key: String?, name: String?) {
        if (key == null) return
        val clean = HeadphoneNaming.cleanRename(name)
        if (clean == null) store.remove(PREFIX + key) else store.putString(PREFIX + key, clean)
        revision.value++
    }

    /** The name to show for the headset in [state]: the person's own, else the automatic one. */
    fun displayName(state: AppState): String = HeadphoneNaming.display(state, renameOf(keyOf(state)))

    private fun simplify(text: String?): String? {
        val s = (text ?: "").lowercase().map { if (it.isLetterOrDigit()) it else ' ' }.joinToString("").trim().replace(Regex(" +"), " ")
        return s.take(MAX_KEY).trim().takeIf { it.isNotEmpty() }
    }

    companion object {
        const val PREFIX = "headphone.name."

        /** java.util.prefs keeps keys to 80 characters. */
        private const val MAX_KEY = 50

        /** The one the app shares; screens that were not given one use it. */
        val shared: HeadphoneNames by lazy { HeadphoneNames(createSettingsStore()) }
    }
}
