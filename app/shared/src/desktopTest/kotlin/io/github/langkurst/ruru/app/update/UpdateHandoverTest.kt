package io.github.langkurst.ruru.app.update

import io.github.langkurst.ruru.app.QuickExit
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.attribute.FileTime
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** How Ruru hands over to the installer: the detached start, the wait for Ruru to end, the quick exit and the clean-up of old files. */
class UpdateHandoverTest {
    private val cleanup = mutableListOf<Path>()
    private fun temp(): Path = Files.createTempDirectory("ruru-handover-test").also { cleanup.add(it) }

    @AfterTest
    fun tidy() = cleanup.forEach { it.toFile().deleteRecursively() }

    private val windows = System.getProperty("os.name").orEmpty().startsWith("Windows")

    // ---- DetachedStart

    private class Call(val file: String, val parameters: String, val directory: String?, val hidden: Boolean)

    @Test
    fun `on Windows the shell starts the setup from its own folder, not from Ruru's`() {
        val calls = mutableListOf<Call>()
        val processes = mutableListOf<List<String>>()
        val folder = temp()
        val setup = folder.resolve("Ruru-0.3.4-setup.exe").toString()
        DetachedStart(windows = true, shell = { f, p, d, h -> calls += Call(f, p, d, h); 0 }, process = { processes += it }, tempDir = "T")
            .start(listOf(setup, "/VERYSILENT", "/LOG=C:\\a b\\x.log"))
        assertEquals(emptyList(), processes, "no Java child process when the shell worked")
        val c = calls.single()
        assertEquals(setup, c.file)
        assertEquals("/VERYSILENT \"/LOG=C:\\a b\\x.log\"", c.parameters)
        assertEquals(folder.toString(), c.directory)
        assertFalse(c.hidden)
    }

    @Test
    fun `a script run through cmd is hidden and starts in the temporary folder`() {
        val calls = mutableListOf<Call>()
        DetachedStart(windows = true, shell = { f, p, d, h -> calls += Call(f, p, d, h); 0 }, process = {}, tempDir = "C:\\Temp")
            .start(listOf("cmd.exe", "/c", "C:\\Temp\\ruru-update\\ruru-update.cmd"))
        val c = calls.single()
        assertEquals("cmd.exe", c.file)
        assertEquals("/c C:\\Temp\\ruru-update\\ruru-update.cmd", c.parameters)
        assertEquals("C:\\Temp", c.directory)
        assertTrue(c.hidden)
    }

    @Test
    fun `when the shell cannot start it the old way still does`() {
        val processes = mutableListOf<List<String>>()
        DetachedStart(windows = true, shell = { _, _, _, _ -> 5 }, process = { processes += it }, tempDir = "T").start(listOf("a.exe", "/x"))
        DetachedStart(windows = true, shell = { _, _, _, _ -> throw UnsatisfiedLinkError("no shell32") }, process = { processes += it }, tempDir = "T").start(listOf("b.exe"))
        assertEquals(listOf(listOf("a.exe", "/x"), listOf("b.exe")), processes)
    }

    @Test
    fun `elsewhere the script runs in the background with nothing attached`() {
        val processes = mutableListOf<List<String>>()
        DetachedStart(windows = false, shell = { _, _, _, _ -> error("not on this system") }, process = { processes += it }, tempDir = "/tmp")
            .start(listOf("/bin/sh", "/tmp/ruru-update/ruru-update.sh"))
        val command = processes.single()
        assertEquals(listOf("/bin/sh", "-c"), command.take(2))
        assertTrue("nohup" in command[2] && command[2].endsWith("&"), command[2])
        assertEquals(listOf("/bin/sh", "/tmp/ruru-update/ruru-update.sh"), command.takeLast(2))
    }

    @Test
    fun `arguments are quoted the way Windows reads a command line`() {
        assertEquals("plain", DetachedStart.quote("plain"))
        assertEquals("\"two words\"", DetachedStart.quote("two words"))
        assertEquals("\"say \\\"hi\\\"\"", DetachedStart.quote("say \"hi\""))
        assertEquals("\"C:\\a b\\\\\"", DetachedStart.quote("C:\\a b\\"))
        assertEquals("\"\"", DetachedStart.quote(""))
    }

    // ---- waiting for Ruru to end

    @Test
    fun `the script does not run the setup until the process has ended`() {
        if (!windows) return
        // A stand-in for Ruru that stays alive until the test ends it.
        val ruru = ProcessBuilder("cmd.exe", "/c", "ping -n 60 127.0.0.1 >nul").start()
        val dir = temp()
        val marker = dir.resolve("setup-ran.txt")
        val script = dir.resolve("wait.cmd")
        val lines = Installer.waitLines(listOf(ruru.pid())) + "echo ran > \"$marker\""
        Files.writeString(script, (listOf("@echo off") + lines).joinToString("\r\n", postfix = "\r\n"))
        val runner = ProcessBuilder("cmd.exe", "/c", script.toString()).start()
        try {
            Thread.sleep(3_000)
            assertFalse(Files.exists(marker), "the setup ran while Wubwob was still alive (alive=${ruru.isAlive}, pid=${ruru.pid()}): " + Files.readString(script))
            ruru.descendants().forEach { it.destroyForcibly() }
            ruru.destroyForcibly()
            assertTrue(runner.waitFor(30, TimeUnit.SECONDS), "the script never finished after Wubwob ended")
            assertTrue(Files.exists(marker), "the script reaches its last line once Wubwob has ended")
        } finally {
            runner.destroyForcibly()
            ruru.descendants().forEach { it.destroyForcibly() }
            ruru.destroyForcibly()
        }
    }

    @Test
    fun `a missing process does not hold the script up`() {
        if (!windows) return
        val dir = temp()
        val marker = dir.resolve("ran.txt")
        val script = dir.resolve("wait.cmd")
        // 2147483 is not a running process; the wait must fall straight through (the one-second pause after it aside).
        Files.writeString(script, (listOf("@echo off") + Installer.waitLines(listOf(2147483L)) + "echo ran > \"$marker\"").joinToString("\r\n", postfix = "\r\n"))
        val started = System.nanoTime()
        ProcessBuilder("cmd.exe", "/c", script.toString()).start().waitFor(30, TimeUnit.SECONDS)
        assertTrue(Files.exists(marker))
        assertTrue(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started) < 8_000, "waited for a process that is not there")
    }

    @Test
    fun `the setup script runs the setup with the quiet flags after the wait, from the temporary folder`() {
        val text = Installer.setupScript(Paths.get("C:\\Temp\\ruru-update\\Ruru-0.3.4-setup.exe"), listOf(10L, 20L))
        assertTrue(text.indexOf("PID eq 10") < text.indexOf("PID eq 20") && text.indexOf("PID eq 20") < text.indexOf("Ruru-0.3.4-setup.exe"), text)
        assertTrue("\"C:\\Temp\\ruru-update\\Ruru-0.3.4-setup.exe\" /VERYSILENT /SUPPRESSMSGBOXES /NORESTART /RELAUNCH" in text, text)
        assertTrue("cd /d \"%TEMP%\"" in text, text)
        assertTrue(text.contains("\r\n") && !text.contains("\n\n"), "CRLF lines for cmd")
    }

    @Test
    fun `without a process id the plan keeps the direct command`() {
        val plan = Installer.plan(InstallKind.Setup(Paths.get("C:\\x\\Ruru.exe")), Paths.get("C:\\x\\setup.exe"), Paths.get("C:\\w"))
        assertEquals(listOf("C:\\x\\setup.exe") + Installer.SETUP_FLAGS, plan.command)
        assertEquals(null, plan.scriptName)
    }

    @Test
    fun `the mac script waits for the process to end instead of a fixed pause`() {
        val text = Installer.macScript(Paths.get("/tmp/Ruru.dmg"), Paths.get("/Applications/Ruru.app"), listOf(4242L))
        assertTrue("kill -0 4242" in text && "sleep 2" !in text, text)
        assertTrue("sleep 2" in Installer.macScript(Paths.get("/tmp/Ruru.dmg"), Paths.get("/Applications/Ruru.app")))
    }

    // ---- QuickExit

    @Test
    fun `a close that hangs does not keep Ruru open past its limit`() {
        val exited = CountDownLatch(1)
        val forever = CountDownLatch(1)
        val started = System.nanoTime()
        QuickExit(limitMs = 300, haltAfterMs = 60_000, exit = { exited.countDown() }, halt = {}).now { forever.await() }
        assertTrue(exited.await(2, TimeUnit.SECONDS))
        val took = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)
        assertTrue(took in 250..3_000, "took $took ms")
        forever.countDown()
    }

    @Test
    fun `a fast close exits at once and an exit that stalls is ended outright`() {
        val halted = CountDownLatch(1)
        val order = mutableListOf<String>()
        QuickExit(limitMs = 5_000, haltAfterMs = 100, exit = { order += "exit" }, halt = { halted.countDown() }).now { order += "tidy" }
        assertEquals(listOf("tidy", "exit"), order)
        assertTrue(halted.await(2, TimeUnit.SECONDS), "the watchdog ends the process if exit never returns")
    }

    @Test
    fun `where nothing needs the shutdown hooks the process is ended without them`() {
        val calls = mutableListOf<String>()
        QuickExit(skipHooks = true, exit = { calls += "exit" }, halt = { calls += "halt" }).now { calls += "tidy" }
        assertEquals("tidy", calls.first())
        assertEquals("halt", calls[1])
    }

    // ---- UpdateLeftovers

    private fun file(dir: Path, name: String, ageHours: Long = 0): Path {
        val f = dir.resolve(name)
        Files.writeString(f, "x")
        if (ageHours > 0) Files.setLastModifiedTime(f, FileTime.fromMillis(System.currentTimeMillis() - TimeUnit.HOURS.toMillis(ageHours)))
        return f
    }

    @Test
    fun `old and finished installers, partial downloads, scripts and logs are cleared, a newer download stays`() {
        val dir = temp()
        val old = file(dir, "Ruru-0.3.3-setup.exe")
        val same = file(dir, "Ruru-0.3.4-setup.exe")
        val msi = file(dir, "Ruru-0.3.4.msi")
        val newer = file(dir, "Ruru-0.3.5-setup.exe")
        val part = file(dir, "Ruru-0.3.6-setup.exe.part")
        val script = file(dir, "ruru-update.cmd")
        val log = file(dir, "setup.log")
        val ancient = file(dir, "something.bin", ageHours = 25)
        val recentOther = file(dir, "something-else.bin")
        val removed = UpdateLeftovers.sweep(dir, "0.3.4")
        for (gone in listOf(old, same, msi, part, script, log, ancient)) assertFalse(Files.exists(gone), "${gone.fileName} should be gone")
        for (kept in listOf(newer, recentOther)) assertTrue(Files.exists(kept), "${kept.fileName} should stay")
        assertEquals(7, removed.size)
    }

    @Test
    fun `a newer installer older than a day goes too, and a folder of old files is removed whole`() {
        val dir = temp()
        val newerButOld = file(dir, "Ruru-0.4.0-setup.exe", ageHours = 30)
        val sub = Files.createDirectory(dir.resolve("old-folder"))
        file(sub, "inside.txt")
        Files.setLastModifiedTime(sub, FileTime.fromMillis(System.currentTimeMillis() - TimeUnit.HOURS.toMillis(48)))
        UpdateLeftovers.sweep(dir, "0.3.4")
        assertFalse(Files.exists(newerButOld))
        assertFalse(Files.exists(sub))
    }

    @Test
    fun `the Equalizer APO folder is swept without the version rule`() {
        val dir = temp()
        val partial = file(dir, "EqualizerAPO-x64-1.4.2.exe.part")
        val fresh = file(dir, "EqualizerAPO-x64-1.4.2.exe")
        val stale = file(dir, "EqualizerAPO-old.exe", ageHours = 40)
        UpdateLeftovers.sweep(dir, null)
        assertFalse(Files.exists(partial))
        assertFalse(Files.exists(stale))
        assertTrue(Files.exists(fresh), "a fresh finished download waits for the person to run it")
    }

    @Test
    fun `nothing outside the folder is touched, and a missing folder is fine`() {
        val root = temp()
        val work = Files.createDirectory(root.resolve("ruru-update"))
        val neighbour = Files.createDirectory(root.resolve("other"))
        val outsider = file(neighbour, "Ruru-0.1.0-setup.exe", ageHours = 100)
        val inside = file(work, "Ruru-0.1.0-setup.exe")
        // A link inside the folder that points out of it is removed itself, never followed.
        val link = work.resolve("link-to-other")
        val linked = runCatching { Files.createSymbolicLink(link, neighbour) }.isSuccess
        assertEquals(emptyList(), UpdateLeftovers.sweep(root.resolve("not-there"), "0.3.4"))
        UpdateLeftovers.sweep(work, "0.3.4")
        assertFalse(Files.exists(inside))
        assertTrue(Files.exists(outsider), "a file in another folder must stay")
        assertTrue(Files.exists(neighbour))
        if (linked) assertTrue(Files.exists(outsider))
    }

    @Test
    fun `installer versions are read from the file names`() {
        assertEquals("0.3.4", UpdateLeftovers.installerVersion("Ruru-0.3.4-setup.exe"))
        assertEquals("0.3.4", UpdateLeftovers.installerVersion("Ruru-0.3.4.msi"))
        assertEquals("0.3.4", UpdateLeftovers.installerVersion("Ruru-0.3.4-macos-arm64.dmg"))
        assertEquals(null, UpdateLeftovers.installerVersion("EqualizerAPO-x64-1.4.2.exe"))
        // Names we did not make are only cleared by age.
        assertEquals(null, UpdateLeftovers.reason("notes.bin", 1_000, "0.3.4"))
        assertEquals("older than a day", UpdateLeftovers.reason("notes.bin", UpdateLeftovers.MAX_AGE_MS + 1, "0.3.4"))
        assertEquals("installer for this version or older", UpdateLeftovers.reason("Ruru-0.3.4-setup.exe", 10, "0.3.4"))
        assertEquals(null, UpdateLeftovers.reason("Ruru-0.3.5-setup.exe", 10, "0.3.4"))
    }

    @Test
    fun `the start-up clean-up looks only at the two work folders under the temporary folder`() {
        val root = temp()
        val updates = Files.createDirectory(root.resolve(DesktopUpdates.UPDATE_FOLDER))
        val apo = Files.createDirectory(root.resolve(DesktopUpdates.APO_FOLDER))
        val unrelated = file(root, "Ruru-0.1.0-setup.exe", ageHours = 100)
        val oldUpdate = file(updates, "Ruru-0.1.0-setup.exe")
        val partApo = file(apo, "x.exe.part")
        val done = CountDownLatch(1)
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default)
        DesktopUpdates.cleanLeftovers(scope, root, "0.3.4") { done.countDown() }
        assertTrue(done.await(5, TimeUnit.SECONDS))
        assertFalse(Files.exists(oldUpdate))
        assertFalse(Files.exists(partApo))
        assertTrue(Files.exists(unrelated))
        scope.coroutineContext[kotlinx.coroutines.Job]?.cancel()
    }
}
