package io.github.langkurst.ruru.desktop

import io.github.langkurst.ruru.platform.windows.WinCalls
import kotlin.system.exitProcess

/**
 * Prints whether Windows says a call is on, once a second for the number of seconds given, and how long asking took. It touches no headphones and
 * opens no microphone. Program names are shown on this screen only, to find a calling program Ruru doesn't know yet.
 * Run with: ./gradlew :app:desktop:callCheck [-Pseconds=30]
 */
fun main(args: Array<String>) {
    var answered = true
    repeat(args.firstOrNull()?.toIntOrNull() ?: 1) { i ->
        if (i > 0) Thread.sleep(1_000)
        val began = System.nanoTime()
        val users = WinCalls.microphoneUsers()
        val took = (System.nanoTime() - began) / 100_000 / 10.0
        if (users == null) answered = false
        println(if (users == null) "FAIL no answer from Windows ($took ms)" else "call: ${users.any(WinCalls::isCallProgram)}, using a microphone: ${users.ifEmpty { "nothing" }} ($took ms)")
    }
    exitProcess(if (answered) 0 else 1)
}
