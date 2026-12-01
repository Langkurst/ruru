package io.github.langkurst.ruru.app.eq

import java.nio.charset.Charset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A small program the tests start as a child process: it either writes bytes and ends, or writes a byte and then hangs. */
object ChildMain {
    @JvmStatic
    fun main(args: Array<String>) {
        System.out.write(byteArrayOf(0x82.toByte(), '\n'.code.toByte()))
        System.out.flush()
        if (args.firstOrNull() == "hang") Thread.sleep(60_000)
    }
}

class ChildProcessTest {
    private fun child(vararg args: String): List<String> = listOf(
        javaExe, "-cp", System.getProperty("java.class.path"), "io.github.langkurst.ruru.app.eq.ChildMain",
    ) + args

    private val javaExe: String = java.nio.file.Path.of(System.getProperty("java.home"), "bin", "java").toString()

    @Test
    fun `output is decoded with the console code page, not UTF-8`() {
        val out = assertNotNull(ChildProcess.run(child(), charset = Charset.forName("IBM850")))
        assertEquals(0, out.exitCode)
        assertEquals("\u00E9", out.text.trim())
        // The same byte read as UTF-8 is not an e acute: this is the bug being guarded.
        val utf8 = assertNotNull(ChildProcess.run(child(), charset = Charsets.UTF_8))
        assertTrue("\u00E9" !in utf8.text)
    }

    @Test
    fun `a program that hangs after writing is given up on at the timeout`() {
        val started = System.nanoTime()
        val out = ChildProcess.run(child("hang"), timeoutMs = 1_500)
        val tookMs = (System.nanoTime() - started) / 1_000_000
        assertNull(out)
        assertTrue(tookMs < 10_000, "the timeout did not fire: waited $tookMs ms")
    }

    @Test
    fun `a missing program is null`() {
        assertNull(ChildProcess.run(listOf("ruru-no-such-program-xyz")))
    }

    @Test
    fun `code page numbers map to charsets`() {
        assertEquals("IBM850", ChildProcess.charsetOfCodePage(850)?.name())
        assertNull(ChildProcess.charsetOfCodePage(1))
    }
}
