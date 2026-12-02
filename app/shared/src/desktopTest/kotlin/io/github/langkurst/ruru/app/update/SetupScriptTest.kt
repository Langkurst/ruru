package io.github.langkurst.ruru.app.update

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Reads packaging/windows/ruru.iss. Every release names its jars differently, so a setup that only copies files over the
 * old folder leaves the old jars behind for good (an install that had been updated a few times held 89 jars, 28 of them
 * unused, 13.6 MB). The setup clears the two folders it owns before it copies; this keeps that from being deleted
 * and from growing into the person's own data.
 */
class SetupScriptTest {
    private val root: File = generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
        .first { File(it, "settings.gradle.kts").isFile }
    private val script: List<String> = File(root, "packaging/windows/ruru.iss").readLines()

    private fun section(name: String): List<String> =
        script.dropWhile { it.trim() != "[$name]" }.drop(1).takeWhile { !it.trim().startsWith("[") }
            .map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith(";") }

    @Test
    fun `an update clears the old jars and runtime before copying`() {
        val deletes = section("InstallDelete")
        assertTrue(deletes.isNotEmpty(), "ruru.iss needs an [InstallDelete] section so an update does not leave old jars behind")
        val names = deletes.map { Regex("""Name:\s*"([^"]+)"""").find(it)?.groupValues?.get(1) }
        assertEquals(listOf("{app}\\app", "{app}\\runtime"), names.sortedBy { it.orEmpty() }, "exactly the app and runtime folders")
        assertTrue(deletes.all { it.startsWith("Type: filesandordirs;") }, "folders go with their contents")
    }

    @Test
    fun `the clean-up never reaches the folder itself or anything the person keeps`() {
        // Ruru's settings are in the registry and its other data in %LOCALAPPDATA%\Ruru; neither is inside {app}.
        val names = section("InstallDelete").mapNotNull { Regex("""Name:\s*"([^"]+)"""").find(it)?.groupValues?.get(1) }
        assertTrue(names.none { it == "{app}" || it.endsWith("\\*") || it.contains("{localappdata}") || it.contains("{userappdata}") }, "only {app}\\app and {app}\\runtime: $names")
    }

    @Test
    fun `the install check plants stale files and requires them gone`() {
        val check = File(root, "packaging/windows/check-setup.ps1").readText()
        assertTrue("stale-old-version.jar" in check && "Test-Path \$staleJar" in check, "check-setup.ps1 must prove an update removes old jars")
    }
}
