package io.github.langkurst.ruru.app.eq

import io.github.langkurst.ruru.app.update.DownloadCancel
import io.github.langkurst.ruru.app.update.DownloadCancelled
import io.github.langkurst.ruru.app.update.JdkUpdateHttp
import io.github.langkurst.ruru.app.update.UpdateHttp
import io.github.langkurst.ruru.link.Words
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.IOException
import java.nio.file.FileSystemException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The one Equalizer APO file Ruru will download: a version, an HTTPS address and the SHA-256 the file must
 * have. Ruru never asks for "the latest"; a newer APO is a new line here, checked by hand.
 */
class ApoRelease(val version: String, val url: String, val sha256: String, val sizeBytes: Long, val fileName: String) {
    companion object {
        /**
         * Equalizer APO 1.4.2, 64-bit installer, released on SourceForge on 21 March 2025.
         * Page: https://sourceforge.net/projects/equalizerapo/files/1.4.2/ (the project's own download page; the
         * program's site is https://equalizerapo.com). The address below answers with redirects, all HTTPS, to
         * a SourceForge mirror. SHA-256 and size: computed here from the downloaded file, and equal to the
         * `sha256sum` and `bytes` in SourceForge's file listing (https://sourceforge.net/projects/equalizerapo/best_release.json).
         * Only the 64-bit installer is offered: Windows on ARM and 32-bit Windows have other installers, so there the
         * button opens the website instead (see [supportedHere]).
         */
        val PINNED = ApoRelease(
            version = "1.4.2",
            url = "https://sourceforge.net/projects/equalizerapo/files/1.4.2/EqualizerAPO-x64-1.4.2.exe/download",
            sha256 = "7403be7427bbe1936a40dded082829b6e217fc4f5990fee5cba501f0ae055afa",
            sizeBytes = 11_980_366,
            fileName = "EqualizerAPO-x64-1.4.2.exe",
        )

        /** Whether the pinned 64-bit installer suits this computer: 64-bit Intel or AMD Windows. */
        fun supportedHere(osName: String = System.getProperty("os.name").orEmpty(), arch: String = System.getProperty("os.arch").orEmpty()): Boolean =
            osName.startsWith("Windows") && (arch.equals("amd64", ignoreCase = true) || arch.equals("x86_64", ignoreCase = true))
    }
}

/**
 * Downloads [release] when [start] is called, checks its SHA-256 against the pinned one, and only then asks Windows
 * to run it (Windows shows its own administrator prompt). A file that does not match is deleted and never run.
 * Cancel stops the download and deletes the partial file. Nothing here touches the network until [start].
 *
 * The network goes through [http] (the updater's single HTTP file), so no other file opens a connection.
 * The installer file lives in [workDir], apart from the updater's folder.
 */
class ApoInstaller(
    private val scope: CoroutineScope,
    private val http: () -> UpdateHttp,
    private val workDir: Path,
    /** Asks Windows to run the installer with its administrator prompt; says whether that started, was declined or failed. */
    private val launcher: InstallerLauncher,
    private val release: ApoRelease = ApoRelease.PINNED,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val log: (String) -> Unit = {},
    /** Whether Equalizer APO is installed now. Asked once, when the installer has ended: an install that left nothing behind is no consent. */
    private val installed: () -> Boolean = { true },
) : EqInstaller {
    private val current = MutableStateFlow<EqInstallState>(EqInstallState.Idle)
    override val state: StateFlow<EqInstallState> = current.asStateFlow()

    @Volatile
    private var running: DownloadCancel? = null

    @Volatile
    private var quiet = false

    // What the person pressed and where the installer is: the press is their consent (see [startedHere]), the guide
    // card stays up until the installer has ended, and the equaliser is switched on by itself once, afterwards.
    @Volatile private var started = false
    @Volatile private var exited = false
    @Volatile private var pendingFinish = false
    @Volatile private var output: String? = null
    private val autoOn = AtomicBoolean(false)

    override val startedHere: Boolean get() = started && exited

    override fun takeAutoSwitchOn(): Boolean = exited && autoOn.compareAndSet(true, false)

    override fun setOutputName(name: String?) {
        synchronized(this) {
            output = name
            (current.value as? EqInstallState.InstallerOpen)?.let { current.value = it.copy(output = name) }
        }
    }

    override fun start() {
        val token = DownloadCancel()
        synchronized(this) {
            when (current.value) {
                is EqInstallState.Downloading, is EqInstallState.InstallerOpen -> return
                else -> Unit
            }
            running = token
            quiet = false
            started = true
            exited = false
            pendingFinish = false
            autoOn.set(true)
            current.value = EqInstallState.Downloading(release.version, 0, release.sizeBytes)
        }
        scope.launch(io) { execute(token) }
    }

    override fun cancel() {
        running?.cancel()
    }

    override fun dismiss() {
        synchronized(this) {
            if (current.value !is EqInstallState.Downloading) current.value = EqInstallState.Idle
        }
    }

    override fun finished() {
        synchronized(this) {
            val now = current.value
            if (now is EqInstallState.Downloading) {
                quiet = true
                running?.cancel()
            }
            // An installer that is still open (its Device Selector step is next) keeps its steps up until it ends.
            if (now is EqInstallState.InstallerOpen && started && !exited) pendingFinish = true else current.value = EqInstallState.Idle
        }
        // Equalizer APO is there: the installer file is no longer needed (one still running keeps it locked and is removed when it ends).
        scope.launch(io) { removeDownloads() }
    }

    /** Deletes whatever an earlier Ruru left in [workDir] (an installer from an older version, a partial download). */
    fun cleanLeftovers() {
        // Under the same lock as start(), and only while nothing is happening, so it never deletes a download that has just begun.
        scope.launch(io) { synchronized(this) { if (current.value is EqInstallState.Idle) removeDownloads() } }
    }

    private fun removeDownloads() {
        if (Files.isDirectory(workDir)) tidy(keep = "")
    }

    private fun execute(token: DownloadCancel) {
        val part = workDir.resolve("${release.fileName}.part")
        val target = workDir.resolve(release.fileName)
        try {
            Files.createDirectories(workDir)
            tidy(keep = release.fileName)
            if (Files.isRegularFile(target) && sha256(target) == release.sha256) {
                log("${release.fileName} is already downloaded and matches")
            } else {
                Files.deleteIfExists(target)
                val actual = try {
                    http().download(release.url, part, token) { done, total ->
                        if (!token.isCancelled && !quiet) {
                            current.value = EqInstallState.Downloading(release.version, done, if (total > 0) total else release.sizeBytes)
                        }
                    }
                } catch (e: Exception) {
                    Files.deleteIfExists(part)
                    throw e
                }
                token.throwIfCancelled()
                log("Downloaded ${release.fileName}, SHA-256 $actual")
                if (!actual.equals(release.sha256, ignoreCase = true)) {
                    Files.deleteIfExists(part)
                    log("The file does not match the pinned SHA-256 (${release.sha256}); deleted, not run")
                    fail("eq_apo_fail_hash")
                    return
                }
                Files.move(part, target, StandardCopyOption.REPLACE_EXISTING)
            }
            // The file on disk is checked again just before Windows is asked to run it.
            token.throwIfCancelled()
            if (sha256(target) != release.sha256) {
                Files.deleteIfExists(target)
                fail("eq_apo_fail_hash")
                return
            }
            // A refusal or an error keeps the checked file, so Try again asks Windows again without downloading.
            when (val outcome = launcher.launch(target)) {
                is LaunchOutcome.Declined -> {
                    log("The person chose No on the Windows prompt; the checked installer is kept for Try again")
                    fail("eq_apo_fail_declined")
                    return
                }
                is LaunchOutcome.Error -> {
                    log("Windows did not start the installer (error ${outcome.code})")
                    abandon()
                    current.value = EqInstallState.Failed(Words("eq_apo_fail_launch_code", outcome.code))
                    return
                }
                is LaunchOutcome.Started -> {
                    log("The installer was started")
                    if (!quiet) current.value = EqInstallState.InstallerOpen(release.version, output)
                    // The file is of no use once the installer has run: Ruru deletes it as soon as that process ends.
                    outcome.waitForExit()
                    log("The installer has ended")
                    // A cancelled installer leaves nothing behind: then the press of the button is no consent for anything.
                    if (!installed()) {
                        log("The installer ended without Equalizer APO being installed")
                        abandon()
                    }
                    synchronized(this) {
                        exited = true
                        if (pendingFinish && current.value is EqInstallState.InstallerOpen) current.value = EqInstallState.Idle
                    }
                    removeDownloads()
                }
            }
        } catch (e: DownloadCancelled) {
            runCatching { Files.deleteIfExists(part) }
            runCatching { Files.deleteIfExists(target) }
            log("The download was cancelled")
            if (!quiet) fail("eq_apo_fail_cancelled")
        } catch (e: FileSystemException) {
            runCatching { Files.deleteIfExists(part) }
            log("Could not save the download: ${e.javaClass.simpleName}: ${e.message}")
            if (!quiet) fail("eq_apo_fail_save")
        } catch (e: IOException) {
            runCatching { Files.deleteIfExists(part) }
            log("The download failed: ${e.javaClass.simpleName}: ${e.message}")
            if (!quiet) fail(if (token.isCancelled) "eq_apo_fail_cancelled" else "eq_apo_fail_offline")
        } catch (e: Exception) {
            runCatching { Files.deleteIfExists(part) }
            log("The download failed: ${e.javaClass.simpleName}: ${e.message}")
            if (!quiet) fail("eq_apo_fail_offline")
        } catch (e: LinkageError) {
            // A class the trimmed runtime lacks: show the error instead of a card that never moves.
            runCatching { Files.deleteIfExists(part) }
            log("The download failed: ${e.javaClass.simpleName}: ${e.message}")
            if (!quiet) fail("eq_apo_fail_offline")
        }
    }

    private fun fail(key: String) {
        abandon()
        current.value = EqInstallState.Failed(Words(key))
    }

    /** The install did not happen, so the press is not a consent for anything. */
    private fun abandon() {
        started = false
        autoOn.set(false)
    }

    /** Anything left from an earlier try, other than a finished download, is no use. */
    private fun tidy(keep: String) {
        runCatching {
            Files.newDirectoryStream(workDir).use { files ->
                files.filter { it.fileName.toString() != keep }.forEach { runCatching { Files.deleteIfExists(it) } }
            }
        }
    }

    private fun sha256(file: Path): String {
        val digest = MessageDigest.getInstance("SHA-256")
        Files.newInputStream(file).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        /** The installer for this system: the JDK's HTTP client, and Windows' "runas" so it shows its administrator prompt. Leftovers of older versions are deleted. */
        fun forThisSystem(scope: CoroutineScope, userAgent: String, log: (String) -> Unit = {}): ApoInstaller = ApoInstaller(
            scope = scope,
            http = { JdkUpdateHttp(userAgent) },
            workDir = Paths.get(System.getProperty("java.io.tmpdir"), "ruru-apo"),
            launcher = RunAsLauncher(),
            log = log,
            installed = { RegistryApoLocator.configDir() != null },
        ).also { it.cleanLeftovers() }
    }
}
