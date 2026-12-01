package io.github.langkurst.ruru.app.eq

import java.io.ByteArrayOutputStream
import java.nio.charset.Charset
import java.util.concurrent.TimeUnit

/**
 * Runs a small system program (reg.exe) and returns what it wrote, without ever waiting on it for ever.
 * The output is read on its own thread: reading it on the caller's thread before waiting would block the
 * caller for as long as the program runs, whatever timeout was asked for.
 */
object ChildProcess {
    /**
     * The code page a Windows console program writes its text in (the OEM one, not the UTF-8 Java assumes).
     * Main sets it on Windows; elsewhere it stays null and the platform's own charset is used.
     */
    @Volatile var consoleCharset: Charset? = null

    /** The output (both streams) and exit code, or null when the program is missing or did not finish within [timeoutMs]. */
    fun run(command: List<String>, timeoutMs: Long = 5_000, charset: Charset? = null): CommandOutput? = runCatching {
        val process = ProcessBuilder(command).redirectErrorStream(true).start()
        process.outputStream.close()
        val bytes = ByteArrayOutputStream()
        val reader = Thread({ runCatching { process.inputStream.copyTo(bytes) } }, "ruru-child-output").apply { isDaemon = true; start() }
        val finished = process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
        if (!finished) {
            process.destroyForcibly()
            return@runCatching null
        }
        // The program has ended, so the pipe is closed and the reader is about to finish.
        reader.join(500)
        CommandOutput(process.exitValue(), bytes.toByteArray().toString(charset ?: consoleCharset ?: Charset.defaultCharset()))
    }.getOrNull()

    /** The charset for a Windows code page number (850, 437, 866...), or null when this runtime has no such charset. */
    fun charsetOfCodePage(codePage: Int): Charset? =
        listOf("MS$codePage", "cp$codePage", "windows-$codePage", "IBM$codePage", "x-IBM$codePage").firstNotNullOfOrNull { runCatching { Charset.forName(it) }.getOrNull() }
}
