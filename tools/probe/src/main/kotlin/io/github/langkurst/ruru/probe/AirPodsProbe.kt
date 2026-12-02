package io.github.langkurst.ruru.probe

import io.github.langkurst.ruru.platform.windows.WindowsHeadsetPlatform
import io.github.langkurst.ruru.vendors.apple.AppleModels
import io.github.langkurst.ruru.vendors.apple.ContinuityAdvert
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

/**
 * --airpods: listens to Apple's battery adverts for a few windows and prints what Ruru would read.
 * Sends nothing and opens no link. Prints no address and no device name (AirPods names often hold a
 * person's name), only the model, battery, charging and signal strength.
 */
object AirPodsProbe {
    fun run(args: Array<String>) = runBlocking {
        val windows = args.firstOrNull { it.startsWith("--windows=") }?.substringAfter('=')?.toIntOrNull() ?: 4
        val platform = WindowsHeadsetPlatform()
        if (platform.ble == null) {
            println("RESULT: the Bluetooth LE helper is missing from this build")
            return@runBlocking
        }
        val paired = platform.headsets()
        if ("--guided" in args) {
            guided(platform)
            return@runBlocking
        }
        val apple = paired.count { c -> listOf("airpods", "beats").any { c.name.lowercase().contains(it) } }
        println("paired headsets: ${paired.size}, AirPods or Beats among them: $apple")
        var found = 0
        repeat(windows) { i ->
            val heard = platform.adverts()
            val appleAdverts = heard.filter { it.manufacturerId == ContinuityAdvert.APPLE_COMPANY_ID }
            val parsed = appleAdverts.mapNotNull { a -> ContinuityAdvert.parse(a.data)?.let { a to it } }
            println("window ${i + 1}: ${heard.size} adverts, ${appleAdverts.size} from Apple, ${parsed.size} battery adverts")
            parsed.distinctBy { it.first.key }.forEach { (a, c) ->
                found++
                println(
                    "  ${c.modelName ?: "model 0x%04X".format(c.model)}: left ${c.leftPercent ?: "-"}%" +
                        "${if (c.leftCharging) " (charging)" else ""}, right ${c.rightPercent ?: "-"}%" +
                        "${if (c.rightCharging) " (charging)" else ""}, case ${c.casePercent ?: "-"}%" +
                        "${if (c.caseCharging) " (charging)" else ""}, signal ${a.rssi ?: "?"} dBm" +
                        ", fits a paired name: ${paired.any { p -> AppleModels.fitsName(c.model, p.name) }}",
                )
            }
        }
        println(if (found > 0) "RESULT: heard AirPods battery adverts" else "RESULT: no AirPods battery advert heard (open the case lid near the PC)")
    }

    private val STEPS = listOf(
        "Both buds IN the case, lid OPEN",
        "Take BOTH buds OUT, hold them in your hand",
        "Put the LEFT bud in your LEFT ear (right stays in your hand)",
        "Put BOTH buds in your ears",
        "Take them out and put BOTH back in the case, lid OPEN",
        "CLOSE the lid",
    )
    /**
     * Prompts the person through each step and prints the unencrypted advert bytes (type, model, status,
     * battery, lid, colour) every time they change, so the status and lid bits can be read off real
     * hardware. Each step waits for Enter and listens for at least two windows. The encrypted tail and
     * the address are never printed.
     */
    private suspend fun guided(platform: WindowsHeadsetPlatform) {
        val start = System.currentTimeMillis()
        var last = ""
        println("Guided test: ${STEPS.size} steps. Columns: [3..4] model, [5] status, [6] buds, [7] charge|case, [8] lid, [9] colour")
        for ((step, text) in STEPS.withIndex()) {
            println("\n>>> STEP ${step + 1} of ${STEPS.size}: $text, then press Enter")
            withContext(Dispatchers.IO) { readlnOrNull() }
            println("    listening...")
            last = ""
            repeat(3) { last = window(platform, start, last) }
        }
        println("RESULT: guided test finished")
    }

    private suspend fun window(platform: WindowsHeadsetPlatform, start: Long, last: String): String {
        run {
            val heard = platform.adverts()
            val ours = heard.filter { it.manufacturerId == ContinuityAdvert.APPLE_COMPANY_ID && it.data.size >= 10 && it.data[0].toInt() == 0x07 }
            val line = if (ours.isEmpty()) {
                "no battery advert"
            } else {
                val a = ours.last()
                val hex = (3..9).joinToString(" ") { "%02X".format(a.data[it].toInt() and 0xFF) }
                val c = ContinuityAdvert.parse(a.data)
                "$hex  left ${c?.leftPercent ?: "-"}${if (c?.leftCharging == true) "+" else ""} right ${c?.rightPercent ?: "-"}" +
                    "${if (c?.rightCharging == true) "+" else ""} case ${c?.casePercent ?: "-"}${if (c?.caseCharging == true) "+" else ""}"
            }
            val stamp = "%5.1fs".format((System.currentTimeMillis() - start) / 1000.0)
            println(if (line == last) "$stamp  (same)" else "$stamp  $line")
            return line
        }
    }
}
