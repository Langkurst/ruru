package io.github.langkurst.ruru.app

import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException
import java.nio.file.ClosedWatchServiceException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE
import java.nio.file.StandardOpenOption.WRITE
import java.nio.file.StandardWatchEventKinds.ENTRY_CREATE
import java.nio.file.WatchService
import kotlin.io.path.deleteIfExists
import kotlin.io.path.listDirectoryEntries

/**
 * One Ruru per person on a desktop. The first copy holds a lock file in [dir]. A later copy asks
 * the first to show its window by leaving a small file beside the lock, and then closes.
 *
 * A later copy may also hand over what it was started with (a `.ruru-eq` file or a `ruru://` link the system opened it with):
 * those words travel in the same small file, so the running copy can show "Add this sound setting?" instead of the second copy.
 *
 * Files rather than a local network port, so nothing ever listens for connections. The system
 * drops the lock when the process ends, however it ends.
 */
class SingleInstance(private val dir: Path) {
    private var channel: FileChannel? = null
    private var lock: FileLock? = null
    private var watch: WatchService? = null

    /**
     * True when this copy is the only one running. From then on [onShow] is called, on a
     * background thread, each time another copy is started.
     */
    fun claim(onShow: () -> Unit): Boolean = claimWithArguments { onShow() }

    /** The same, and [onShow] also gets what the other copies were started with (empty when nothing). */
    fun claimWithArguments(onShow: (List<String>) -> Unit): Boolean {
        Files.createDirectories(dir)
        val opened = FileChannel.open(dir.resolve(LOCK), CREATE, WRITE)
        val held = try {
            opened.tryLock()
        } catch (_: OverlappingFileLockException) {
            null
        }
        if (held == null) {
            opened.close()
            return false
        }
        channel = opened
        lock = held
        // A request left by an earlier run is not for this copy.
        requests().forEach { it.deleteIfExists() }
        runCatching { dir.listDirectoryEntries("$PENDING*") }.getOrDefault(emptyList()).forEach { it.deleteIfExists() }
        val service = dir.fileSystem.newWatchService()
        dir.register(service, ENTRY_CREATE)
        watch = service
        Thread({ listen(service, onShow) }, "ruru-single-instance").apply { isDaemon = true }.start()
        return true
    }

    /**
     * Asks the copy that holds the lock to show its window, and hands it [arguments] (at most [MAX_ARGUMENTS] lines of at most
     * [MAX_ARGUMENT_LENGTH] characters; the rest is dropped). The request appears all at once, so the other copy never reads half of it.
     */
    fun askToShow(arguments: List<String> = emptyList()) {
        Files.createDirectories(dir)
        val name = REQUEST + System.nanoTime()
        val kept = arguments.filter { it.isNotBlank() && '\n' !in it && '\r' !in it }.take(MAX_ARGUMENTS).map { it.take(MAX_ARGUMENT_LENGTH) }
        if (kept.isEmpty()) {
            Files.createFile(dir.resolve(name))
            return
        }
        val pending = dir.resolve(PENDING + name)
        Files.writeString(pending, kept.joinToString("\n"), Charsets.UTF_8)
        Files.move(pending, dir.resolve(name), java.nio.file.StandardCopyOption.ATOMIC_MOVE)
    }

    /** Gives the lock up, so another copy can start. */
    fun release() {
        runCatching { watch?.close() }
        runCatching { lock?.release() }
        runCatching { channel?.close() }
        watch = null
        lock = null
        channel = null
    }

    private fun listen(service: WatchService, onShow: (List<String>) -> Unit) {
        try {
            while (true) {
                val key = service.take()
                key.pollEvents()
                val found = requests().sortedBy { it.fileName.toString() }
                val arguments = found.flatMap { readArguments(it) }.take(MAX_ARGUMENTS)
                found.forEach { it.deleteIfExists() }
                if (found.isNotEmpty()) runCatching { onShow(arguments) }
                if (!key.reset()) return
            }
        } catch (_: ClosedWatchServiceException) {
            // released
        } catch (_: InterruptedException) {
            // shutting down
        }
    }

    /** The lines a request carries; an empty request, an unreadable one or one that is far too big gives none. */
    private fun readArguments(request: Path): List<String> = runCatching {
        if (Files.size(request) > MAX_REQUEST_BYTES) return@runCatching emptyList<String>()
        Files.readString(request, Charsets.UTF_8).lines().filter { it.isNotBlank() }.take(MAX_ARGUMENTS).map { it.take(MAX_ARGUMENT_LENGTH) }
    }.getOrDefault(emptyList())

    private fun requests(): List<Path> = runCatching { dir.listDirectoryEntries("$REQUEST*") }.getOrDefault(emptyList())

    companion object {
        private const val LOCK = "lock"
        private const val REQUEST = "show-"
        private const val PENDING = "pending-"

        /** A link (a profile code can be 22 thousand characters) or a path; nothing longer is a profile. */
        const val MAX_ARGUMENT_LENGTH = 23_000
        const val MAX_ARGUMENTS = 8
        private const val MAX_REQUEST_BYTES = 8L * MAX_ARGUMENT_LENGTH * 4

        /**
         * A folder only this person's copies use, one that nothing cleans up while Ruru runs (the
         * temporary folder is emptied by macOS and by Linux's tmpfiles, which would let a second copy
         * start beside the first and fight it for the headset): Windows `%LOCALAPPDATA%\Ruru`, macOS
         * `~/Library/Application Support/Ruru`, Linux `$XDG_RUNTIME_DIR/ruru` or `~/.local/state/ruru`.
         */
        fun defaultDir(): Path = defaultDir(System.getProperty("os.name").orEmpty(), System.getProperty("user.home").orEmpty(), System::getenv)

        internal fun defaultDir(os: String, home: String, env: (String) -> String?): Path {
            fun set(name: String) = env(name)?.takeIf { it.isNotBlank() }
            val userHome = home.ifBlank { System.getProperty("java.io.tmpdir") }
            return when {
                os.startsWith("Windows") -> Path.of(set("LOCALAPPDATA") ?: Path.of(userHome, "AppData", "Local").toString(), "Ruru")
                os.startsWith("Mac") -> Path.of(userHome, "Library", "Application Support", "Ruru")
                else -> set("XDG_RUNTIME_DIR")?.let { Path.of(it, "ruru") }
                    ?: set("XDG_STATE_HOME")?.let { Path.of(it, "ruru") }
                    ?: Path.of(userHome, ".local", "state", "ruru")
            }
        }
    }
}
