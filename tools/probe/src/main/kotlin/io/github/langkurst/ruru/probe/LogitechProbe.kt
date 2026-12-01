package io.github.langkurst.ruru.probe

import io.github.langkurst.ruru.core.HeadphoneState
import io.github.langkurst.ruru.link.ExplainedConnectException
import io.github.langkurst.ruru.link.HeadsetCandidate
import io.github.langkurst.ruru.link.HeadsetLink
import io.github.langkurst.ruru.link.LinkRoute
import io.github.langkurst.ruru.link.Logging
import io.github.langkurst.ruru.platform.windows.WinHid
import io.github.langkurst.ruru.platform.windows.WindowsHeadsetPlatform
import io.github.langkurst.ruru.vendors.HeadsetCommand
import io.github.langkurst.ruru.vendors.logitech.LogitechModel
import io.github.langkurst.ruru.vendors.logitech.LogitechReport
import io.github.langkurst.ruru.vendors.logitech.LogitechSession
import io.github.langkurst.ruru.vendors.logitech.LogitechStateMapping
import io.github.langkurst.ruru.vendors.logitech.LogitechVendor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import java.io.File
import kotlin.system.exitProcess

/**
 * A Logitech USB headset from a Windows PC, through Ruru's own Logitech code (the same platform,
 * match rule, write guard and session as the app).
 *
 * `--logitech` reads only: the HID collections Windows lists for Logitech (ids, product, usage, and
 * whether Ruru's rule takes it; never a device path, which carries an instance id), then the
 * headset's HID++ feature table, battery and sidetone. Nothing on the headset changes.
 *
 * `--logitech --sidetone-test` changes one setting and puts it back: the sidetone level moves by 10,
 * is read back on a new connection, then is set back to what it was and read back again, whatever
 * happened in between. The original and the headset's product id are saved first and deleted only once
 * the original reads back, so a run cut short is undone by the next run on the same model. Known models
 * only (the write guard refuses the change on any other).
 */
object LogitechProbe {
    private val saved = File(System.getProperty("java.io.tmpdir"), "ruru-logitech-sidetone-test.txt")

    fun run(args: Array<String>) {
        Logging.sink = { _, _, _, _ -> } // the probe prints its own lines
        if (!System.getProperty("os.name").orEmpty().startsWith("Windows")) {
            println("RESULT: the probe runs on Windows")
            exitProcess(2)
        }
        listCollections()
        val platform = WindowsHeadsetPlatform(ble = null, hid = LogitechVendor.HID_MATCH)
        val candidate = runBlocking { platform.headsets() }.firstOrNull { it.link == HeadsetLink.USB }
            ?: run {
                println("RESULT: no Logitech USB headset found (plug in its receiver or cable, and turn the headset on)")
                exitProcess(2)
            }
        println("Headset: ${candidate.name} (USB ${candidate.usb})")
        val route = LogitechVendor.route(candidate, platform.routes) as? LinkRoute.UsbHid ?: run {
            println("RESULT: Ruru doesn't open this device")
            exitProcess(2)
        }

        if ("--sidetone-test" !in args) {
            val lines = try {
                session(platform, candidate, route) { s -> LogitechReport.lines(s.status.value, s.model, candidate.usb?.productId) }
            } catch (e: Stop) {
                println("RESULT: ${e.message}")
                exitProcess(e.code)
            }
            lines.forEach { println("  $it") }
            println("RESULT: read only; nothing on the headset was changed")
            return
        }
        sidetoneTest(platform, candidate, route)
    }

    /** Every Logitech HID collection Windows lists, and whether Ruru's rule takes it. Reads attributes only (zero access). */
    private fun listCollections() {
        val all = runCatching { WinHid.list() }.getOrElse {
            println("HID list: failed (${it.message})")
            return
        }
        val logitech = all.filter { it.collection.ids.vendorId == LogitechModel.VENDOR_ID }
        println("Logitech HID collections (${logitech.size}):")
        for (c in logitech) {
            val h = c.collection
            val page = h.usagePage.toString(16).padStart(4, '0').uppercase()
            val usage = h.usage.toString(16).padStart(4, '0').uppercase()
            val taken = if (LogitechVendor.HID_MATCH.offers(h)) "Ruru opens this one" else "left alone"
            println("  ${h.ids}  ${h.displayName ?: "(no name)"}  page $page usage $usage  in ${c.inputLength} / out ${c.outputLength} bytes  -> $taken")
        }
    }

    /** A step that can't go on: [message] is printed as the RESULT and [code] is the exit code. */
    private class Stop(message: String, val code: Int) : Exception(message)

    /** One connection: open, start (discovery and reads), [body], close. Throws [Stop] when it can't connect. */
    private fun <T> session(platform: WindowsHeadsetPlatform, candidate: HeadsetCandidate, route: LinkRoute.UsbHid, body: suspend (LogitechSession) -> T): T {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            return runBlocking {
                val transport = try {
                    platform.open(candidate, route)
                } catch (e: Exception) {
                    throw Stop("couldn't open the headset (${e.message})", 3)
                }
                val s = LogitechVendor.session(transport, scope, candidate) as LogitechSession
                try {
                    s.start(HeadphoneState())
                    body(s)
                } catch (e: ExplainedConnectException) {
                    throw Stop("${e.words}", 3)
                } finally {
                    s.close()
                }
            }
        } finally {
            scope.cancel()
        }
    }

    /** Sets sidetone to [level] on its own connection, then reads it back on another; true when the headset reports [level]. */
    private fun setAndCheck(platform: WindowsHeadsetPlatform, candidate: HeadsetCandidate, route: LinkRoute.UsbHid, level: Int): Int? {
        session(platform, candidate, route) { s -> s.run(HeadsetCommand.SetVendorControl(LogitechStateMapping.SIDETONE, level), HeadphoneState()) }
        return session(platform, candidate, route) { s -> s.status.value.sidetone }
    }

    private fun sidetoneTest(platform: WindowsHeadsetPlatform, candidate: HeadsetCandidate, route: LinkRoute.UsbHid) {
        val pid = candidate.usb?.productId ?: throw Stop("no USB product id", 2)
        try {
            // A run cut short last time, on this same model: put its original back first, and keep the note until it reads back.
            val note = saved.takeIf { it.isFile }?.readText()?.trim()?.split(':')
            if (note != null && note.size == 2 && note[0].toIntOrNull(16) == pid) {
                val original = note[1].toIntOrNull()
                if (original != null) {
                    println("A previous test was cut short: setting sidetone back to $original first")
                    val back = setAndCheck(platform, candidate, route, original)
                    if (back != original) throw Stop("couldn't put sidetone back to $original (reads $back); run the test again", 4)
                }
                saved.delete()
            } else if (note != null) {
                println("A note from an earlier test is for another headset (USB product ${note.getOrNull(0)}); left as it is")
            }

            val original = session(platform, candidate, route) { s ->
                if (!s.writes) throw Stop("${candidate.name} isn't in Ruru's model table, so Ruru changes nothing on it", 2)
                s.status.value.sidetone
            } ?: throw Stop("this headset doesn't report a sidetone level", 2)
            val target = if (original <= 90) original + 10 else original - 10
            println("Sidetone now: $original. Test: $original -> $target -> $original")
            saved.writeText("${pid.toString(16)}:$original")
            var readTarget: Int? = null
            var readBack: Int? = null
            try {
                readTarget = setAndCheck(platform, candidate, route, target)
                println("  new connection reads: $readTarget ${if (readTarget == target) "(changed: OK)" else "(expected $target)"}")
            } finally {
                // Whatever happened above, put the original back and check it on a fresh connection.
                readBack = runCatching { setAndCheck(platform, candidate, route, original) }.getOrNull()
                println("  new connection reads: $readBack ${if (readBack == original) "(put back: OK)" else "(expected $original; the note stays for the next run)"}")
                if (readBack == original) saved.delete()
            }
            val passed = readTarget == target && readBack == original
            println("RESULT: ${if (passed) "sidetone write test passed" else "sidetone write test FAILED"}")
            if (!passed) exitProcess(4)
        } catch (e: Stop) {
            println("RESULT: ${e.message}")
            exitProcess(e.code)
        }
    }
}
