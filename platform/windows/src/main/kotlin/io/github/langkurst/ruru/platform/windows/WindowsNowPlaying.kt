package io.github.langkurst.ruru.platform.windows

import io.github.langkurst.ruru.link.LogRing
import io.github.langkurst.ruru.media.ArtScaler
import io.github.langkurst.ruru.media.MediaAction
import io.github.langkurst.ruru.media.NowPlayingAvailability
import io.github.langkurst.ruru.media.NowPlayingClock
import io.github.langkurst.ruru.media.NowPlayingInfo
import io.github.langkurst.ruru.media.NowPlayingSource
import io.github.langkurst.ruru.media.PlayStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/**
 * What is playing on this PC, from `ruru-media-win.exe` (Windows' own media session list: Spotify, browsers,
 * VLC, Apple Music). The helper is started once, when the card is first wanted, and then only writes a line when
 * Windows says something changed; this class never polls. If the helper stops it is started again a few times.
 * The buttons go straight to the playing app through the helper.
 */
class WindowsNowPlaying(private val exe: File) : NowPlayingSource {
    private val infoFlow = MutableStateFlow<NowPlayingInfo?>(null)
    private val availabilityFlow = MutableStateFlow(NowPlayingAvailability.Ready)
    override val info: StateFlow<NowPlayingInfo?> = infoFlow.asStateFlow()
    override val availability: StateFlow<NowPlayingAvailability> = availabilityFlow.asStateFlow()

    private val lock = Any()
    private var process: Process? = null
    private var runner: Thread? = null

    @Volatile
    private var wanted = false

    // The cover of the track on show: read and scaled once, kept until the path changes.
    private var coverPath: String? = null
    private var cover: ByteArray? = null

    override fun start() {
        synchronized(lock) {
            if (wanted) return
            wanted = true
            runner = Thread(::run, "ruru-media").apply { isDaemon = true; start() }
        }
    }

    override fun stop() {
        val toStop: Process?
        synchronized(lock) {
            wanted = false
            toStop = process
            process = null
            runner = null
        }
        toStop?.let { p ->
            runCatching { p.outputStream.write("close\n".toByteArray()); p.outputStream.flush() }
            runCatching { if (!p.waitFor(1, java.util.concurrent.TimeUnit.SECONDS)) p.destroyForcibly() }
        }
        infoFlow.value = null
        coverPath = null
        cover = null
    }

    override fun control(action: MediaAction): Boolean {
        val now = infoFlow.value ?: return false
        val allowed = when (action) {
            MediaAction.PLAY, MediaAction.PAUSE -> now.canPlayPause
            MediaAction.NEXT -> now.canNext
            MediaAction.PREVIOUS -> now.canPrevious
        }
        if (!allowed) return false
        val p = synchronized(lock) { process } ?: return false
        val sent = runCatching {
            p.outputStream.write((WinMediaProtocol.command(action) + "\n").toByteArray())
            p.outputStream.flush()
        }.isSuccess
        if (sent && (action == MediaAction.PLAY || action == MediaAction.PAUSE)) {
            // Show it at once; the helper's own line confirms a moment later.
            val at = NowPlayingClock.nowMs()
            val pos = io.github.langkurst.ruru.media.NowPlayingMath.positionAt(now, at)
            infoFlow.value = now.copy(status = if (action == MediaAction.PLAY) PlayStatus.PLAYING else PlayStatus.PAUSED, positionMs = pos, stampedAtMs = at)
        }
        return sent
    }

    override fun seek(positionMs: Long): Boolean {
        val now = infoFlow.value ?: return false
        if (!now.canSeek) return false
        val end = now.durationMs ?: return false
        val target = positionMs.coerceIn(0L, end)
        val p = synchronized(lock) { process } ?: return false
        val sent = runCatching {
            p.outputStream.write((WinMediaProtocol.seekCommand(target) + "\n").toByteArray())
            p.outputStream.flush()
        }.isSuccess
        // Show it at once; the helper's own line confirms a moment later.
        if (sent) infoFlow.value = now.copy(positionMs = target, stampedAtMs = NowPlayingClock.nowMs())
        return sent
    }

    private fun run() {
        var failures = 0
        while (wanted) {
            val startedAt = System.currentTimeMillis()
            try {
                runOnce()
            } catch (e: Exception) {
                LogRing.add('W', TAG, "The media helper stopped: ${e.message}".take(300))
            }
            infoFlow.value = null
            if (!wanted) return
            // A helper that ran for a minute was working; one that dies at once is not tried again and again.
            failures = if (System.currentTimeMillis() - startedAt > 60_000) 1 else failures + 1
            if (failures > 4) {
                LogRing.add('W', TAG, "The media helper keeps stopping, so Now Playing is off for this run")
                availabilityFlow.value = NowPlayingAvailability.NotPossible
                return
            }
            try {
                Thread.sleep(2_000L * failures)
            } catch (_: InterruptedException) {
                return
            }
        }
    }

    private fun runOnce() {
        val p = ProcessBuilder(exe.path).start()
        synchronized(lock) {
            if (!wanted) {
                p.destroyForcibly()
                return
            }
            process = p
        }
        Thread({
            runCatching { p.errorStream.bufferedReader().forEachLine { LogRing.add('I', TAG, it.take(300)) } }
        }, "ruru-media-log").apply { isDaemon = true }.start()
        try {
            p.inputStream.bufferedReader(Charsets.UTF_8).forEachLine { handle(it) }
        } finally {
            p.destroyForcibly()
            synchronized(lock) { if (process === p) process = null }
        }
    }

    private fun handle(line: String) {
        when (val parsed = WinMediaProtocol.parse(line)) {
            WinMediaProtocol.Line.Nothing -> {
                infoFlow.value = null
                coverPath = null
                cover = null
            }
            is WinMediaProtocol.Line.Failure -> {
                LogRing.add('W', TAG, "The media helper said: ${parsed.message}".take(300))
                infoFlow.value = null
            }
            WinMediaProtocol.Line.Unknown -> Unit
            is WinMediaProtocol.Line.Track -> {
                val art = coverFor(parsed.artPath)
                infoFlow.value = WinMediaProtocol.toInfo(parsed, art, NowPlayingClock.nowMs())
            }
        }
    }

    /** The picture in [path], scaled once; the same path later gives the same bytes. The helper's temp file is read at once. */
    private fun coverFor(path: String?): ByteArray? {
        if (path == null) {
            coverPath = null
            cover = null
            return null
        }
        if (path == coverPath) return cover
        val bytes = try {
            val f = File(path)
            // Only the helper's own temp pictures are read, whatever a line says.
            if (f.name.startsWith("ruru-media-art-") && f.length() in 1..MAX_COVER_BYTES) f.readBytes() else null
        } catch (_: Exception) {
            null
        }
        coverPath = path
        cover = bytes?.let { ArtScaler.scale(it) }
        return cover
    }

    companion object {
        const val TAG = "Win-Media"
        const val EXE = "ruru-media-win.exe"
        private const val MAX_COVER_BYTES = 8L * 1024 * 1024

        /** The helper in the installed app's resources folder, RURU_MEDIA_WIN while developing, or its own build folder in the source tree; null when there is none. */
        fun find(): WindowsNowPlaying? = locate()?.let { WindowsNowPlaying(it) }

        fun locate(): File? {
            System.getenv("RURU_MEDIA_WIN")?.let { path -> return File(path).takeIf { it.isFile } }
            System.getProperty("compose.application.resources.dir")?.let { dir ->
                File(dir, EXE).takeIf { it.isFile }?.let { return it }
            }
            var dir: File? = File(System.getProperty("user.dir").orEmpty()).absoluteFile
            while (dir != null) {
                val built = File(dir, "platform/windows/helper/build/$EXE")
                if (built.isFile) return built
                dir = dir.parentFile
            }
            return null
        }
    }
}
