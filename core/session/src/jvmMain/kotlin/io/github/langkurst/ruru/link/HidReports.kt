package io.github.langkurst.ruru.link

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * One opened HID collection, as each desktop system hands it over (Windows' HID class driver, macOS'
 * IOHIDDevice, Linux's hidraw). Reports are whole, the report id first, both ways.
 */
interface HidDevice : AutoCloseable {
    /**
     * The next input report, waiting at most [timeoutMs]; null when none came. Throws [IOException]
     * when the device is gone (unplugged, receiver out of range is still a device).
     */
    fun read(timeoutMs: Int): ByteArray?

    /** One output report, report id first. */
    fun write(report: ByteArray)

    override fun close()
}

/**
 * The shared session's byte pipe over a [HidDevice]: each chunk of [incoming] is one input report and
 * each [write] one output report, never split or joined (HID++ frames are whole reports). Reads block
 * on a background thread with a short timeout so [close] is noticed quickly; a device that goes away
 * ends [incoming] with the error.
 */
class HidReportTransport(private val device: HidDevice, private val pollMs: Int = READ_POLL_MS) : ByteTransport {
    @Volatile private var open = true
    private val writes = Mutex()

    override val isConnected: Boolean get() = open

    override val incoming: Flow<ByteArray> = flow {
        while (open) {
            val report = try {
                device.read(pollMs)
            } catch (e: IOException) {
                if (!open) break // closed by us: end quietly
                open = false
                throw e
            }
            if (report != null && report.isNotEmpty()) emit(report)
        }
    }.flowOn(Dispatchers.IO)

    override suspend fun write(bytes: ByteArray) = withContext(Dispatchers.IO) {
        if (!open) throw IOException("the USB headset is closed")
        writes.withLock { device.write(bytes) }
    }

    override fun close() {
        if (!open) return
        open = false
        runCatching { device.close() }
    }

    companion object {
        /** How long one blocking read waits before checking whether the transport was closed. */
        const val READ_POLL_MS = 250
    }
}
