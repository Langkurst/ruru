package io.github.langkurst.ruru.link

/** A USB device's vendor and product id, as `lsusb` and Device Manager show them ("046d:0ab5"). */
data class UsbIds(val vendorId: Int, val productId: Int) {
    init {
        require(vendorId in 0..0xFFFF && productId in 0..0xFFFF) { "USB ids are 16-bit" }
    }

    override fun toString(): String = hex4(vendorId) + ":" + hex4(productId)

    private fun hex4(v: Int) = v.toString(16).padStart(4, '0')
}

/**
 * One HID top-level collection a platform found on a USB device, before anything is opened. Reading
 * it sends nothing: the ids, the product string and the collection's usage come from the system's
 * own device list (Windows' HID class, macOS' IOHIDManager, Linux's sysfs).
 */
data class HidCollection(
    val ids: UsbIds,
    /** The USB product string ("G733 Gaming Headset"); null when the system gave none. */
    val product: String?,
    val usagePage: Int,
    val usage: Int,
    /** The USB manufacturer string ("Logitech"); null when the system gave none or it is already in [product]. */
    val manufacturer: String? = null,
) {
    /** "Logitech G733 Gaming Headset": the maker, then the product, without saying the maker twice. */
    val displayName: String?
        get() {
            val p = product?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            val m = manufacturer?.trim()?.takeIf { it.isNotEmpty() } ?: return p
            return if (p.startsWith(m, ignoreCase = true)) p else "$m $p"
        }
}

/**
 * The top-level collections a HID report descriptor declares, as (usage page, usage) pairs in order
 * (HID 1.11 §6.2.2). Only what finding a vendor collection needs: global Usage Page, local Usage
 * (a four-byte Usage carries its own page) and Collection at depth 0; everything else is skipped by
 * its size. Pure, for Linux's sysfs `report_descriptor` and the tests.
 */
object HidDescriptor {
    fun topLevelUsages(d: ByteArray): List<Pair<Int, Int>> {
        val out = mutableListOf<Pair<Int, Int>>()
        var page = 0
        var usage: Int? = null
        var usagePageOfUsage: Int? = null
        var depth = 0
        var i = 0
        while (i < d.size) {
            val prefix = d[i].toInt() and 0xFF
            if (prefix == 0xFE) { // long item: size, tag, data
                if (i + 1 >= d.size) break
                i += 3 + (d[i + 1].toInt() and 0xFF)
                continue
            }
            val size = when (prefix and 0x03) { 3 -> 4; else -> prefix and 0x03 }
            if (i + 1 + size > d.size) break
            var value = 0
            for (k in 0 until size) value = value or ((d[i + 1 + k].toInt() and 0xFF) shl (8 * k))
            val type = (prefix shr 2) and 0x03
            val tag = prefix shr 4
            when {
                type == 1 && tag == 0x0 -> page = value // Usage Page
                type == 2 && tag == 0x0 -> { // Usage
                    if (size == 4) { usage = value and 0xFFFF; usagePageOfUsage = (value ushr 16) and 0xFFFF } else { usage = value; usagePageOfUsage = null }
                }
                type == 0 && tag == 0xA -> { // Collection
                    val u = usage
                    if (depth == 0 && u != null) out += (usagePageOfUsage ?: page) to u
                    depth++
                }
                type == 0 && tag == 0xC -> if (depth > 0) depth-- // End Collection
            }
            // Local items last until the next main item.
            if (type == 0) { usage = null; usagePageOfUsage = null }
            i += 1 + size
        }
        return out
    }
}

/**
 * Which USB HID collections a platform lists as headsets, as the makers' vendor code decides
 * (`:core:vendors` builds one and the app hands it to the platform): a collection is offered only
 * when its vendor id is one of [vendorIds], its usage page is vendor-defined and [collection] takes
 * its (usage page, usage) (so never a keyboard, mouse or consumer-control collection), and either its
 * product id is a known headset ([productIds]) or its product string names a headset
 * ([productWords]). A mouse's or a keyboard's receiver from the same maker is therefore never listed,
 * let alone opened.
 *
 * [NONE] lists nothing: the default of every platform, so a platform built without a maker's rule
 * never touches a USB device.
 */
class HidHeadsetMatch(
    val vendorIds: Set<Int>,
    val productIds: Set<Int>,
    val productWords: List<String>,
    /** The collections that carry the maker's protocol, by (usage page, usage); tried in the order of [rank], lowest first. */
    val collection: (usagePage: Int, usage: Int) -> Boolean,
    val rank: (usagePage: Int, usage: Int) -> Int = { _, _ -> 0 },
    /** Product ids never listed, whatever their name says (a headset that speaks another protocol on a look-alike page). */
    val neverProductIds: Set<Int> = emptySet(),
) {
    fun offers(c: HidCollection): Boolean =
        c.ids.vendorId in vendorIds && c.ids.productId !in neverProductIds &&
            c.usagePage in LinkRoute.VENDOR_USAGE_PAGES && collection(c.usagePage, c.usage) &&
            (c.ids.productId in productIds || productWords.any { w -> c.product?.contains(w, ignoreCase = true) == true })

    /**
     * One candidate per USB device: a headset may expose its reports in more than one collection
     * (Windows lists each top-level collection as its own device), and the best ranked one that
     * [offers] stands for the device. [key] builds the platform's opaque key for that collection.
     */
    fun candidates(found: List<HidCollection>, key: (HidCollection) -> String): List<HeadsetCandidate> =
        found.filter(::offers)
            .sortedBy { rank(it.usagePage, it.usage) }
            .distinctBy { it.ids }
            .map { c ->
                HeadsetCandidate(
                    key = key(c),
                    name = c.displayName ?: "USB headset ${c.ids}",
                    connected = true,
                    link = HeadsetLink.USB,
                    usb = c.ids,
                )
            }

    companion object {
        val NONE = HidHeadsetMatch(emptySet(), emptySet(), emptyList(), collection = { _, _ -> false })
    }
}
