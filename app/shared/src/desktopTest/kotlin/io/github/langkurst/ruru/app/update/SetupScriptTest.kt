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

    /** The two shortcuts from before the app was renamed: one file each, by its full name. New ones are made in [Icons]. */
    private val OLD_SHORTCUTS = setOf(
        """Type: files; Name: "{autoprograms}\Ruru.lnk"""",
        """Type: files; Name: "{autodesktop}\Ruru.lnk"""",
    )

    private fun section(name: String): List<String> =
        script.dropWhile { it.trim() != "[$name]" }.drop(1).takeWhile { !it.trim().startsWith("[") }
            .map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith(";") }

    @Test
    fun `an update clears the old jars and runtime before copying`() {
        val deletes = section("InstallDelete")
        assertTrue(deletes.isNotEmpty(), "ruru.iss needs an [InstallDelete] section so an update does not leave old jars behind")
        val folders = deletes.filterNot { it in OLD_SHORTCUTS }
        val names = folders.map { Regex("""Name:\s*"([^"]+)"""").find(it)?.groupValues?.get(1) }
        assertEquals(listOf("{app}\\app", "{app}\\runtime"), names.sortedBy { it.orEmpty() }, "exactly the app and runtime folders")
        assertTrue(folders.all { it.startsWith("Type: filesandordirs;") }, "folders go with their contents")
    }

    @Test
    fun `the clean-up never reaches the folder itself or anything the person keeps`() {
        // Ruru's settings are in the registry and its other data in %LOCALAPPDATA%\Ruru; neither is inside {app}.
        val deletes = section("InstallDelete")
        assertTrue(deletes.isNotEmpty(), "ruru.iss needs an [InstallDelete] section")
        val names = deletes.filterNot { it in OLD_SHORTCUTS }.map { Regex("""Name:\s*"([^"]+)"""").find(it)?.groupValues?.get(1) ?: "" }
        assertEquals(setOf("{app}\\app", "{app}\\runtime"), names.toSet(), "only these two folders, nothing that is {app} itself or outside it: $names")
    }

    @Test
    fun `the install check plants stale files and requires them gone`() {
        val lines = File(root, "packaging/windows/check-setup.ps1").readLines().map { it.trim() }.filterNot { it.startsWith("#") }
        fun has(text: String) = lines.any { text in it }
        assertTrue(has("stale-old-version.jar") && has("Set-Content -Path \$staleJar") && has("if (Test-Path \$staleJar)"), "check-setup.ps1 must plant an old jar and fail when it is still there after the update")
        assertTrue(has("if (Test-Path \$staleRuntime)"), "check-setup.ps1 must fail when an old runtime file is still there after the update")
    }
}
