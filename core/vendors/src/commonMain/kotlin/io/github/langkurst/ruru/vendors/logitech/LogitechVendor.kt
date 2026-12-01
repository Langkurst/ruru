package io.github.langkurst.ruru.vendors.logitech

import io.github.langkurst.ruru.link.ByteTransport
import io.github.langkurst.ruru.link.HeadsetCandidate
import io.github.langkurst.ruru.link.HeadsetLink
import io.github.langkurst.ruru.link.HidHeadsetMatch
import io.github.langkurst.ruru.link.LinkRoute
import io.github.langkurst.ruru.link.RouteKind
import io.github.langkurst.ruru.vendors.DeviceFamily
import io.github.langkurst.ruru.vendors.HeadsetSession
import io.github.langkurst.ruru.vendors.Vendor
import io.github.langkurst.ruru.vendors.VirtualHeadset
import kotlinx.coroutines.CoroutineScope

/**
 * Logitech's gaming headsets over USB: HID++ 2.0 on the vendor-defined HID collection of the
 * headset's LIGHTSPEED receiver or USB cable (Windows, macOS and Linux). The desktop platforms list a
 * USB device only when [HID_MATCH] takes it, so a Logitech mouse or keyboard receiver is never seen.
 *
 * A Logitech headset reached over Bluetooth (the G435's or G735's Bluetooth side, the Zone business
 * models) is recognised by name but never opened: Ruru doesn't know what those speak over Bluetooth.
 */
object LogitechVendor : Vendor {
    override val family: DeviceFamily get() = DeviceFamily.LOGITECH

    /** The rule the desktop platforms list USB headsets by. */
    val HID_MATCH: HidHeadsetMatch get() = LogitechModel.HID_MATCH

    /**
     * "Logitech G733 Gaming Headset" (the platforms join maker and product), "Logi Zone Wired",
     * "Astro A50": Logitech's names. Matching a name only claims the headset; [route] decides whether
     * anything is opened.
     */
    override fun detect(name: String?): Boolean {
        val n = name?.trim()?.lowercase() ?: return false
        return n.startsWith("logitech") || n.startsWith("logi ") || n.startsWith("astro ")
    }

    /** USB only: a candidate the platform found by [HID_MATCH], with its USB ids. */
    override fun route(candidate: HeadsetCandidate, available: Set<RouteKind>): LinkRoute? {
        val usb = candidate.usb ?: return null
        if (candidate.link != HeadsetLink.USB || RouteKind.USB_HID !in available) return null
        if (usb.vendorId != LogitechModel.VENDOR_ID || usb.productId in LogitechModel.NEVER_PRODUCT_IDS) return null
        return LinkRoute.UsbHid(usb)
    }

    override val sessionReady: Boolean get() = true

    override fun session(transport: ByteTransport, scope: CoroutineScope): HeadsetSession =
        LogitechSession(HidppConnection(transport, scope), productId = null)

    /** The model comes from the candidate's USB product id. */
    override fun session(transport: ByteTransport, scope: CoroutineScope, candidate: HeadsetCandidate): HeadsetSession =
        LogitechSession(HidppConnection(transport, scope), productId = candidate.usb?.productId)

    /** One shared G733, so the demo's settings survive a reconnect. */
    override fun virtual(): VirtualHeadset {
        val unit = VirtualLogitech(VirtualLogitech.Profile.G733)
        return VirtualHeadset(unit.name, usb = unit.usb) { VirtualLogitechTransport(unit) }
    }
}
