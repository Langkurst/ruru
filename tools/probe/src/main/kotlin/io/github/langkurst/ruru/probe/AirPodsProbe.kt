package io.github.langkurst.ruru.probe

import io.github.langkurst.ruru.platform.windows.WindowsHeadsetPlatform
import io.github.langkurst.ruru.vendors.apple.AppleModels
import io.github.langkurst.ruru.vendors.apple.ContinuityAdvert
import kotlinx.coroutines.runBlocking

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
}
