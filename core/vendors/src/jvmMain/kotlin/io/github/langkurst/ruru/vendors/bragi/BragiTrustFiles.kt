package io.github.langkurst.ruru.vendors.bragi

import java.io.File

/**
 * Where the Skullcandy pairing keys live: one owner-only file, [FILE_NAME], in a `trust` folder inside the
 * person's own app-data folder (the private key is in it, so it is never in the settings store, a backup or a log).
 */
object BragiTrustFiles {
    const val FILE_NAME = "bragi-trust.txt"

    /**
     * The folder for the pairing keys on this desktop: Windows `%LOCALAPPDATA%\Ruru\trust`, macOS
     * `~/Library/Application Support/Ruru/trust`, Linux `$XDG_DATA_HOME/ruru/trust` (else `~/.local/share/ruru/trust`).
     * A test copy sets `RURU_TRUST_DIR` to keep its keys apart from the installed Ruru's.
     */
    fun desktopDir(
        os: String = System.getProperty("os.name").orEmpty(),
        env: (String) -> String? = System::getenv,
        home: String = System.getProperty("user.home").orEmpty(),
    ): File {
        env("RURU_TRUST_DIR")?.takeIf { it.isNotBlank() }?.let { return File(it) }
        return when {
            os.startsWith("Windows") -> File(env("LOCALAPPDATA")?.takeIf { it.isNotBlank() } ?: File(home, "AppData/Local").path, "Ruru/trust")
            os.startsWith("Mac") -> File(home, "Library/Application Support/Ruru/trust")
            else -> File(env("XDG_DATA_HOME")?.takeIf { it.isNotBlank() } ?: File(home, ".local/share").path, "ruru/trust")
        }
    }

    /**
     * The file store in [dir], after moving over any pairing that an earlier build kept in [legacy] (the settings store):
     * the identity and trusted servers are written to the file first, and only then deleted from the settings, so a
     * failed move loses nothing. Nothing is created in [dir] when there is nothing to move and nothing paired yet.
     */
    fun open(dir: File, legacy: BragiKeyStorage?): FileBragiTrustStore {
        val store = FileBragiTrustStore(File(dir, FILE_NAME))
        if (legacy != null) {
            val old = StoredBragiTrustStore(legacy)
            if (old.hasKeys()) {
                if (!store.exists()) store.adopt(old.identity(), old.servers())
                old.erase()
            }
        }
        return store
    }
}
