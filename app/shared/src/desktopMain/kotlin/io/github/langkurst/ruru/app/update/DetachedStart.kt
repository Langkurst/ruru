package io.github.langkurst.ruru.app.update

import io.github.langkurst.ruru.app.eq.JnaShell
import java.io.File
import java.nio.file.Paths

/**
 * Starts the installer so that it belongs to nobody: not to Ruru's process, not to its pipes, and not to its folder.
 *
 * On Windows Java's own ProcessBuilder made the setup a child of Ruru, with a pipe to Ruru on its input and Ruru's
 * install folder as its working folder, and Ruru then spent seconds shutting down while the setup was already asking
 * it to close. Here the shell starts it instead (ShellExecuteEx, no handle kept), from the temporary folder.
 * On macOS and Linux the script runs under `nohup` in the background with nothing attached.
 */
class DetachedStart(
    private val windows: Boolean = System.getProperty("os.name").orEmpty().startsWith("Windows"),
    private val shell: (file: String, parameters: String, directory: String?, hidden: Boolean) -> Int = JnaShell::openDetached,
    private val process: (List<String>) -> Unit = ::startProcess,
    private val tempDir: String = System.getProperty("java.io.tmpdir").orEmpty(),
) {
    fun start(command: List<String>) {
        require(command.isNotEmpty()) { "No command to start" }
        if (!windows) {
            process(background(command))
            return
        }
        val file = command.first()
        val code = try {
            shell(file, command.drop(1).joinToString(" ") { quote(it) }, workingFolder(file), file.endsWith("cmd.exe", ignoreCase = true))
        } catch (e: Throwable) {
            // No JNA library at all (UnsatisfiedLinkError, a security program): the old way still works.
            -1
        }
        if (code != 0) process(command)
    }

    /** The folder the new process starts in: never Ruru's own install folder, which the setup is about to replace. */
    private fun workingFolder(file: String): String? {
        if (tempDir.isBlank()) return null
        val parent = runCatching { Paths.get(file).parent?.toString() }.getOrNull()
        return if (parent != null && File(parent).isDirectory) parent else tempDir
    }

    companion object {
        /** One argument as the Windows command line reads it. */
        fun quote(argument: String): String {
            if (argument.isNotEmpty() && argument.none { it == ' ' || it == '\t' || it == '"' }) return argument
            val out = StringBuilder("\"")
            var slashes = 0
            for (c in argument) {
                when (c) {
                    '\\' -> slashes++
                    '"' -> { out.append("\\".repeat(slashes * 2 + 1)).append('"'); slashes = 0 }
                    else -> { out.append("\\".repeat(slashes)).append(c); slashes = 0 }
                }
            }
            return out.append("\\".repeat(slashes * 2)).append('"').toString()
        }

        /** `nohup <command> &` with the three standard streams closed, so the script outlives Ruru and any terminal it came from. */
        fun background(command: List<String>): List<String> =
            listOf("/bin/sh", "-c", "nohup \"\$@\" >/dev/null 2>&1 </dev/null &", "ruru-start") + command

        private fun startProcess(command: List<String>) {
            ProcessBuilder(command)
                .redirectInput(ProcessBuilder.Redirect.from(File(if (System.getProperty("os.name").orEmpty().startsWith("Windows")) "NUL" else "/dev/null")))
                .redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .start()
        }
    }
}
