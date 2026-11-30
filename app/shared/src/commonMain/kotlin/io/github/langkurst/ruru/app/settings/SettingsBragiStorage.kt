package io.github.langkurst.ruru.app.settings

import io.github.langkurst.ruru.vendors.bragi.BragiKeyStorage

/** The old home of the Skullcandy pairing keys (the settings store), read only to move them to the owner-only file and delete them here. */
class SettingsBragiStorage(private val store: SettingsStore) : BragiKeyStorage {
    override fun get(key: String): String? = store.getString(key)
    override fun put(key: String, value: String) = store.putString(key, value)
    override fun remove(key: String) = store.remove(key)
}
