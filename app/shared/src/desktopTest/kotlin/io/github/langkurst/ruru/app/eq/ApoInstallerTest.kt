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

    private inner class Rig(served: ByteArray? = content) {
        val work: Path = Files.createTempDirectory("ruru-apo-test").also { cleanup.add(it) }
        val http = FakeHttp(served)
        val launched = mutableListOf<Path>()
        var launchFails: IOException? = null
        val log = mutableListOf<String>()
        val installer = ApoInstaller(
            scope = CoroutineScope(Dispatchers.Unconfined),
            http = { http },
            workDir = work,
            launch = { file -> launchFails?.let { throw it }; launched.add(file) },
            release = release,
            io = Dispatchers.Unconfined, // the whole download runs inside start()
            log = { log += it },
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
        assertEquals(listOf(release.fileName), r.files())
        assertEquals(sha(content), sha(Files.readAllBytes(r.launched.single())))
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
    fun `windows refusing the installer keeps the checked file, and Try again reuses it without downloading again`() {
        val r = Rig()
        r.launchFails = IOException("The operation was canceled by the user")
        r.installer.start()
        assertEquals(EqInstallState.Failed(Words("eq_apo_fail_launch")), r.state)
        assertEquals(listOf(release.fileName), r.files(), "the checked file stays")
        r.launchFails = null
        r.installer.start()
        assertEquals(EqInstallState.InstallerOpen("9.9.9"), r.state)
        assertEquals(1, r.http.downloads, "it was not fetched twice")
        assertEquals(1, r.launched.size)
    }

    @Test
    fun `a file left in the folder that does not match is never trusted`() {
        val r = Rig()
        Files.write(r.work.resolve(release.fileName), "an old or planted file".toByteArray())
        r.installer.start()
        assertEquals(1, r.http.downloads, "it was fetched afresh")
        assertEquals(sha(content), sha(Files.readAllBytes(r.launched.single())))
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
}
