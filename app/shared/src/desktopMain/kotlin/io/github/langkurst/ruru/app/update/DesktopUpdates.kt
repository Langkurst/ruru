package io.github.langkurst.ruru.app.update

import io.github.langkurst.ruru.app.RURU_VERSION
import io.github.langkurst.ruru.app.UpdateState
import io.github.langkurst.ruru.app.Updates
import io.github.langkurst.ruru.app.WEBSITE_URL
import io.github.langkurst.ruru.link.Words
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/**
 * The desktop's Check for updates. Nothing here touches the network until [check] is called: [http]
 * is only asked for a client then, and the constructor does nothing but remember its arguments.
 *
 * The steps: ask GitHub for the newest release, and if it is newer than [currentVersion], download the
 * file that suits how this copy was installed ([kind]), check that the release's SHA256SUMS.txt was signed with one
 * of Ruru's own keys ([UpdateKeys]) and that the file matches it, and wait in [UpdateState.Ready] until the person chooses to install. The file is checked
 * once more at that moment, so a file changed while it waited is never run.
 */
class DesktopUpdates(
    private val scope: CoroutineScope,
    private val currentVersion: String,
    private val kind: InstallKind,
    private val http: () -> UpdateHttp,
    private val openWebsite: (String) -> Boolean,
    /** Starts the installer so it carries on after Ruru has gone. */
    private val launch: (List<String>) -> Unit,
    /** Closes Ruru (and lets go of the single-instance claim) once the installer has been started. */
    private val quit: () -> Unit,
    private val workDir: Path,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val log: (String) -> Unit = {},
    private val trustedKeys: List<String> = UpdateKeys.TRUSTED,
) : Updates {
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    override val state: StateFlow<UpdateState> = _state.asStateFlow()

    private class Pending(val version: String, val file: Path, val sha256: String)

    private class Failure(val words: Words) : Exception(words.toString())

    @Volatile
    private var pending: Pending? = null

    override fun check() {
        synchronized(this) {
            // One job at a time. A finished download waits where it is until Install or Later.
            when (_state.value) {
                UpdateState.Checking, is UpdateState.Downloading, is UpdateState.Installing, is UpdateState.Ready -> return
                else -> _state.value = UpdateState.Checking
            }
        }
        scope.launch(io) { runCheck() }
    }

    override fun installAndRestart() {
        val ready = pending ?: return
        synchronized(this) {
            if (_state.value !is UpdateState.Ready) return
            _state.value = UpdateState.Installing(ready.version)
        }
        scope.launch(io) {
            try {
                // The download may have waited here for hours, in a folder other programs can write to. Check it again now.
                if (!Files.isRegularFile(ready.file) || sha256(ready.file) != ready.sha256) {
                    Files.deleteIfExists(ready.file)
                    pending = null
                    log("The downloaded file changed after it was checked, so it was not installed")
                    _state.value = UpdateState.Failed(Words("update_failed_checksum"))
                    return@launch
                }
                val plan = Installer.plan(kind, ready.file, workDir, ownProcesses())
                if (plan.scriptName != null && plan.scriptText != null) {
                    Files.writeString(workDir.resolve(plan.scriptName), plan.scriptText)
                }
                log("Starting the installer: ${plan.command.joinToString(" ")}")
                launch(plan.command)
                quit()
            } catch (e: Exception) {
                log("Could not start the installer: ${e.message}")
                _state.value = UpdateState.Failed(Words("update_failed_install"))
            } catch (e: LinkageError) {
                // A class the runtime lacks (as in the check): never leave the card on Installing.
                log("Could not start the installer: ${e.javaClass.simpleName}: ${e.message}")
                _state.value = UpdateState.Failed(Words("update_failed_install"))
            }
        }
    }

    override fun dismiss() {
        synchronized(this) {
            when (_state.value) {
                UpdateState.Checking, is UpdateState.Downloading, is UpdateState.Installing -> Unit
                else -> _state.value = UpdateState.Idle
            }
        }
    }

    private fun runCheck() {
        var step = Words("update_failed_check")
        try {
            val client = http()
            val release = Release.parse(client.getText(LATEST_URL))
            log("Newest release is ${release.version}; this copy is $currentVersion")
            if (!Versions.isNewer(release.version, currentVersion)) {
                _state.value = UpdateState.UpToDate
                return
            }
            val name = kind.assetName(release.version, release.assets.map { it.name })
            if (name == null) {
                showWebsite()
                return
            }
            val asset = release.asset(name) ?: throw Failure(Words("update_failed_not_ready"))
            val sums = release.asset(SUMS) ?: throw Failure(Words("update_failed_checksum"))
            val signature = release.asset(SIGNATURE) ?: throw Failure(Words("update_failed_signature"))

            _state.value = UpdateState.Downloading(release.version, 0f)
            step = Words("update_failed_download")
            // Nothing in the list is believed, and no installer is fetched, until the signature on it checks out.
            val list = client.getText(sums.url)
            if (!UpdateSignature.isValid(list.toByteArray(), client.getText(signature.url), trustedKeys)) {
                log("$SUMS is not signed with one of Ruru's keys")
                throw Failure(Words("update_failed_signature"))
            }
            val expected = Checksums.find(list, name) ?: throw Failure(Words("update_failed_checksum"))

            Files.createDirectories(workDir)
            val target = workDir.resolve(name)
            tidy(keep = name)
            if (Files.isRegularFile(target) && sha256(target) == expected) {
                log("$name is already downloaded and matches its checksum")
            } else {
                val part = workDir.resolve("$name.part")
                val actual = try {
                    client.download(asset.url, part) { done, total ->
                        // Every chunk is published; the card reads the latest on each screen frame and eases toward it.
                        val fraction = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f
                        _state.value = UpdateState.Downloading(release.version, fraction, done, total)
                    }
                } catch (e: Exception) {
                    Files.deleteIfExists(part)
                    throw e
                }
                log("Downloaded $name, SHA-256 $actual")
                if (actual != expected) {
                    Files.deleteIfExists(part)
                    log("Checksum mismatch: the release lists $expected")
                    throw Failure(Words("update_failed_checksum"))
                }
                Files.move(part, target, StandardCopyOption.REPLACE_EXISTING)
            }
            log("Checksum matches the release's signed $SUMS")
            pending = Pending(release.version, target, expected)
            _state.value = UpdateState.Ready(release.version)
        } catch (e: Failure) {
            log("Update stopped: ${e.words}")
            _state.value = UpdateState.Failed(e.words)
        } catch (e: Exception) {
            log("Update failed: ${e.javaClass.simpleName}: ${e.message}")
            // With no installer of its own, the button still works the old way.
            if (kind == InstallKind.Other) showWebsite() else _state.value = UpdateState.Failed(step)
        } catch (e: LinkageError) {
            // A class the trimmed runtime lacks: say so instead of leaving the card on Checking for ever.
            log("Update failed: ${e.javaClass.simpleName}: ${e.message}")
            // With no installer of its own, the button still works the old way.
            if (kind == InstallKind.Other) showWebsite() else _state.value = UpdateState.Failed(step)
        }
    }

    private fun showWebsite() {
        val opened = runCatching { openWebsite("$WEBSITE_URL/?have=$currentVersion") }.getOrDefault(false)
        _state.value = if (opened) UpdateState.OpenedWebsite else UpdateState.Failed()
    }

    /** Old downloads and scripts are no use once a newer file is on the way. */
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
        const val LATEST_URL = "https://api.github.com/repos/Langkurst/ruru/releases/latest"
        const val SUMS = "SHA256SUMS.txt"
        const val SIGNATURE = "SHA256SUMS.txt.sig"

        /**
         * The updater for this copy of Ruru. `-Druru.fakeVersion=0.1.0` pretends to be an older
         * version, to try an update without waiting for a release.
         */
        fun forThisSystem(scope: CoroutineScope, quit: () -> Unit, log: (String) -> Unit = {}): DesktopUpdates {
            val current = System.getProperty("ruru.fakeVersion")?.takeIf { it.isNotBlank() } ?: RURU_VERSION
            cleanLeftovers(scope, Paths.get(System.getProperty("java.io.tmpdir").orEmpty()), RURU_VERSION, log)
            return DesktopUpdates(
                scope = scope,
                currentVersion = current,
                kind = InstallKind.detect(),
                http = { JdkUpdateHttp("Ruru/$RURU_VERSION") },
                openWebsite = ::openInBrowser,
                launch = DetachedStart()::start,
                quit = quit,
                workDir = Paths.get(System.getProperty("java.io.tmpdir"), UPDATE_FOLDER),
                log = log,
            )
        }

        /**
         * The processes the installer must wait for: this one, and the launcher (Ruru.exe) that started it, which still
         * holds Ruru.exe open for a moment after this one ends.
         */
        fun ownProcesses(): List<Long> {
            val self = ProcessHandle.current()
            val launcher = self.parent().filter { it.info().command().map { c -> c.endsWith("Ruru.exe", ignoreCase = true) }.orElse(false) }
            return listOf(self.pid()) + launcher.map { listOf(it.pid()) }.orElse(emptyList())
        }

        private fun openInBrowser(url: String): Boolean = runCatching {
            java.awt.Desktop.getDesktop().browse(URI.create(url))
            true
        }.getOrDefault(false)

        /**
         * On every start, clears what failed or finished updates (and the Equalizer APO download) left in the two work
         * folders under [tempRoot]. Runs in the background and never touches anything outside those two folders.
         */
        fun cleanLeftovers(scope: CoroutineScope, tempRoot: Path, version: String, log: (String) -> Unit = {}) {
            scope.launch(Dispatchers.IO) {
                runCatching {
                    val updates = UpdateLeftovers.sweep(tempRoot.resolve(UPDATE_FOLDER), version)
                    val apo = UpdateLeftovers.sweep(tempRoot.resolve(APO_FOLDER), null)
                    if (updates.isNotEmpty() || apo.isNotEmpty()) log("Cleared old update files: ${(updates + apo).joinToString()}")
                }
            }
        }

        const val UPDATE_FOLDER = "ruru-update"
        const val APO_FOLDER = "ruru-apo"
    }
}
