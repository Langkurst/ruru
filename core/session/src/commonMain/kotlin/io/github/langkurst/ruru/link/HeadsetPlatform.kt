package io.github.langkurst.ruru.link

/**
 * What each platform (Windows, macOS, Linux, Android, iPhone, demo) supplies to the shared
 * controller: the headsets it can see and a byte pipe to one of them. Everything above this is
 * common code. Version 2 (Ruru 0.3): the controller asks for a [LinkRoute], chosen by the
 * headset's maker, and the platform opens that route or refuses it before sending a byte.
 *
 * Bluetooth addresses stay in here: a [HeadsetCandidate] or [HeadsetAdvert] carries an opaque
 * [HeadsetCandidate.key] the platform alone understands.
 */
interface HeadsetPlatform {
    /** Shown in the connection report, e.g. "Windows". */
    val name: String

    /** False when this system cannot open the control channel at all. */
    val supported: Boolean

    /** The kinds of [LinkRoute] [open] can take on this system. Anything else is refused before any byte. */
    val routes: Set<RouteKind>

    /**
     * Why the system shows Ruru no headphones right now, in words for the user (Android without
     * the Nearby devices permission, say), or null when nothing is in the way.
     */
    val blocked: Words? get() = null

    /**
     * True when [confirm] must be called after [open] to prove the headphones' identity before
     * Ruru sends anything but the address read.
     */
    val checksIdentity: Boolean get() = false

    /** Paired headsets Ruru may offer, connected ones first. */
    suspend fun headsets(): List<HeadsetCandidate>

    /**
     * Opens [route] to [candidate]. Throws when it cannot: [ExplainedConnectException] with words
     * for the user, [RouteNotOfferedException] for a route outside [routes] (nothing was sent).
     */
    suspend fun open(candidate: HeadsetCandidate, route: LinkRoute): ByteTransport

    /**
     * Called after [open()] and before Ruru sends anything but the address read. Returns null when
     * [candidate] is the person's headphones or cannot be checked, or the words to show when they
     * are someone else's.
     */
    suspend fun confirm(candidate: HeadsetCandidate, address: String?): Words? = null

    /**
     * Bluetooth LE adverts heard in one short listening window (AirPods and Beats battery), or an
     * empty list on a system that cannot listen. Listening sends nothing.
     */
    suspend fun adverts(): List<HeadsetAdvert> = emptyList()

    /**
     * True when [adverts] really listens on this system (Windows with its Bluetooth LE helper).
     * False where it cannot (Mac and iPhone never hand an app Apple's adverts) or has not been
     * written yet: a headset that is read from adverts alone is then not listed as readable.
     */
    val listensForAdverts: Boolean get() = false
}

/** How a headset is reachable: classic Bluetooth (RFCOMM), Bluetooth LE only, or a USB cable or receiver (HID). */
enum class HeadsetLink { CLASSIC, LE, USB }

/**
 * A headset the platform can see. [key] identifies it to the platform and is never shown or logged.
 * [uuids] are the service UUIDs the system already cached for it (lower case, empty when the system
 * keeps none or Ruru cannot read them); reading them sends nothing to the headset.
 */
class HeadsetCandidate(
    val key: String,
    val name: String,
    val connected: Boolean,
    val uuids: List<String> = emptyList(),
    val link: HeadsetLink = HeadsetLink.CLASSIC,
    /** The USB ids of a [HeadsetLink.USB] headset (or its wireless receiver); null over Bluetooth. */
    val usb: UsbIds? = null,
) {
    override fun toString(): String = "HeadsetCandidate($name, connected=$connected, ${uuids.size} uuids, $link${usb?.let { ", $it" } ?: ""})"
}

/**
 * One Bluetooth LE advert: [manufacturerId] (0x004C for Apple) and its manufacturer-specific
 * [data] with the company id stripped, the advertised [name] if any, and an opaque [key] for the
 * advertiser that is never an address and never shown or logged. [rssi] is the signal strength in
 * dBm when the platform reports it (null when it doesn't): a stranger's AirPods across the room are
 * weaker than yours.
 */
class HeadsetAdvert(val manufacturerId: Int, val data: ByteArray, val name: String?, val key: String, val rssi: Int? = null) {
    override fun toString(): String = "HeadsetAdvert(0x${manufacturerId.toString(16)}, ${data.size} bytes, $name)"
}
