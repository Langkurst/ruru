package io.github.langkurst.ruru.link

import io.github.langkurst.ruru.core.HeadphoneCommandException
import io.github.langkurst.ruru.protocol.BmapOperator
import io.github.langkurst.ruru.protocol.BmapPacket

/**
 * The one safety net every outgoing Bose frame passes through ([BmapConnection.writeSpaced]).
 *
 * An allow-list, as every other maker's guard is: a GET may go anywhere (reading is harmless), and a
 * write (SET, SET_GET, START) only to one of the exact (block, function, operator) triples Ruru's
 * Bose code writes, listed in [ALLOWED_WRITES]. Anything else is refused, whichever feature or
 * console produced it, so a new write has to be added here on purpose.
 *
 * Why it matters: the Bose app's tables show that block 3 is FirmwareUpdate and block 18 is
 * Authentication. A START on `[3.2]` opens a firmware-update session, `[3.x]` Run applies an
 * image and reboots, Reset erases a staged image; `[7.5]` FactoryDefault, `[7.6]` ShipMode,
 * `[7.11]` Reset and `[4.7]` ClearDeviceList are destructive, and `[4.3]` RemoveDevice unpairs a
 * phone or computer (Ruru switches devices, it never unpairs them). The `[22.x]` Print block is
 * the firmware's debug console, untested on hardware, and is refused too.
 */
object WriteGuard {
    private fun write(block: Int, function: Int, operator: BmapOperator) = Triple(block, function, operator)

    /** Every write Ruru's Bose code sends, with where (QcUltra2Protocol unless named). */
    val ALLOWED_WRITES: Set<Triple<Int, Int, BmapOperator>> = setOf(
        // Settings block 1, all SET_GET.
        write(1, 2, BmapOperator.SET_GET), // custom name (setName)
        write(1, 3, BmapOperator.SET_GET), // voice prompts
        write(1, 4, BmapOperator.SET_GET), // standby timer (also the probe's write test)
        write(1, 5, BmapOperator.SET_GET), // CNC level on models without [31.10]
        write(1, 7, BmapOperator.SET_GET), // EQ bands (the hardware check's bass step)
        write(1, 9, BmapOperator.SET_GET), // button shortcut
        write(1, 10, BmapOperator.SET_GET), // multipoint
        write(1, 11, BmapOperator.SET_GET), // sidetone
        write(1, 24, BmapOperator.SET_GET), // auto play/pause
        write(1, 27, BmapOperator.SET_GET), // auto answer
        write(1, 34, BmapOperator.SET_GET), // touch controls (the night's touch lock)
        write(1, 37, BmapOperator.SET_GET), // LE Audio on/off
        // Device management block 4.
        write(4, 8, BmapOperator.START), // pairing mode
        write(4, 12, BmapOperator.START), // switch the playing device (routing)
        write(4, 19, BmapOperator.START), // LE Audio check (a read the firmware asks for as START)
        // Audio management block 5.
        write(5, 3, BmapOperator.START), // play / pause / skip (the hardware check pauses playback)
        write(5, 5, BmapOperator.SET_GET), // volume (the hardware check's volume step)
        write(5, 7, BmapOperator.SET_GET), // latency
        // Control block 7.
        write(7, 4, BmapOperator.START), // power off (the night's end action)
        // Notifications block 9.
        write(9, 2, BmapOperator.SET_GET), // subscribe to pushes at connect
        // Audio modes block 31.
        write(31, 1, BmapOperator.START), // mode dump on older models (a read)
        write(31, 3, BmapOperator.START), // current mode (the hardware check's mode step)
        write(31, 6, BmapOperator.START), // mode dump (a read)
        write(31, 6, BmapOperator.SET_GET), // save a custom mode (also the probe's write test)
        write(31, 8, BmapOperator.SET_GET), // favourites (the hardware check's favourites step)
        write(31, 9, BmapOperator.START), // reset one custom mode
        write(31, 10, BmapOperator.SET_GET), // live sound settings
    )

    private val resetFunctions = setOf(7 to 5, 7 to 6, 7 to 11, 4 to 7)

    /** Null when the frame may be sent, otherwise the user-readable reason it was refused. */
    fun refusalReason(packet: BmapPacket): String? {
        if (packet.operator == BmapOperator.GET) return null
        if (Triple(packet.block, packet.function, packet.operator) in ALLOWED_WRITES) return null
        val where = packet.block to packet.function
        return when {
            packet.block == 3 -> "Blocked for safety: Wubwob never writes to the firmware update block (${packet.address})"
            packet.block == 18 -> "Blocked for safety: Wubwob never writes to the authentication block (${packet.address})"
            where in resetFunctions -> "Blocked for safety: ${packet.address} would reset or wipe the headphones"
            where == (4 to 3) -> "Blocked for safety: ${packet.address} would unpair a device from the headphones"
            else -> "Blocked for safety: Wubwob doesn't send ${packet.operator} to ${packet.address}"
        }
    }

    fun check(packet: BmapPacket) {
        refusalReason(packet)?.let { throw HeadphoneCommandException(it) }
    }
}
