package io.github.langkurst.ruru.desktop

import io.github.langkurst.ruru.app.AppModel
import io.github.langkurst.ruru.app.Phase
import io.github.langkurst.ruru.app.QuickExit
import io.github.langkurst.ruru.app.update.DesktopUpdates
import io.github.langkurst.ruru.app.update.DetachedStart
import io.github.langkurst.ruru.app.update.InstallKind
import io.github.langkurst.ruru.app.update.Installer
import io.github.langkurst.ruru.app.update.WinJobs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.File
import java.nio.file.Files
import kotlin.system.exitProcess

/**
 * Measures how Ruru hands over to an installer and how fast it closes, without installing anything.
 * It starts a dummy long-running child (a script that writes a line to a heartbeat file every second for ten
 * seconds) the way the updater starts the installer, then closes Ruru the way the updater does, and prints the
 * moment quit began. The caller times the process end and reads the heartbeat file to see the child carry on.
 *
 *   --mode=old   Java's ProcessBuilder for the child, then the old close (stop the link, then exit with no limit)
 *   --mode=new   the detached start the updater uses now, then QuickExit
 *   --real       use the real Bluetooth platform (the headphones must be on); otherwise the demo headset
 *   --hb=<file>  the heartbeat file
 *   --setup=<exe> --log=<file> --window --stall=<ms>  start a throwaway test setup instead (see packaging notes), with a window, with a slow close
 *   --out=<file> also write what is printed to this file (a packaged run has no console)
 *
 * ./gradlew :app:desktop:handoverCheck --args="--mode=new --real --hb=C:\temp\hb.txt"
 */
fun main(args: Array<String>) {
    fun arg(name: String) = args.firstOrNull { it.startsWith("--$name=") }?.substringAfter('=')
    val outFile = arg("out")?.let { File(it) }
    fun say(text: String) {
        println(text)
        outFile?.appendText(text + System.lineSeparator())
    }
    val mode = arg("mode") ?: "new"
    val real = "--real" in args
    val heartbeat = File(arg("hb") ?: Files.createTempFile("ruru-handover", ".txt").toString())
    heartbeat.delete()

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val model = AppModel(platformForThisSystem(), scope, startInDemo = !real)
    model.start()
    // Give a real link time to open, so the close has something to close.
    val deadline = System.currentTimeMillis() + 25_000
    while (System.currentTimeMillis() < deadline) {
        val phase = model.controller.value.state.value.phase
        if (phase is Phase.Connected || !real) break
        Thread.sleep(200)
    }
    if ("--window" in args) {
        // A window that only hides when closed, like Ruru's with its tray icon.
        javax.swing.SwingUtilities.invokeAndWait {
            javax.swing.JFrame("Wubwob handover test").apply { defaultCloseOperation = javax.swing.WindowConstants.HIDE_ON_CLOSE; setSize(320, 200); isVisible = true }
        }
    }
    say("JOB ${WinJobs.report()}")
    say("PHASE ${model.controller.value.state.value.phase}")

    val script = Files.createTempFile("ruru-handover", ".cmd")
    Files.writeString(script, "@echo off\r\nfor /l %%i in (1,1,10) do (\r\n  echo %%i >> \"$heartbeat\"\r\n  ping -n 2 127.0.0.1 >nul\r\n)\r\n")
    // --setup=<exe> starts a throwaway test setup with the updater's real flags instead of the dummy child.
    val command = arg("setup")?.let { setup ->
        listOf(setup) + Installer.SETUP_FLAGS.filter { it != "/RELAUNCH" } + ("/LOG=" + (arg("log") ?: "setup.log"))
    } ?: listOf("cmd.exe", "/c", script.toString())
    // The updater's way: a script that waits for this process and its launcher to end, then runs the setup.
    val finalCommand = if (mode != "old" && arg("setup") != null) {
        val plan = Installer.plan(InstallKind.Setup(File("Ruru.exe").toPath()), File(arg("setup")!!).toPath(), script.parent, DesktopUpdates.ownProcesses())
        val text = plan.scriptText!!.replace("/VERYSILENT", "/LOG=" + (arg("log") ?: "setup.log") + " /VERYSILENT").replace(" /RELAUNCH", "")
        Files.writeString(script.parent.resolve(plan.scriptName!!), text)
        plan.command.dropLast(1) + script.parent.resolve(plan.scriptName!!).toString()
    } else command
    val before = System.nanoTime()
    if (mode == "old") {
        ProcessBuilder(command).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
    } else {
        DetachedStart().start(finalCommand)
    }
    say("CHILD_STARTED_MS ${(System.nanoTime() - before) / 1_000_000}")
    say("PID ${ProcessHandle.current().pid()}")
    say("QUIT_CALLED ${System.currentTimeMillis()}")
    // --stall=<ms> pretends the close is slow (something in Ruru's shutdown that hangs), to see what the setup does meanwhile.
    arg("stall")?.toLongOrNull()?.let { Thread.sleep(it) }
    if (mode == "old") {
        model.stop()
        exitProcess(0)
    } else {
        QuickExit(skipHooks = true, exit = { exitProcess(it) }, halt = { Runtime.getRuntime().halt(it) }, log = { say("QUIT $it") }).now { model.stop() }
    }
}
