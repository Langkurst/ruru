package io.github.langkurst.ruru.android.settings

import android.content.Context
import android.net.Uri
import io.github.langkurst.ruru.app.eq.EqFiles
import io.github.langkurst.ruru.app.eq.PickedText
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The backup file dialogs on Android: the system's own "Save as" and "Open" screens (Storage Access Framework),
 * so Ruru needs no storage permission and the person picks any place, including cloud drives.
 * The screen that can show them is the activity, which registers its launchers here ([launchCreate], [launchOpen])
 * and hands the answer back through [deliver]; the question waits here in the application, so turning the phone
 * (which makes a new activity) does not lose it.
 */
class AndroidBackupFiles(private val context: Context) : EqFiles {
    @Volatile var launchCreate: ((String) -> Unit)? = null
    @Volatile var launchOpen: (() -> Unit)? = null
    @Volatile private var waiting: CompletableDeferred<Uri?>? = null

    /** The activity that is going away lets go of its launchers, unless a newer activity has already put its own in their place. */
    fun release(create: (String) -> Unit, open: () -> Unit) {
        if (launchCreate === create) launchCreate = null
        if (launchOpen === open) launchOpen = null
    }

    /** The activity calls this with what the system screen answered (null when the person backed out). */
    fun deliver(uri: Uri?) {
        waiting?.complete(uri)
        waiting = null
    }

    private suspend fun ask(launch: () -> Unit): Uri? {
        val answer = CompletableDeferred<Uri?>()
        waiting?.complete(null)
        waiting = answer
        launch()
        return answer.await()
    }

    override suspend fun pickText(title: String): PickedText? {
        val open = launchOpen ?: return null
        val uri = ask { open() } ?: return null
        return withContext(Dispatchers.IO) {
            runCatching {
                val bytes = context.contentResolver.openInputStream(uri)?.use { it.readNBytes(MAX_BYTES + 1) } ?: return@runCatching null
                if (bytes.size > MAX_BYTES) return@runCatching null
                PickedText(displayName(uri), bytes.toString(Charsets.UTF_8))
            }.getOrNull()
        }
    }

    override suspend fun saveText(title: String, suggestedName: String, text: String): Boolean {
        val create = launchCreate ?: return false
        val uri = ask { create(suggestedName) } ?: return false
        return withContext(Dispatchers.IO) {
            runCatching {
                // "wt" truncates: a file picked to replace an older, longer one must not keep its tail.
                context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray(Charsets.UTF_8)) } != null
            }.getOrDefault(false)
        }
    }

    private fun displayName(uri: Uri): String = uri.lastPathSegment?.substringAfterLast('/') ?: "backup.json"

    private companion object {
        /** A backup is a few kilobytes; this only stops a wrong pick (a video) from being read. */
        const val MAX_BYTES = 1024 * 1024
    }
}
