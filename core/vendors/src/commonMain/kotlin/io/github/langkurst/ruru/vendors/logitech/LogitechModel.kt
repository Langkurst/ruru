package io.github.langkurst.ruru.vendors.logitech

import io.github.langkurst.ruru.link.HidHeadsetMatch

/**
 * The Logitech headsets Ruru knows by USB product id (usb.ids, OpenLogi's model ids and owners'
 * reports; `.plan/logitech.md` has the source of each). A known model may have its settings changed;
 * one Ruru doesn't know is read and never changed, like Sony's unknown versions. Either way Ruru shows
 * only the settings the headset itself reports through HID++.
 *
 * Every one is a gaming headset on a LIGHTSPEED receiver or a USB cable. None has noise cancelling:
 * Logitech's headsets with it are the Zone business models, whose control protocol isn't public yet.
 */
enum class LogitechModel(val displayName: String, val productIds: Set<Int>) {
    G733("G733 LIGHTSPEED", setOf(0x0AB5, 0x0AFE, 0x0B1F)),
    G933("G933", setOf(0x0A5B)),
    G935("G935", setOf(0x0A87)),
    G633("G633", setOf(0x0A5C)),
    G635("G635", setOf(0x0A89)),
    G533("G533", setOf(0x0A66)),
    G535("G535 LIGHTSPEED", setOf(0x0AC4)),
    G735("G735", setOf(0x0AD8)),
    PRO_X_WIRELESS("PRO X Wireless", setOf(0x0ABA)),
    PRO_X_2("PRO X 2 LIGHTSPEED", setOf(0x0AF7)),
    PRO_X("PRO X", setOf(0x0AAA)),
    ;

    val fullName: String get() = "Logitech $displayName"

    companion object {
        const val VENDOR_ID = 0x046D

        fun fromProductId(pid: Int?): LogitechModel? = pid?.let { p -> entries.firstOrNull { p in it.productIds } }

        /**
         * Never listed or opened: the G435's receiver (0ACB) uses its own protocol on look-alike vendor
         * pages, and reading its battery needs its bootloader, which stops the sound.
         */
        val NEVER_PRODUCT_IDS: Set<Int> = setOf(0x0ACB)

        /**
         * A collection that carries HID++ long reports: page FF43 with the long-report bit in its usage
         * (0202 on the G733: bit n of the low byte means report 10+n), or a receiver-style FF00 / 0002.
         * FF00 / 0001 takes short reports only, and Ruru sends long ones.
         */
        fun carriesLongReports(page: Int, usage: Int): Boolean =
            (page == 0xFF43 && usage and 0x02 != 0) || (page == 0xFF00 && usage == 0x0002)

        /**
         * Which USB HID collections the desktop platforms list as Logitech headsets: a known model's
         * id, or a Logitech product whose name says it is a headset (read only). A Logitech mouse's or
         * keyboard's receiver is never listed.
         */
        val HID_MATCH: HidHeadsetMatch = HidHeadsetMatch(
            vendorIds = setOf(VENDOR_ID),
            productIds = entries.flatMap { it.productIds }.toSet(),
            productWords = listOf("headset"),
            collection = ::carriesLongReports,
            rank = { page, _ -> if (page == 0xFF43) 0 else 1 },
            neverProductIds = NEVER_PRODUCT_IDS,
        )
    }
}
