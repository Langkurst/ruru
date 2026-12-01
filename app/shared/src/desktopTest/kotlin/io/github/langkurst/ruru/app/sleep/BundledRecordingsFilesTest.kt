package io.github.langkurst.ruru.app.sleep

import io.github.langkurst.ruru.sleep.sound.BundledRecordings
import io.github.langkurst.ruru.sleep.sound.LoopCut
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The iPhone and Android both read `BundledRecordings.path(id)` and `BundledRecordings.LOOPS_PATH` from the
 * compose resources (IosRecordingLibrary, AndroidRecordings). A file in the wrong place is silently skipped at
 * runtime (the sound falls back to the synthesised one), so this checks the files really are where that code looks.
 */
class BundledRecordingsFilesTest {
    private val resources: File = generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
        .first { File(it, "settings.gradle.kts").isFile }
        .resolve("app/shared/src/commonMain/composeResources")

    @Test fun `every bundled recording has a file where the phones read it`() {
        for (id in BundledRecordings.IDS) {
            val file = File(resources, BundledRecordings.path(id))
            assertTrue(file.isFile && file.length() > 1_000, "$id: no recording at ${BundledRecordings.path(id)}")
        }
    }

    @Test fun `every bundled recording has a loop length`() {
        val loops = File(resources, BundledRecordings.LOOPS_PATH)
        assertTrue(loops.isFile, "${BundledRecordings.LOOPS_PATH} is missing")
        val lengths = BundledRecordings.parseLengths(loops.readText())
        for (id in BundledRecordings.IDS) {
            val n = lengths[id]
            assertTrue(n != null && n > LoopCut.PAD, "$id: no usable loop length in loops.txt")
        }
        assertEquals(BundledRecordings.IDS, lengths.keys, "loops.txt lists sounds that are not bundled, or misses some")
    }

    @Test fun `no recording sits in the folder without being used`() {
        val onDisk = File(resources, BundledRecordings.DIR).listFiles { f -> f.extension == "m4a" }!!.map { it.nameWithoutExtension }.toSet()
        assertEquals(BundledRecordings.IDS, onDisk)
    }
}
