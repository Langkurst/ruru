package io.github.langkurst.ruru.vendors

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The README's support table is generated from [SupportMatrix]. This test fails when the two differ.
 * To rewrite the table in the README, run it with RURU_UPDATE_README=1 in the environment:
 * `RURU_UPDATE_README=1 ./gradlew :core:vendors:jvmTest --tests "*ReadmeSupportTableTest"`.
 */
class ReadmeSupportTableTest {
    private val start = "<!-- support-table:start -->"
    private val end = "<!-- support-table:end -->"

    private fun readme(): File {
        var dir: File? = File(System.getProperty("user.dir")).absoluteFile
        while (dir != null) {
            val f = File(dir, "README.md")
            if (f.isFile && f.readText().contains(start)) return f
            dir = dir.parentFile
        }
        error("README.md with the support-table markers was not found above ${System.getProperty("user.dir")}")
    }

    private fun lf(text: String) = text.replace("\r\n", "\n")

    @Test fun `the README table is what SupportMatrix gives`() {
        val file = readme()
        val text = lf(file.readText())
        val from = text.indexOf(start)
        val to = text.indexOf(end)
        assertTrue(from >= 0 && to > from, "README.md needs $start and $end, in that order")
        val expected = lf(SupportMatrix.markdown()).trim()
        if (System.getenv("RURU_UPDATE_README") == "1") {
            val updated = text.substring(0, from + start.length) + "\n" + expected + "\n" + text.substring(to)
            // Keep the file's own line endings (the repository stores LF; a Windows checkout may hold CRLF).
            val crlf = file.readText().contains("\r\n")
            file.writeText(if (crlf) updated.replace("\n", "\r\n") else updated)
            return
        }
        val actual = text.substring(from + start.length, to).trim()
        assertEquals(
            expected, actual,
            "README.md's support table is out of date. Regenerate it: RURU_UPDATE_README=1 ./gradlew :core:vendors:jvmTest --tests \"*ReadmeSupportTableTest\"",
        )
    }

    @Test fun `the README names every maker of the table in its affiliation line`() {
        val text = lf(readme().readText())
        val line = text.substringAfter("## Not affiliated").substringBefore("## Licence")
        for (name in listOf("Bose", "Sony", "Sennheiser", "Soundcore", "JBL", "Harman", "Skullcandy", "Apple", "Beats", "Logitech")) {
            assertTrue(line.contains(name), "the affiliation paragraph should name $name")
        }
        assertTrue(line.contains("trademarks of"), "it should say the names are trademarks of their owners")
    }
}
