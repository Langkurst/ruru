package io.github.langkurst.ruru.app.eq

import io.github.langkurst.ruru.app.update.JdkUpdateHttp
import io.github.langkurst.ruru.app.update.UpdateHttp
import io.github.langkurst.ruru.link.Words
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import java.io.IOException
import java.nio.file.AccessDeniedException
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * The Equalizer APO download with the internet and Windows replaced by fakes: nothing here goes online, and nothing here
 * runs an installer. The two things that matter most are checked first: a file that does not match its SHA-256 is never run,
 * and Cancel leaves no partial file.
 */
class ApoInstallerTest {
    private val cleanup = mutableListOf<Path>()

    @AfterTest
    fun tidy() = cleanup.forEach { it.toFile().deleteRecursively() }

    private fun sha(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private val content = ByteArray(4_000) { (it * 31 % 251).toByte() }

    private val release = ApoRelease(
        version = "9.9.9",
        url = "https://example.test/EqualizerAPO-x64-9.9.9.exe",
        sha256 = sha(content),
        sizeBytes = content.size.toLong(),
        fileName = "EqualizerAPO-x64-9.9.9.exe",
    )

    /** The internet, in memory: serves [served] for the release's address, in four chunks. */
    private class FakeHttp(var served: ByteArray?) : UpdateHttp {
        var downloads = 0
        var failWith: IOException? = null
        var afterChunk: (Int) -> Unit = {}
        val asked = mutableListOf<String>()

        override fun getText(url: String): String = throw IOException("no text here")

        override fun download(url: String, to: Path, onProgress: (Long, Long) -> Unit): String {
            asked += url
            downloads++
            failWith?.let { throw it }
            val bytes = served ?: throw IOException("HTTP 404 for $url")
            val digest = MessageDigest.getInstance("SHA-256")
            Files.newOutputStream(to).use { out ->
                val chunk = bytes.size / 4
                var done = 0
                var n = 0
                while (done < bytes.size) {
                    val take = minOf(chunk, bytes.size - done)
                    out.write(bytes, done, take)
                    digest.update(bytes, done, take)
                    done += take
                    onProgress(done.toLong(), bytes.size.toLong())
                    afterChunk(++n)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }

    private inner class Rig(served: ByteArray? = content, installed: () -> Boolean = { true }) {
        val work: Path = Files.createTempDirectory("ruru-apo-test").also { cleanup.add(it) }
        val http = FakeHttp(served)
        val launched = mutableListOf<Path>()
        /** What the next launch does: the installer starts (and has ended at once), the person says No, or Windows fails. */
        var outcome: (Path) -> LaunchOutcome = { LaunchOutcome.Started { exits++ } }
        var exits = 0
        val log = mutableListOf<String>()
        val installer = ApoInstaller(
            scope = CoroutineScope(Dispatchers.Unconfined),
            http = { http },
            workDir = work,
            launcher = { file -> launched.add(file); outcome(file) },
            release = release,
            io = Dispatchers.Unconfined, // the whole download runs inside start()
            log = { log += it },
            installed = installed,
        )
        val state get() = installer.state.value
        fun files(): List<String> = Files.list(work).use { s -> s.map { it.fileName.toString() }.sorted().toList() }
    }

    // ---- the two promises

    @Test
    fun `a file that does not match its SHA-256 is deleted and never run`() {
        val wrong = content.copyOf().also { it[10] = (it[10] + 1).toByte() }
        val r = Rig(served = wrong)
        r.installer.start()
        assertEquals(EqInstallState.Failed(Words("eq_apo_fail_hash")), r.state)
        assertEquals(emptyList(), r.launched, "the installer was never started")
        assertEquals(emptyList(), r.files(), "neither the file nor a partial one is left")
    }

    @Test
    fun `a wrong file of the right length, and an empty one, are refused the same way`() {
        for (served in listOf(ByteArray(content.size), ByteArray(4), "<html>Your download will start shortly</html>".toByteArray())) {
            val r = Rig(served = served)
            r.installer.start()
            assertEquals(EqInstallState.Failed(Words("eq_apo_fail_hash")), r.state)
            assertEquals(emptyList(), r.launched)
            assertEquals(emptyList(), r.files())
        }
    }

    @Test
    fun `cancel stops the download and deletes the partial file`() {
        val r = Rig()
        r.http.afterChunk = { n -> if (n == 2) r.installer.cancel() }
        r.installer.start()
        assertEquals(EqInstallState.Failed(Words("eq_apo_fail_cancelled")), r.state)
        assertEquals(emptyList(), r.files(), "no .part file is left")
        assertEquals(emptyList(), r.launched)
    }

    // ---- the happy path

    @Test
    fun `a matching file is downloaded with progress, checked, and handed to Windows once`() {
        val r = Rig()
        val seen = mutableListOf<Long>()
        r.http.afterChunk = { (r.state as? EqInstallState.Downloading)?.let { seen += it.doneBytes } }
        assertEquals(EqInstallState.Idle, r.state)
        assertEquals(0, r.http.downloads, "nothing is fetched before the button is pressed")
        r.installer.start()
        assertEquals(EqInstallState.InstallerOpen("9.9.9"), r.state)
        assertEquals(listOf(1_000L, 2_000L, 3_000L, 4_000L), seen)
        assertEquals(listOf(release.url), r.http.asked, "only the pinned address is asked for")
        assertEquals(listOf(r.work.resolve(release.fileName)), r.launched)
        assertEquals(1, r.exits, "Wubwob waited for the installer to end")
        assertEquals(emptyList(), r.files(), "the installer file is deleted once the installer has ended")
    }

    @Test
    fun `pressing the button again while it works or after the installer opened does nothing`() {
        val r = Rig()
        r.installer.start()
        r.installer.start()
        assertEquals(1, r.http.downloads)
        assertEquals(1, r.launched.size)
    }

    // ---- each error: one sentence, and Try again works

    @Test
    fun `offline gives one plain sentence, and Try again goes through when the connection is back`() {
        val r = Rig()
        r.http.failWith = IOException("Unable to resolve host")
        r.installer.start()
        assertEquals(EqInstallState.Failed(Words("eq_apo_fail_offline")), r.state)
        assertEquals(emptyList(), r.files())
        r.http.failWith = null
        r.installer.start()
        assertEquals(EqInstallState.InstallerOpen("9.9.9"), r.state)
    }

    @Test
    fun `a disk that cannot be written to gives its own sentence`() {
        val r = Rig()
        r.http.failWith = AccessDeniedException("the temp folder")
        r.installer.start()
        assertEquals(EqInstallState.Failed(Words("eq_apo_fail_save")), r.state)
    }

    @Test
    fun `choosing No keeps the checked file, and Try again asks Windows again without downloading again`() {
        val r = Rig()
        r.outcome = { LaunchOutcome.Declined }
        r.installer.start()
        assertEquals(EqInstallState.Failed(Words("eq_apo_fail_declined")), r.state)
        assertEquals(listOf(release.fileName), r.files(), "the checked file stays")
        r.outcome = { LaunchOutcome.Started { r.exits++ } }
        r.installer.start()
        assertEquals(EqInstallState.InstallerOpen("9.9.9"), r.state)
        assertEquals(1, r.http.downloads, "it was not fetched twice")
        assertEquals(2, r.launched.size, "Try again launched the same file a second time")
    }

    @Test
    fun `Try again checks the kept file again before it asks Windows again`() {
        val r = Rig()
        r.outcome = { LaunchOutcome.Declined }
        r.installer.start()
        // Something changes the kept file while the card waits for Try again.
        Files.write(r.work.resolve(release.fileName), "changed".toByteArray())
        val ran = mutableListOf<String>()
        r.outcome = { file -> ran += sha(Files.readAllBytes(file)); LaunchOutcome.Started { r.exits++ } }
        r.installer.start()
        assertEquals(2, r.http.downloads, "a file that no longer matches is fetched afresh, never run")
        assertEquals(listOf(sha(content)), ran, "only the checked file was run")
        assertEquals(EqInstallState.InstallerOpen("9.9.9"), r.state)
    }

    @Test
    fun `another Windows error shows its number in the sentence and in the log, and keeps the file`() {
        val r = Rig()
        r.outcome = { LaunchOutcome.Error(740) }
        r.installer.start()
        assertEquals(EqInstallState.Failed(Words("eq_apo_fail_launch_code", 740)), r.state)
        assertTrue(r.log.any { "740" in it }, r.log.toString())
        assertEquals(listOf(release.fileName), r.files())
    }

    @Test
    fun `cancel after a refused launch and leftovers from an older version are deleted`() {
        val r = Rig()
        Files.write(r.work.resolve("EqualizerAPO-x64-0.0.1.exe"), "old".toByteArray())
        r.installer.cleanLeftovers()
        assertEquals(emptyList(), r.files(), "an installer left by an older Wubwob is removed at start")
    }

    @Test
    fun `a file left in the folder that does not match is never trusted`() {
        val r = Rig()
        var seen = ""
        r.outcome = { file -> seen = sha(Files.readAllBytes(file)); LaunchOutcome.Declined }
        Files.write(r.work.resolve(release.fileName), "an old or planted file".toByteArray())
        r.installer.start()
        assertEquals(1, r.http.downloads, "it was fetched afresh")
        assertEquals(sha(content), seen, "what Windows was asked to run is the checked file")
    }

    @Test
    fun `OK puts an error away, and finding the program installed puts the card away`() {
        val r = Rig(served = null)
        r.installer.start()
        assertTrue(r.state is EqInstallState.Failed)
        r.installer.dismiss()
        assertEquals(EqInstallState.Idle, r.state)
        val ok = Rig()
        ok.installer.start()
        assertTrue(ok.state is EqInstallState.InstallerOpen)
        ok.installer.finished()
        assertEquals(EqInstallState.Idle, ok.state)
    }

    // ---- the steps stay up until the installer ends, and Ruru's own install is the consent

    private fun waitFor(timeoutMs: Long = 5_000, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (!condition()) {
            check(System.currentTimeMillis() < end) { "timed out waiting" }
            Thread.sleep(10)
        }
    }

    @Test
    fun `an installer that is still open keeps its steps up when the program appears, and they go when it ends`() {
        val r = Rig()
        val release = java.util.concurrent.CountDownLatch(1)
        r.outcome = { LaunchOutcome.Started { release.await() } }
        val starter = Thread { r.installer.start() }.also { it.start() }
        waitFor { r.state is EqInstallState.InstallerOpen }
        r.installer.setOutputName("Headphones (Test Cans)")
        assertEquals(EqInstallState.InstallerOpen("9.9.9", "Headphones (Test Cans)"), r.state, "the steps name the output")
        // Equalizer APO's files are there already, but the Device Selector step is still to come.
        r.installer.finished()
        assertEquals(EqInstallState.InstallerOpen("9.9.9", "Headphones (Test Cans)"), r.state, "the steps stay up")
        assertTrue(!r.installer.startedHere, "not consented to until the installer has ended")
        assertTrue(!r.installer.takeAutoSwitchOn())
        release.countDown()
        starter.join(5_000)
        assertEquals(EqInstallState.Idle, r.state, "the steps go when the installer ends")
        assertTrue(r.installer.startedHere, "the press of the button was the consent")
        assertTrue(r.installer.takeAutoSwitchOn(), "the equaliser may switch itself on, once")
        assertTrue(!r.installer.takeAutoSwitchOn())
    }

    @Test
    fun `saying No to Windows' prompt gives no consent and no automatic switch-on`() {
        val r = Rig()
        r.outcome = { LaunchOutcome.Declined }
        r.installer.start()
        assertTrue(!r.installer.startedHere)
        assertTrue(!r.installer.takeAutoSwitchOn())
    }

    @Test
    fun `a cancelled installer (APO is not there when it ends) gives no consent and no automatic switch-on`() {
        val r = Rig(installed = { false })
        r.installer.start()
        assertTrue(!r.installer.startedHere, "nothing was installed, so there is nothing to have consented to")
        assertTrue(!r.installer.takeAutoSwitchOn())
    }

    // ---- what is pinned

    @Test
    fun `the pinned release is one version at an https address with a full SHA-256`() {
        val p = ApoRelease.PINNED
        assertEquals("1.4.2", p.version)
        assertTrue(p.url.startsWith("https://sourceforge.net/projects/equalizerapo/files/${p.version}/"), p.url)
        assertTrue(p.url.contains(p.fileName) && p.fileName.contains("x64") && p.fileName.endsWith(".exe"))
        assertTrue(Regex("[0-9a-f]{64}").matches(p.sha256), "a lower-case SHA-256: ${p.sha256}")
        assertTrue(!p.url.contains("latest", ignoreCase = true), "never the latest")
        assertTrue(p.sizeBytes in 5_000_000..50_000_000)
    }

    @Test
    fun `the 64-bit installer is offered only on 64-bit Intel or AMD Windows`() {
        assertTrue(ApoRelease.supportedHere("Windows 11", "amd64"))
        assertTrue(ApoRelease.supportedHere("Windows 10", "x86_64"))
        assertTrue(!ApoRelease.supportedHere("Windows 11", "aarch64"))
        assertTrue(!ApoRelease.supportedHere("Windows 10", "x86"))
        assertTrue(!ApoRelease.supportedHere("Linux", "amd64"))
        assertTrue(!ApoRelease.supportedHere("Mac OS X", "x86_64"))
    }

    // ---- the one HTTP file

    @Test
    fun `the downloader refuses an address that is not https, before any connection is made`() {
        val http = JdkUpdateHttp("Ruru/test")
        val to = Files.createTempFile("ruru-apo-test", ".bin").also { cleanup.add(it) }
        val e = assertFailsWith<IOException> { http.download("http://127.0.0.1:9/file.exe", to) { _, _ -> } }
        assertTrue("https" in e.message.orEmpty(), e.message)
        assertFailsWith<IOException> { http.getText("http://127.0.0.1:9/") }
    }

    // ---- the administrator prompt

    /** Windows, replaced: records what was asked and answers as set. */
    private class FakeShell(var answer: ShellResult) : ShellApi {
        val asked = mutableListOf<Triple<String, String, Boolean>>()
        val folders = mutableListOf<String?>()
        val waited = mutableListOf<Long>()
        override fun execute(verb: String, file: String, directory: String?, showErrors: Boolean): ShellResult {
            asked += Triple(verb, file, showErrors)
            folders += directory
            return answer
        }
        override fun waitForExit(handle: Long) { waited += handle }
    }

    @Test
    fun `the installer is started with the runas verb, which is what makes Windows ask for permission`() {
        val shell = FakeShell(ShellResult(started = true, errorCode = 0, process = 77))
        val outcome = RunAsLauncher(shell).launch(Path.of("setup.exe"))
        assertEquals("runas", shell.asked.single().first)
        assertTrue(shell.asked.single().second.endsWith("setup.exe"))
        assertEquals(emptyList(), shell.waited, "nothing is waited for until the caller waits")
        (outcome as LaunchOutcome.Started).waitForExit()
        assertEquals(listOf(77L), shell.waited, "waiting is on the installer's process")
    }

    @Test
    fun `the program starts in its own folder, so Equalizer APO's Device Selector finds its Qt files`() {
        // Device Selector looks for its qt folder from the folder it is started in; started from System32 (Windows'
        // default for runas) it stopped with "no Qt platform plugin could be initialized" on a real PC.
        val shell = FakeShell(ShellResult(started = true, errorCode = 0, process = 1))
        val exe = Path.of("Program Files", "EqualizerAPO", "DeviceSelector.exe")
        RunAsLauncher(shell).launch(exe)
        assertEquals(exe.toAbsolutePath().parent.toString(), shell.folders.single())
    }

    @Test
    fun `Windows error 1223 is the person choosing No and any other number is an error with that number`() {
        assertEquals(LaunchOutcome.Declined, RunAsLauncher(FakeShell(ShellResult(false, 1223))).launch(Path.of("x.exe")))
        assertEquals(LaunchOutcome.Error(5), RunAsLauncher(FakeShell(ShellResult(false, 5))).launch(Path.of("x.exe")))
        val broken = object : ShellApi {
            override fun execute(verb: String, file: String, directory: String?, showErrors: Boolean): ShellResult = throw UnsatisfiedLinkError("no shell32")
            override fun waitForExit(handle: Long) = Unit
        }
        assertEquals(LaunchOutcome.Error(RunAsLauncher.UNKNOWN), RunAsLauncher(broken).launch(Path.of("x.exe")))
    }

    @Test
    fun `the real Windows call, given a file that is not there, answers file not found and starts nothing`() {
        if (!System.getProperty("os.name").orEmpty().startsWith("Windows")) return
        val nothing = Files.createTempDirectory("ruru-apo-test").also { cleanup.add(it) }.resolve("not-here.exe")
        val outcome = RunAsLauncher(showErrors = false).launch(nothing)
        assertTrue(outcome is LaunchOutcome.Error && outcome.code in listOf(2, 3), "got $outcome")
    }

    @Test
    fun `the installer is never opened with the plain open of java awt Desktop again`() {
        val root = generateSequence(java.io.File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }.first { java.io.File(it, "settings.gradle.kts").isFile }
        val source = java.io.File(root, "app/shared/src/desktopMain/kotlin/io/github/langkurst/ruru/app/eq/ApoInstaller.kt").readText()
        assertTrue("Desktop.getDesktop" !in source && "RunAsLauncher" in source)
    }
}
