package io.github.langkurst.ruru.app.eq

import io.github.langkurst.ruru.dsp.EqLinks
import java.io.File

/**
 * What the system hands Ruru when the person opens a profile with it: the command line of a launch (Windows and Linux pass the file or
 * link there; a second launch passes it on to the copy that is running) and, on a Mac, the file and link events. Every one ends at
 * [ProfilePrompter], which shows "Add this sound setting?" before anything changes.
 *
 * Only two things are acted on: a link that is exactly `ruru://eq/import?code=RURU-EQ1:...` and a `.ruru-eq` or `.txt` file of at
 * most [DropRules.MAX_FILE_BYTES] bytes. Anything else (a switch like `--hidden`, another kind of file, a long path) is ignored.
 */
object OpenedProfiles {
    /** Hands every usable argument of [args] to [prompter]. Returns how many were taken. */
    fun handle(args: List<String>, prompter: ProfilePrompter = ProfilePrompter.shared, read: (File) -> PickedText? = ::readFile): Int {
        var taken = 0
        for (arg in args) {
            if (arg.startsWith("--") || arg.isBlank()) continue
            if (arg.startsWith("${EqLinks.SCHEME}:", ignoreCase = true)) {
                if (prompter.proposeLink(arg)) taken++
                continue
            }
            val file = runCatching { File(arg) }.getOrNull() ?: continue
            if (!EqLinks.isProfileFileName(file.name)) continue
            val picked = read(file) ?: continue
            prompter.proposeText(picked.text, picked.fileName)
            taken++
        }
        return taken
    }

    /** The text of [file], or null when it is missing, too big to be a profile or not text. */
    fun readFile(file: File): PickedText? = runCatching {
        if (!file.isFile || file.length() > DropRules.MAX_FILE_BYTES) return@runCatching null
        PickedText(file.name, file.readText(Charsets.UTF_8))
    }.getOrNull()
}
