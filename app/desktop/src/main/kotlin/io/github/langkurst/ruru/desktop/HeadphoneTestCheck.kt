package io.github.langkurst.ruru.desktop

import io.github.langkurst.ruru.app.HeadsetController
import io.github.langkurst.ruru.app.Phase
import io.github.langkurst.ruru.app.RURU_VERSION
import io.github.langkurst.ruru.app.settings.createSettingsStore
import io.github.langkurst.ruru.app.tools.Heard
import io.github.langkurst.ruru.app.tools.HeadphoneTest
import io.github.langkurst.ruru.app.tools.TestAnswer
import io.github.langkurst.ruru.app.tools.TestHeadset
import io.github.langkurst.ruru.app.tools.TestPart
import io.github.langkurst.ruru.app.tools.TestPhase
import io.github.langkurst.ruru.app.tools.TestSender
import io.github.langkurst.ruru.app.tools.TestUi
import io.github.langkurst.ruru.core.HeadphoneState
import io.github.langkurst.ruru.platform.windows.WindowsHeadsetPlatform
import io.github.langkurst.ruru.vendors.HeadsetCommand
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.system.exitProcess

/**
 * Runs Test my headphones, both parts, against real headphones without a person at the screen: the same class the panel's buttons
 * press. Run with: ./gradlew :app:desktop:headphoneTestCheck
 *
 * While a change is in place it is read back from the headphones with the Lab's read-only scan, so a change that only the app believes in
 * is caught. Every question is answered with Skip, because nobody listened. There is no way online here: the sender refuses.
 *
 * `--cut-short` ends the process while the bass is changed, like a crash. `--undo` then connects, changes nothing by itself, and checks
 * that the test's own note puts the bass back. The note is in Ruru's settings, so set RURU_PREFS_NODE to the same name for both.
 */
fun main(args: Array<String>) {
    val cutShort = "--cut-short" in args
    val undo = "--undo" in args
    var failed = false
    fun check(ok: Boolean, what: String) {
        println((if (ok) "PASS " else "FAIL ") + what)
        if (!ok) failed = true
    }
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val controller = HeadsetController(WindowsHeadsetPlatform(), scope, demo = false)
    val headset = object : TestHeadset {
        override val state get() = controller.state
        override suspend fun send(command: HeadsetCommand) = controller.send(command)
        override suspend fun scan() = controller.scanLab()
    }
    val offline = object : TestSender {
        override suspend fun send(body: String): TestAnswer = error("this check never sends")
        override suspend fun remove(body: String) = error("this check never sends")
    }
    val test = HeadphoneTest(headset, createSettingsStore(), offline, RURU_VERSION, scope)
    controller.start()
    try {
        runBlocking {
            val start = withTimeoutOrNull(30_000) { controller.state.first { it.phase == Phase.Connected && it.headset.modes.isNotEmpty() && it.headset.volume != null } }?.headset
            if (start == null) {
                check(false, "headphones connected (they switch off when they are not being worn)")
                return@runBlocking
            }
            println("start: ${summary(start)}")
            val before = settled(controller)
            test.watch()
            if (undo) {
                val ui = withTimeoutOrNull(20_000) { test.ui.first { it.putBackLate } }
                delay(1_000)
                check(ui != null, "the change that was cut short was put back at this connection")
                println("now: ${summary(controller.state.value.headset)}")
                differences(before, settled(controller)).forEach { println("  the headphones now answer $it") }
                return@runBlocking
            }
            test.look()
            val looked = withTimeout(60_000) { test.ui.first { it.phase == TestPhase.Ready || it.problem != null } }
            check(looked.result != null, "the look-only test gave a result: ${looked.result?.answered} of ${looked.result?.reads} answered")
            check(differences(before, settled(controller)).isEmpty(), "the look-only test changed nothing")
            if (looked.result == null || !looked.canTry) return@runBlocking
            test.tryChanges()
            val total = (test.ui.first { it.phase is TestPhase.Trying }.phase as TestPhase.Trying).of
            for (n in 1..total) {
                val asking = withTimeoutOrNull(30_000) { test.ui.first { asks(it, n) || it.phase == TestPhase.Ready } }
                val trying = asking?.phase as? TestPhase.Trying ?: break
                val changed = differences(before, settled(controller))
                println("change $n of $total: ${trying.step.part}, planned ${trying.step.note()}, now ${summary(controller.state.value.headset)}")
                changed.forEach { println("  the headphones now answer $it") }
                check(changed.isNotEmpty() && trying.step.isChanged(controller.state.value.headset), "${trying.step.part} really changed (read back from the headphones)")
                if (cutShort && trying.step.part == TestPart.BASS) {
                    println("cut short here, with the bass changed")
                    System.out.flush()
                    Runtime.getRuntime().halt(3)
                }
                delay(2_000)
                test.answer(Heard.SKIPPED)
            }
            val done = withTimeoutOrNull(60_000) { test.ui.first { it.phase == TestPhase.Ready } }
            check(done != null && done.result?.tries?.size == total, "all $total changes were tried")
            done?.result?.tries?.forEach { check(it.back, "${it.part} put back, says the test (answer: ${it.heard})") }
            val end = controller.state.value.headset
            println("end: ${summary(end)}")
            val left = differences(before, settled(controller))
            left.forEach { println("  the headphones now answer $it") }
            check(left.isEmpty(), "every reading is the same as at the start")
        }
    } finally {
        test.close()
        controller.stop()
        scope.cancel()
    }
    println(if (failed) "headphone test check FAILED" else "headphone test check passed")
    exitProcess(if (failed) 1 else 0)
}

private fun asks(ui: TestUi, number: Int): Boolean = (ui.phase as? TestPhase.Trying)?.let { it.number == number && it.moment == TestPhase.Moment.ASKING } == true

/** A scan once the headphones have had a moment: they answer the change first and settle right after. */
private suspend fun settled(controller: HeadsetController): List<String> {
    delay(700)
    return controller.scanLab()
}

/** What moves by itself while music plays or the battery runs: none of it is a setting. */
private val MOVES = listOf("Battery:", "Charger:", "Audio source:", "Transport controls:", "Playback status:", "Latency:")

/** The settings that read differently, line by line. */
private fun differences(before: List<String>, after: List<String>): List<String> =
    after.filter { line -> line !in before && MOVES.none { it in line } }

private fun summary(h: HeadphoneState) = "mode ${h.currentMode?.name}, noise ${h.noise}, eq ${h.eq}, volume ${h.volume} of ${h.volumeMax}"
