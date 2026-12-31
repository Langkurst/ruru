package io.github.langkurst.ruru.android

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import io.github.langkurst.ruru.app.eq.DropRules
import io.github.langkurst.ruru.app.eq.PickedText
import io.github.langkurst.ruru.app.eq.ProfilePrompter
import io.github.langkurst.ruru.dsp.EqLinks

/**
 * An equaliser profile that another app (or the library on the website) hands to Ruru, which all end at the "Add this sound setting?" card:
 *  - a `.ruru-eq` file opened with Ruru (ACTION_VIEW on a content address),
 *  - a file or some text with a `RURU-EQ1:` code in it shared to Ruru (ACTION_SEND),
 *  - a `ruru://eq/import?code=...` link (ACTION_VIEW on the ruru scheme).
 * Nothing is changed by receiving one: the card asks first. A link is read strictly by [EqLinks]; a file must be small and is only
 * read through the address the other app granted, with no storage permission.
 */
internal object IncomingProfiles {
    private const val HANDLED = "io.github.langkurst.ruru.HANDLED"

    /** Hands what [intent] carries to [prompter]. Returns whether it carried a profile. An intent is used once, even if the activity is made again. */
    fun handle(intent: Intent?, resolver: ContentResolver, prompter: ProfilePrompter = ProfilePrompter.shared): Boolean {
        intent ?: return false
        if (intent.getBooleanExtra(HANDLED, false)) return false
        val taken = when (intent.action) {
            Intent.ACTION_VIEW -> {
                val data = intent.data
                when {
                    data == null -> false
                    data.scheme.equals(EqLinks.SCHEME, ignoreCase = true) -> prompter.proposeLink(data.toString())
                    else -> fromStream(data, resolver, prompter)
                }
            }
            Intent.ACTION_SEND -> {
                val text = intent.getStringExtra(Intent.EXTRA_TEXT)
                if (text != null && prompter.proposeShared(text)) true else stream(intent)?.let { fromStream(it, resolver, prompter) } ?: false
            }
            else -> false
        }
        if (taken) intent.putExtra(HANDLED, true)
        return taken
    }

    @Suppress("DEPRECATION")
    private fun stream(intent: Intent): Uri? =
        if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) else intent.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri

    private fun fromStream(uri: Uri, resolver: ContentResolver, prompter: ProfilePrompter): Boolean {
        // Only content the other app granted (a file manager, a message, a download); never a path on this phone.
        if (!uri.scheme.equals("content", ignoreCase = true)) return false
        val picked = read(uri, resolver) ?: return false
        prompter.proposeText(picked.text, picked.fileName)
        return true
    }

    /** The text of the file at [uri], or null when it cannot be read or is bigger than any profile. */
    fun read(uri: Uri, resolver: ContentResolver): PickedText? = runCatching {
        val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: uri.lastPathSegment
        val bytes = resolver.openInputStream(uri)?.use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                out.write(buffer, 0, n)
                if (out.size() > DropRules.MAX_FILE_BYTES) return@runCatching null
            }
            out.toByteArray()
        } ?: return@runCatching null
        PickedText(name?.takeIf { it.isNotBlank() } ?: "profile", bytes.toString(Charsets.UTF_8))
    }.getOrNull()
}
