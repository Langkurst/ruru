package io.github.langkurst.ruru.app.update

import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.util.concurrent.TimeUnit

/**
 * Clears what a failed or finished update leaves in Ruru's own work folder, on every start: installers for this
 * version or an older one (they are no use any more), half-finished downloads (`.part`), the update scripts and
 * logs, and anything that has sat there for more than a day. A newer installer that is less than a day old stays:
 * it is a download waiting for the person to press Install.
 *
 * It only ever looks at the direct contents of the one folder it is given, never follows a link out of it, and
 * leaves a file alone that is still in use (the next start tries again).
 */
object UpdateLeftovers {
    val MAX_AGE_MS: Long = TimeUnit.HOURS.toMillis(24)

    private val SCRIPT_OR_LOG = setOf("cmd", "sh", "log", "txt", "bat", "ps1")
    private val INSTALLER_VERSION = Regex("""^Ruru[-_ ](\d+(?:\.\d+)+)""", RegexOption.IGNORE_CASE)

    /** Why a file in the work folder should go, or null to keep it. Pure: nothing is read from disk. */
    fun reason(name: String, ageMs: Long, runningVersion: String?): String? {
        val lower = name.lowercase()
        return when {
            lower.endsWith(".part") -> "unfinished download"
            lower.substringAfterLast('.', "") in SCRIPT_OR_LOG -> "script or log"
            ageMs > MAX_AGE_MS -> "older than a day"
            runningVersion != null && installerVersion(name)?.let { Versions.compare(it, runningVersion) <= 0 } == true -> "installer for this version or older"
            else -> null
        }
    }

    /** The version in an installer's file name (`Ruru-0.3.4-setup.exe`), or null when the name isn't one of ours. */
    fun installerVersion(name: String): String? = INSTALLER_VERSION.find(name)?.groupValues?.get(1)

    /**
     * Deletes what [reason] picks out of [dir] and returns the names removed. A missing folder is fine.
     * [runningVersion] null (the Equalizer APO folder) skips the version rule.
     */
    fun sweep(dir: Path, runningVersion: String?, now: Long = System.currentTimeMillis()): List<String> {
        val removed = mutableListOf<String>()
        if (!Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)) return removed
        try {
            Files.newDirectoryStream(dir).use { entries ->
                for (entry in entries) {
                    val name = entry.fileName.toString()
                    val modified = runCatching { Files.getLastModifiedTime(entry, LinkOption.NOFOLLOW_LINKS).toMillis() }.getOrNull() ?: continue
                    if (reason(name, now - modified, runningVersion) == null) continue
                    if (delete(entry)) removed += name
                }
            }
        } catch (_: IOException) {
        }
        return removed
    }

    /** Removes one entry (a link is removed itself, never what it points to); false if something still holds it. */
    private fun delete(entry: Path): Boolean = try {
        if (Files.isDirectory(entry, LinkOption.NOFOLLOW_LINKS)) {
            Files.walkFileTree(entry, object : SimpleFileVisitor<Path>() {
                override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                    Files.delete(file)
                    return FileVisitResult.CONTINUE
                }

                override fun postVisitDirectory(dir: Path, exc: IOException?): FileVisitResult {
                    Files.delete(dir)
                    return FileVisitResult.CONTINUE
                }
            })
        } else {
            Files.delete(entry)
        }
        true
    } catch (_: IOException) {
        false
    }
}
