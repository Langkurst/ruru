package io.github.langkurst.ruru.desktop

import io.github.langkurst.ruru.app.HeadsetController
import io.github.langkurst.ruru.app.SpokenBattery
import io.github.langkurst.ruru.ui.resolve
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.system.exitProcess

/**
 * Says the battery level of the connected headphones once, the way the app does, and prints how it went. Changes no setting on the
 * headphones or in Ruru. Device names are counted, never printed. Close Ruru first: two copies can't hold the connection at once.
 * Run with: ./gradlew :app:desktop:voiceCheck
 */
fun main() {
    val controller = HeadsetController(platformForThisSystem(), CoroutineScope(SupervisorJob() + Dispatchers.Default))
    controller.start()
    val ok = runBlocking {
        val connected = withTimeoutOrNull(60_000) { controller.state.mapNotNull { SpokenBattery.Reading.of(it) }.first() }
        if (connected == null) {
            println("FAIL no headphones with a battery level within a minute")
            return@runBlocking false
        }
        delay(SpokenBattery.SETTLE_MS)
        val reading = SpokenBattery.Reading.of(controller.state.value) ?: connected
        println("reading: ${reading.percent}%, ${reading.devices.size} connected device(s) with a name")
        val started = System.nanoTime()
        val result = ComputerVoice.speak(reading.words.resolve(), reading.headphones)
        println("${if (result.said) "PASS" else "FAIL"} the voice ran for ${(System.nanoTime() - started) / 1_000_000} ms")
        println(if (result.toHeadphones) "PASS sent to the headphones' own output" else "NOTE sent to the default output")
        result.said
    }
    controller.stop()
    exitProcess(if (ok) 0 else 1)
}
