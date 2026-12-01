package io.github.langkurst.ruru.vendors.logitech

import io.github.langkurst.ruru.link.ByteTransport
import io.github.langkurst.ruru.link.UsbIds
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.io.IOException

/**
 * A simulated Logitech headset that speaks HID++ 2.0 the way Logitech's documents describe it, for
 * demo mode and the tests. It answers on device index FF only, numbers its features in its own order
 * (so nothing can rely on fixed indexes), answers an unknown index with "invalid feature index" and an
 * unknown function with "invalid function", and keeps every request it got in [received] so a test
 * can prove what was and wasn't sent.
 *
 * Its feature tables are made up from what the research found each kind of headset lists; they are
 * not captures of a real unit. [Profile.G733] lists firmware update, hidden features and G-keys too,
 * which Ruru must never send anything to.
 */
class VirtualLogitech(val profile: Profile) {
    /** One feature of a profile: its id, its type flags (0x40 hidden, 0x20 engineering) and version. */
    class Feature(val id: Int, val type: Int = 0, val version: Int = 0)

    enum class Profile(val product: String, val productId: Int, val features: List<Feature>) {
        /** A G733 on its LIGHTSPEED receiver: battery as a voltage (1F20), sidetone, and features Ruru leaves alone. */
        G733(
            "G733 Gaming Headset", 0x0AB5,
            listOf(
                Feature(HidppFeatures.FEATURE_SET, version = 2), Feature(0x0003, version = 4), Feature(HidppFeatures.DEVICE_NAME, version = 3),
                Feature(0x00C2, type = 0x00), Feature(0x1E00, type = 0x40), Feature(HidppFeatures.ADC_MEASUREMENT, version = 4),
                Feature(0x8010), Feature(0x8070, version = 3), Feature(HidppFeatures.SIDETONE), Feature(0x8310, version = 1),
            ),
        ),

        /** A Logitech headset whose product id Ruru's table doesn't have, with a unified battery and sidetone: read, never changed. */
        UNKNOWN(
            "Gaming Headset", 0x0FF0,
            listOf(
                Feature(HidppFeatures.FEATURE_SET), Feature(HidppFeatures.DEVICE_NAME), Feature(HidppFeatures.UNIFIED_BATTERY, version = 2),
                Feature(HidppFeatures.SIDETONE),
            ),
        ),
    }

    /** One request as the simulated headset saw it: the feature's id (null for an index it doesn't have), function, parameters. */
    data class Seen(val featureId: Int?, val function: Int, val params: List<Int>)

    val name: String get() = "Logitech ${profile.product}"
    val usb: UsbIds get() = UsbIds(LogitechModel.VENDOR_ID, profile.productId)

    var sidetone: Int = 40
    var millivolts: Int = 3_930
    var charging: Boolean = false

    /** False: the receiver is plugged in but the headset is off (the battery read answers "not available"). */
    var headsetOn: Boolean = true
    var batteryPercent: Int = 72

    val received: MutableList<Seen> = mutableListOf()

    /** The open link, to send events through; null while none is open. */
    var link: ((ByteArray) -> Unit)? = null

    private fun featureAt(index: Int): Feature? = profile.features.getOrNull(index - 1)

    private fun indexOf(id: Int): Int = if (id == HidppFeatures.ROOT) 0 else profile.features.indexOfFirst { it.id == id } + 1

    /** The reply to one output report, or null when the headset stays silent (another device index, not HID++). */
    fun answer(bytes: ByteArray): ByteArray? {
        if (bytes.size < 4 || (bytes[0].toInt() and 0xFF) != Hidpp.LONG) return null
        val dev = bytes[1].toInt() and 0xFF
        val index = bytes[2].toInt() and 0xFF
        val fnSwid = bytes[3].toInt() and 0xFF
        val fn = fnSwid shr 4
        val p = (4 until bytes.size).map { bytes[it].toInt() and 0xFF }
        if (dev != Hidpp.DIRECT) return null
        val feature = if (index == 0) Feature(HidppFeatures.ROOT) else featureAt(index)
        received += Seen(feature?.id, fn, p)
        fun reply(vararg v: Int) = ByteArray(Hidpp.LONG_SIZE).also { r ->
            r[0] = Hidpp.LONG.toByte(); r[1] = dev.toByte(); r[2] = index.toByte(); r[3] = fnSwid.toByte()
            v.forEachIndexed { i, x -> r[4 + i] = x.toByte() }
        }
        fun error(code: Int) = ByteArray(Hidpp.LONG_SIZE).also { r ->
            r[0] = Hidpp.LONG.toByte(); r[1] = dev.toByte(); r[2] = Hidpp.ERROR_2.toByte(); r[3] = index.toByte(); r[4] = fnSwid.toByte(); r[5] = code.toByte()
        }
        if (feature == null) return error(6)
        return when (feature.id) {
            HidppFeatures.ROOT -> when (fn) {
                0 -> {
                    val id = (p[0] shl 8) or p[1]
                    val i = indexOf(id)
                    if (i < 0 || (i == 0 && id != HidppFeatures.ROOT)) reply(0, 0, 0)
                    else { val f = if (i == 0) Feature(0) else featureAt(i)!!; reply(i, f.type, f.version) }
                }
                1 -> reply(4, 2, p[2])
                else -> error(7)
            }
            HidppFeatures.FEATURE_SET -> when (fn) {
                0 -> reply(profile.features.size)
                1 -> featureAt(p[0])?.let { reply(it.id shr 8, it.id and 0xFF, it.type, it.version) } ?: error(3)
                else -> error(7)
            }
            HidppFeatures.DEVICE_NAME -> when (fn) {
                0 -> reply(profile.product.length)
                1 -> reply(*profile.product.drop(p[0]).take(16).map { it.code }.toIntArray())
                2 -> reply(LogitechCommands.TYPE_HEADSET)
                else -> error(7)
            }
            HidppFeatures.ADC_MEASUREMENT -> when {
                fn != 0 -> error(7)
                !headsetOn -> error(Hidpp.ERR_NOT_AVAILABLE)
                else -> reply(millivolts shr 8, millivolts and 0xFF, 0x01 or (if (charging) 0x02 else 0))
            }
            HidppFeatures.UNIFIED_BATTERY -> when (fn) {
                0 -> reply(0x0F, 0x02)
                1 -> reply(batteryPercent, if (batteryPercent > 50) 4 else 2, if (charging) 1 else 0, if (charging) 1 else 0)
                else -> error(7)
            }
            HidppFeatures.SIDETONE -> when (fn) {
                0 -> reply(sidetone)
                1 -> if (p[0] in 0..100) { sidetone = p[0]; reply() } else error(2)
                else -> error(7)
            }
            // Listed but nothing Ruru may send to: answer as a device would to a call it doesn't take.
            else -> error(9)
        }
    }

    /** A battery event as the headset sends one by itself (software id 0). */
    fun batteryEvent(): ByteArray? {
        val i = indexOf(HidppFeatures.ADC_MEASUREMENT).takeIf { it > 0 } ?: return null
        return ByteArray(Hidpp.LONG_SIZE).also { r ->
            r[0] = Hidpp.LONG.toByte(); r[1] = Hidpp.DIRECT.toByte(); r[2] = i.toByte(); r[3] = 0
            if (headsetOn) { r[4] = (millivolts shr 8).toByte(); r[5] = millivolts.toByte(); r[6] = (0x01 or (if (charging) 0x02 else 0)).toByte() }
        }
    }
}

/** The byte pipe to a [VirtualLogitech]: each chunk one whole report, as a USB HID collection gives them. */
class VirtualLogitechTransport(private val unit: VirtualLogitech) : ByteTransport {
    private val inbound = Channel<ByteArray>(Channel.UNLIMITED)
    private val attach: (ByteArray) -> Unit = { inbound.trySend(it) }

    override var isConnected: Boolean = true
    override val incoming: Flow<ByteArray> = inbound.receiveAsFlow()

    init {
        unit.link = attach
    }

    override suspend fun write(bytes: ByteArray) {
        if (!isConnected) throw IOException("The virtual Logitech link is closed")
        unit.answer(bytes)?.let { inbound.trySend(it) }
    }

    override fun close() {
        isConnected = false
        inbound.close()
        if (unit.link === attach) unit.link = null
    }
}
