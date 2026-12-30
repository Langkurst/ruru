package io.github.langkurst.ruru.app.update

import java.nio.file.Path

/**
 * What to start to install a downloaded file and open Ruru again: a [command], and the text of a
 * small script it runs ([scriptName] in the update folder), when the job takes more than one step.
 * Nothing here asks for administrator rights: the installs are all per-user.
 */
class InstallPlan(val command: List<String>, val scriptName: String? = null, val scriptText: String? = null)

object Installer {
    /** Silent flags of the setup program (see packaging/windows). /RELAUNCH opens Ruru when it is done. */
    val SETUP_FLAGS = listOf("/VERYSILENT", "/SUPPRESSMSGBOXES", "/NORESTART", "/RELAUNCH")

    /**
     * [waitFor] are the process ids that must be gone before anything is installed: Ruru's own, and its launcher's.
     * The setup program gives up quietly (it cannot close a Ruru that is still shutting down) if it starts too early,
     * so the scripts wait, up to about 20 seconds, until those processes have really ended. Empty keeps a fixed pause.
     */
    fun plan(kind: InstallKind, file: Path, scriptDir: Path, waitFor: List<Long> = emptyList()): InstallPlan = when (kind) {
        is InstallKind.Setup ->
            if (waitFor.isEmpty()) {
                InstallPlan(listOf(file.toString()) + SETUP_FLAGS)
            } else {
                val script = scriptDir.resolve(CMD_SCRIPT)
                InstallPlan(listOf("cmd.exe", "/c", script.toString()), CMD_SCRIPT, setupScript(file, waitFor))
            }
        is InstallKind.Msi -> {
            val script = scriptDir.resolve(CMD_SCRIPT)
            InstallPlan(listOf("cmd.exe", "/c", script.toString()), CMD_SCRIPT, msiScript(file, kind.appExe, waitFor))
        }
        is InstallKind.MacApp -> {
            val script = scriptDir.resolve(MAC_SCRIPT)
            InstallPlan(listOf("/bin/sh", script.toString()), MAC_SCRIPT, macScript(file, kind.bundle, waitFor))
        }
        InstallKind.Other -> throw IllegalStateException("This copy of Wubwob can't install updates by itself")
    }

    /** cmd lines that wait (about 20 s at most) for each process in [pids] to end, then a second for its launcher to let go of Ruru.exe. */
    internal fun waitLines(pids: List<Long>): List<String> = if (pids.isEmpty()) listOf("${SYS}\\ping.exe -n 3 127.0.0.1 >nul") else
        pids.flatMapIndexed { i, pid ->
            listOf(
                "set /a tries=0",
                ":wait$i",
                "${SYS}\\tasklist.exe /FI \"PID eq $pid\" /FO CSV /NH 2>nul | ${SYS}\\find.exe \"\"\"$pid\"\"\" >nul",
                "if errorlevel 1 goto gone$i",
                "set /a tries+=1",
                "if %tries% geq 40 goto gone$i",
                "${SYS}\\ping.exe -n 2 127.0.0.1 >nul",
                "goto wait$i",
                ":gone$i",
            )
        } + "${SYS}\\ping.exe -n 2 127.0.0.1 >nul"

    /**
     * The setup program, started only once Ruru has ended. Started at once, it finds Ruru still open, cannot close it
     * ("Some applications could not be shut down") and quietly installs nothing, which is what the 0.3.3 update did.
     */
    internal fun setupScript(setup: Path, waitFor: List<Long>): String = (listOf(
        "@echo off",
        "rem Waits for Wubwob to close, then runs the setup program, which opens the new Wubwob when it is done.",
    ) + waitLines(waitFor) + listOf(
        "cd /d \"%TEMP%\"",
        "\"${cmd(setup)}\" ${SETUP_FLAGS.joinToString(" ")}",
    )).joinToString(CRLF, postfix = CRLF)

    /** A per-user MSI upgrades without an administrator. msiexec doesn't make cmd wait, so `start /wait` does. */
    internal fun msiScript(msi: Path, appExe: Path, waitFor: List<Long> = emptyList()): String = (listOf(
        "@echo off",
        "rem Waits for Wubwob to close, installs the new version, opens Wubwob again.",
    ) + waitLines(waitFor) + listOf(
        "start \"\" /wait msiexec /i \"${cmd(msi)}\" /qn /norestart",
        "start \"\" \"${cmd(appExe)}\"",
    )).joinToString(CRLF, postfix = CRLF)

    /** Mounts the disk image without showing it, swaps in the new app if the folder is writable, else shows the image in Finder. */
    internal fun macScript(dmg: Path, bundle: Path, waitFor: List<Long> = emptyList()): String = """
        #!/bin/sh
        # Waits for Ruru to close, copies the new app over it, opens it again.
        APP=${sh(bundle.toString())}
        DMG=${sh(dmg.toString())}
        ${if (waitFor.isEmpty()) "sleep 2" else "N=0; while kill -0 ${waitFor.first()} 2>/dev/null && [ \"${'$'}N\" -lt 100 ]; do sleep 0.2; N=${'$'}((N+1)); done; sleep 0.5"}
        MNT=${'$'}(mktemp -d /tmp/ruru-update.XXXXXX) || exit 1
        if ! hdiutil attach -nobrowse -readonly -mountpoint "${'$'}MNT" "${'$'}DMG" >/dev/null 2>&1; then
          rmdir "${'$'}MNT" 2>/dev/null
          open "${'$'}DMG"
          exit 0
        fi
        DONE=0
        if [ -w "${'$'}(dirname "${'$'}APP")" ] && [ -d "${'$'}MNT/Ruru.app" ]; then
          # The old app is moved aside, not deleted, until the new one is in place; if the swap fails it is put back.
          rm -rf "${'$'}APP.new" "${'$'}APP.old"
          if ditto "${'$'}MNT/Ruru.app" "${'$'}APP.new" && mv "${'$'}APP" "${'$'}APP.old" && mv "${'$'}APP.new" "${'$'}APP"; then
            DONE=1
            rm -rf "${'$'}APP.old"
          else
            [ -d "${'$'}APP" ] || mv "${'$'}APP.old" "${'$'}APP" 2>/dev/null
            rm -rf "${'$'}APP.new"
          fi
        fi
        hdiutil detach "${'$'}MNT" -force >/dev/null 2>&1
        rmdir "${'$'}MNT" 2>/dev/null
        if [ "${'$'}DONE" = 1 ]; then open -n "${'$'}APP"; else open "${'$'}DMG"; fi
        """.trimIndent() + "\n"

    /** A path inside a double-quoted cmd string: % would be read as a variable. */
    private fun cmd(p: Path): String = p.toString().replace("%", "%%")

    /** A word for /bin/sh in single quotes. */
    private fun sh(s: String): String = "'" + s.replace("'", "'\\''") + "'"

    /** Where cmd finds the system tools, whatever else (Git, for one) puts a different find.exe earlier on the PATH. */
    private const val SYS = "%SystemRoot%\\System32"
    private const val CRLF = "\r\n"
    private const val CMD_SCRIPT = "ruru-update.cmd"
    private const val MAC_SCRIPT = "ruru-update.sh"
}
