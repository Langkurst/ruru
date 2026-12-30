package io.github.langkurst.ruru.vendors.logitech

import io.github.langkurst.ruru.core.HeadphoneCommandException
import io.github.langkurst.ruru.core.HeadphoneState
import io.github.langkurst.ruru.core.currentTimeMillis
import io.github.langkurst.ruru.link.ExplainedConnectException
import io.github.langkurst.ruru.link.Words
import io.github.langkurst.ruru.vendors.DeviceFamily
import io.github.langkurst.ruru.vendors.HeadsetCommand
import io.github.langkurst.ruru.vendors.HeadsetSession
import io.github.langkurst.ruru.vendors.LabProfile
import io.github.langkurst.ruru.vendors.logitech.LogitechCommands as C
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlin.concurrent.Volatile

/**
 * Logitech's [HeadsetSession]: HID++ 2.0 over a USB HID collection, capability first.
 *
 * [start] finds the device index that answers HID++ 2.0, reads the device's whole feature table
 * through IFeatureSet, refuses anything that says it isn't a headset (0005's device type), then reads
 * only the features Ruru knows and the headset listed: the battery (unified battery, battery status or
 * the ADC voltage, whichever it has) and the sidetone level. A setting appears only when its feature
 * is in the table and its read answered, so a headset without sidetone shows no sidetone, and no
 * headset shows noise cancelling (no HID++ feature for it is public).
 *
 * The model comes from the USB product id ([productId]). A model in [LogitechModel] may have its
 * sidetone changed; one Ruru doesn't know is read and never changed. Every request leaves through
 * [HidppConnection], whose [LogitechWriteGuard] lets out only what [LogitechCommands] builds.
 */
class LogitechSession(
    val conn: HidppConnection,
    private val productId: Int?,
    private val clock: () -> Long = ::currentTimeMillis,
) : HeadsetSession {
    override val family: DeviceFamily get() = DeviceFamily.LOGITECH

    override val isOpen: Boolean get() = conn.isOpen

    val model: LogitechModel? = LogitechModel.fromProductId(productId)

    /** Changes are made only on a model Ruru knows. */
    val writes: Boolean get() = model != null

    private val _status = MutableStateFlow(LogitechStatus())
    val status: StateFlow<LogitechStatus> = _status.asStateFlow()

    private val _pushes = MutableSharedFlow<Any>(extraBufferCapacity = 64, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    override val pushes: Flow<Any> = _pushes.asSharedFlow()

    @Volatile private var viewed: LogitechStatus = LogitechStatus()
    @Volatile private var percentIsReal: Boolean? = null
    private var nextPing = 0x5A

    init {
        conn.attach { report -> onEvent(report) }
    }

    private val device: Int get() = _status.value.device ?: throw HeadphoneCommandException(HidppConnection.NOT_CONNECTED)

    private fun view(state: HeadphoneState): HeadphoneState {
        val s = _status.value
        viewed = s
        return LogitechStateMapping.apply(state, s, model, writes, productId, clock())
    }

    // ---- HeadsetSession -------------------------------------------------------------------

    override suspend fun start(state: HeadphoneState): HeadphoneState {
        discover()
        conn.writesAllowed = writes
        readBattery()
        readSidetone()
        LogitechLog.i("${model?.displayName ?: "unknown model"}: ${_status.value.features.size} features, writes ${if (writes) "on" else "off"}")
        return view(state)
    }

    override suspend fun pollBattery(state: HeadphoneState): HeadphoneState {
        readBattery()
        return view(state)
    }

    override fun onPush(push: Any, state: HeadphoneState): HeadphoneState? =
        if (push !is HidppReport || _status.value == viewed) null else view(state)

    override suspend fun run(command: HeadsetCommand, state: HeadphoneState): HeadphoneState {
        when (command) {
            is HeadsetCommand.SetVendorControl -> setVendorControl(command.id, command.value)
            is HeadsetCommand.SetMode, is HeadsetCommand.SaveMode, is HeadsetCommand.RemoveMode, is HeadsetCommand.SetFavorites,
            is HeadsetCommand.SetNoise, is HeadsetCommand.SetEq, is HeadsetCommand.SetSidetone,
            is HeadsetCommand.SetAutoPlayPause, is HeadsetCommand.SetAutoAnswer, is HeadsetCommand.SetMultipoint,
            is HeadsetCommand.SetAutoOff, is HeadsetCommand.SetVoicePrompts, is HeadsetCommand.SetShortcut,
            is HeadsetCommand.SetTouchControls, is HeadsetCommand.SetDeviceName, is HeadsetCommand.SetLeAudio,
            is HeadsetCommand.SetLatency, is HeadsetCommand.SetVolume, is HeadsetCommand.Transport,
            is HeadsetCommand.SwitchDevice, HeadsetCommand.PowerOff,
            -> throw HeadphoneCommandException(UNSUPPORTED)
        }
        return view(state)
    }

    override suspend fun labProfile(): LabProfile = LabProfile(LAB_TITLE, listOf("Feature table", "Battery", "Sidetone"))

    /** The Lab's scan: the battery and sidetone read again, then everything the headset reported, one line each. Reads only. */
    override suspend fun scanLab(): List<String> {
        readBattery()
        readSidetone()
        return LogitechReport.lines(_status.value, model, productId)
    }

    override suspend fun awaitClosed(): Throwable? = conn.awaitClosed()

    override fun close() = conn.close()

    // ---- Discovery ------------------------------------------------------------------------

    /**
     * The device index that answers HID++ 2.0 (FF, then 01), its feature table, then its type and
     * name. Throws [ExplainedConnectException] when nothing answers (a receiver whose headset is
     * off: worth trying again), when the device speaks only HID++ 1.0 or lists no features, and when
     * it says it is not a headset (neither can change).
     */
    suspend fun discover() {
        var legacy = false
        for (dev in Hidpp.DEVICE_INDEXES) {
            val ping = nextPing()
            val reply = conn.request(C.ping(dev, ping), timeoutMs = PING_TIMEOUT_MS, attempts = 2) ?: continue
            if (reply.isLegacyError) { legacy = true; continue }
            if (reply.isError || reply.param(2) != ping) continue
            if (reply.param(0) < 2) { legacy = true; continue }
            _status.update { it.copy(device = dev, protocol = "${reply.param(0)}.${reply.param(1)}") }
            LogitechLog.i("HID++ ${reply.param(0)}.${reply.param(1)} on device ${hex(dev)}")
            readFeatures(dev)
            readTypeAndName(dev)
            return
        }
        throw ExplainedConnectException(Words(if (legacy) LogitechStrings.MESSAGE_OLD_PROTOCOL else LogitechStrings.MESSAGE_NO_ANSWER), retry = !legacy)
    }

    private suspend fun readFeatures(dev: Int) {
        val root = ok(conn.request(C.featureIndex(dev, HidppFeatures.FEATURE_SET), attempts = 2))
        val fs = root?.param(0)?.takeIf { it in 1..0xFE }
            ?: throw ExplainedConnectException(Words(LogitechStrings.MESSAGE_NO_FEATURES), retry = false)
        val fsEntry = HidppFeatureEntry(fs, HidppFeatures.FEATURE_SET, root.param(1), root.param(2))
        conn.features = mapOf(fs to fsEntry)
        val count = ok(conn.request(C.featureCount(dev, fs), attempts = 2))?.param(0)?.coerceAtMost(0xFE)
            ?: throw ExplainedConnectException(Words(LogitechStrings.MESSAGE_NO_FEATURES), retry = false)
        val entries = mutableListOf<HidppFeatureEntry>()
        for (i in 1..count) {
            val r = ok(conn.request(C.featureAt(dev, fs, i), attempts = 2)) ?: continue
            entries += HidppFeatureEntry(i, (r.param(0) shl 8) or r.param(1), r.param(2), r.param(3))
        }
        if (entries.none { it.index == fs }) entries += fsEntry
        conn.features = entries.associateBy { it.index }
        _status.update { it.copy(features = entries.sortedBy { e -> e.index }) }
    }

    private suspend fun readTypeAndName(dev: Int) {
        val index = _status.value.indexOf(HidppFeatures.DEVICE_NAME) ?: return
        val type = ok(conn.request(C.deviceType(dev, index)))?.param(0)
        _status.update { it.copy(deviceType = type) }
        if (type != null && type != C.TYPE_HEADSET) {
            LogitechLog.w("device type $type is not a headset; not driven")
            throw ExplainedConnectException(Words(LogitechStrings.MESSAGE_NOT_HEADSET), retry = false)
        }
        val length = ok(conn.request(C.nameLength(dev, index)))?.param(0)?.coerceAtMost(MAX_NAME) ?: return
        val name = StringBuilder()
        while (name.length < length) {
            val r = ok(conn.request(C.nameChunk(dev, index, name.length))) ?: break
            val take = minOf(r.paramCount, length - name.length)
            if (take <= 0) break
            for (k in 0 until take) {
                val ch = r.param(k)
                name.append(if (ch in 0x20..0x7E) ch.toChar() else ' ')
            }
        }
        _status.update { it.copy(name = name.toString().trim().ifEmpty { null }) }
    }

    // ---- Reads ----------------------------------------------------------------------------

    /** The battery from whichever battery feature the headset listed, unified battery first. */
    suspend fun readBattery() {
        val s = _status.value
        val dev = s.device ?: return
        when {
            s.has(HidppFeatures.UNIFIED_BATTERY) -> {
                val index = s.indexOf(HidppFeatures.UNIFIED_BATTERY)!!
                if (percentIsReal == null) {
                    percentIsReal = ok(conn.request(C.unifiedCapabilities(dev, index)))?.let { it.param(1) and 0x02 != 0 }
                }
                ok(conn.request(C.unifiedStatus(dev, index)))?.let { r -> _status.update { LogitechStateMapping.foldUnified(it, r, percentIsReal == true) } }
            }
            s.has(HidppFeatures.BATTERY_STATUS) -> {
                ok(conn.request(C.batteryStatus(dev, s.indexOf(HidppFeatures.BATTERY_STATUS)!!)))
                    ?.let { r -> _status.update { LogitechStateMapping.foldBatteryStatus(it, r) } }
            }
            s.has(HidppFeatures.ADC_MEASUREMENT) -> {
                val r = conn.request(C.adc(dev, s.indexOf(HidppFeatures.ADC_MEASUREMENT)!!))
                when {
                    r == null -> Unit
                    // The G733's receiver answers "not available" while the headset is off (OpenLogi).
                    r.isError && r.errorCode == Hidpp.ERR_NOT_AVAILABLE -> _status.update { it.copy(linked = false, battery = null, charging = null, millivolts = null) }
                    r.isError || r.isLegacyError -> Unit
                    else -> _status.update { LogitechStateMapping.foldAdc(it, r) }
                }
            }
        }
    }

    suspend fun readSidetone() {
        val s = _status.value
        val dev = s.device ?: return
        val index = s.indexOf(HidppFeatures.SIDETONE) ?: return
        val level = ok(conn.request(C.sidetoneGet(dev, index)))?.param(0)?.takeIf { it in C.SIDETONE_RANGE } ?: return
        _status.update { it.copy(sidetone = level) }
    }

    // ---- Commands -------------------------------------------------------------------------

    suspend fun setVendorControl(id: String, value: Int) {
        if (LogitechStateMapping.controls(_status.value, writes).none { it.id == id }) {
            throw HeadphoneCommandException("These Logitech headphones have no setting \"$id\"")
        }
        if (!writes) throw HeadphoneCommandException(LogitechStateMapping.READ_ONLY_REASON)
        if (value !in C.SIDETONE_RANGE) throw HeadphoneCommandException("Sidetone goes from 0 to 100")
        val index = _status.value.indexOf(HidppFeatures.SIDETONE)!!
        // Before the one write: IRoot must still put sidetone where the table says, so a table read wrong
        // (or a device that changed under Ruru) can never send this write to another feature.
        val check = ok(conn.request(C.featureIndex(device, HidppFeatures.SIDETONE), attempts = 2))
        if (check?.param(0) != index) {
            LogitechLog.w("sidetone: IRoot says index ${check?.param(0)}, the table says $index; not written")
            throw HeadphoneCommandException("The headphones didn't confirm where their sidetone setting is; reconnect and try again")
        }
        LogitechLog.i("sidetone = $value")
        val reply = conn.request(C.sidetoneSet(device, index, value))
            ?: throw HeadphoneCommandException("The headphones didn't confirm the change")
        if (reply.isError || reply.isLegacyError) {
            throw HeadphoneCommandException("The headphones didn't take the change (${Hidpp.errorName(reply.errorCode)})")
        }
        // Read back: the screen shows what the headset reports, not what was asked.
        readSidetone()
        if (_status.value.sidetone != value) LogitechLog.w("sidetone: the headset reports ${_status.value.sidetone} after the write")
    }

    // ---- Events ---------------------------------------------------------------------------

    /** A battery event (software id 0) folds in like a read; anything else is only logged. */
    private fun onEvent(r: HidppReport) {
        val feature = _status.value.features.firstOrNull { it.index == r.featureIndex }?.id ?: return
        val before = _status.value
        when {
            feature == HidppFeatures.ADC_MEASUREMENT && r.function == 0 -> _status.update { LogitechStateMapping.foldAdc(it, r) }
            feature == HidppFeatures.UNIFIED_BATTERY && r.function == 0 -> _status.update { LogitechStateMapping.foldUnified(it, r, percentIsReal == true) }
            feature == HidppFeatures.BATTERY_STATUS && r.function == 0 -> _status.update { LogitechStateMapping.foldBatteryStatus(it, r) }
            else -> return
        }
        if (_status.value != before) _pushes.tryEmit(r)
    }

    private fun ok(r: HidppReport?): HidppReport? = r?.takeUnless { it.isError || it.isLegacyError }

    private fun nextPing(): Int {
        nextPing = if (nextPing >= 0xF0) 0x11 else nextPing + 1
        return nextPing
    }

    companion object {
        const val UNSUPPORTED = "Wubwob's Logitech support doesn't have that setting"
        const val LAB_TITLE = "Logitech HID++ 2.0"
        const val PING_TIMEOUT_MS = 800L
        private const val MAX_NAME = 64
    }
}

/** What Ruru read from a Logitech headset, one line each: the probe and the Lab print it. Never an address or a serial number. */
object LogitechReport {
    fun lines(s: LogitechStatus, model: LogitechModel?, productId: Int?): List<String> = buildList {
        add("Model: ${model?.fullName ?: "not in Wubwob's table (read only)"}${productId?.let { " (USB product ${hex4(it)})" } ?: ""}")
        add("HID++ ${s.protocol ?: "?"} on device ${s.device?.let(::hex) ?: "?"}")
        s.deviceType?.let { add("Device type: $it${if (it == C.TYPE_HEADSET) " (headset)" else ""}") }
        s.name?.let { add("Name: $it") }
        add("Features (${s.features.size}):")
        for (f in s.features) {
            val flags = buildList {
                if (f.hidden) add("hidden")
                if (f.engineering) add("engineering")
                if (f.obsolete) add("obsolete")
                if (f.id in HidppFeatures.NEVER) add("never sent")
                if (f.id in HidppFeatures.USED && !f.untouchable) add("read by Wubwob")
            }
            add("  [${hex(f.index)}] ${hex4(f.id)} ${HidppFeatures.name(f.id) ?: "unknown"} v${f.version}${if (flags.isEmpty()) "" else " (${flags.joinToString()})"}")
        }
        val battery = when {
            s.linked == false -> "headset off or out of range"
            s.battery == null -> "not reported"
            else -> "${s.battery}%" + (s.millivolts?.let { " (${it / 1000}.${(it % 1000).toString().padStart(3, '0')} V, estimated)" } ?: "") +
                (if (s.charging == true) ", charging" else "")
        }
        add("Battery: $battery")
        add("Sidetone: ${s.sidetone?.toString() ?: if (s.has(HidppFeatures.SIDETONE)) "listed, no answer" else "not listed"}")
        add("Noise cancelling: not listed (no HID++ feature for it is public)")
    }
}
