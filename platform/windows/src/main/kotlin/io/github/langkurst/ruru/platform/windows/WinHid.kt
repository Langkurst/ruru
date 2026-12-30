package io.github.langkurst.ruru.platform.windows

import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.WString
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.PointerByReference
import io.github.langkurst.ruru.link.HidCollection
import io.github.langkurst.ruru.link.HidDevice
import io.github.langkurst.ruru.link.UsbIds
import java.io.IOException

/** One HID top-level collection Windows lists: its device path (kept inside the app), what it is, and its report lengths. */
class WinHidCollection(
    val path: String,
    val collection: HidCollection,
    val inputLength: Int,
    val outputLength: Int,
)

/** The struct sizes and offsets the HID calls need, for 64-bit and 32-bit Windows. Pure, so the tests can check both. */
internal object WinHidLayout {
    /** SP_DEVICE_INTERFACE_DATA: cbSize, a GUID, Flags and a pointer-sized Reserved. */
    fun interfaceDataSize(pointerSize: Int): Int = if (pointerSize == 8) 32 else 28

    /** The `cbSize` SetupDiGetDeviceInterfaceDetailW wants in SP_DEVICE_INTERFACE_DETAIL_DATA_W (not the buffer's size). */
    fun detailCbSize(pointerSize: Int): Int = if (pointerSize == 8) 8 else 6

    /** Where the device path starts in that struct. */
    const val DETAIL_PATH_OFFSET = 4

    /** OVERLAPPED: Internal, InternalHigh, the Offset union (8 bytes), hEvent. */
    fun overlappedSize(pointerSize: Int): Int = if (pointerSize == 8) 32 else 20

    fun overlappedEventOffset(pointerSize: Int): Int = if (pointerSize == 8) 24 else 16

    /** [report] zero-padded to [outputLength], the length Windows insists on for an output report. */
    fun padOutput(report: ByteArray, outputLength: Int): ByteArray {
        if (outputLength <= 0) throw IOException("The headset's control channel takes no output reports")
        if (report.size > outputLength) throw IOException("A ${report.size}-byte report is longer than the ${outputLength} bytes the headset takes")
        return if (report.size == outputLength) report else report.copyOf(outputLength)
    }
}

/**
 * What each HID interface turned out to be, kept by device path so a search that repeats every few seconds
 * opens only interfaces it has not seen. A path that could not be read is remembered too (a keyboard that
 * refuses is not asked again). [retainOnly] forgets paths Windows no longer lists, so a device that is
 * unplugged and plugged back in is read afresh.
 */
internal class HidDescriptionCache(private val describe: (String) -> WinHidCollection?) {
    private val known = HashMap<String, WinHidCollection?>()

    @Synchronized
    fun get(path: String): WinHidCollection? {
        if (known.containsKey(path)) return known[path]
        return describe(path).also { known[path] = it }
    }

    @Synchronized
    fun retainOnly(paths: Set<String>) {
        known.keys.retainAll(paths)
    }
}

/**
 * USB HID headsets on Windows, through SetupAPI and the HID class driver's own user-mode API
 * (hid.dll). Listing opens each interface with zero access (it reads attributes and strings and
 * sends nothing, and works on keyboards and mice too); only a collection the maker's match has
 * accepted is opened for reading and writing.
 */
object WinHid {
    private const val DIGCF_PRESENT = 0x2
    private const val DIGCF_DEVICEINTERFACE = 0x10
    private const val ERROR_NO_MORE_ITEMS = 259
    private const val ERROR_INSUFFICIENT_BUFFER = 122
    private const val ERROR_ACCESS_DENIED = 5
    private const val ERROR_IO_PENDING = 997
    private const val ERROR_DEVICE_NOT_CONNECTED = 1167
    private const val FILE_SHARE_READ_WRITE = 0x3
    private const val OPEN_EXISTING = 3
    private const val FILE_FLAG_OVERLAPPED = 0x40000000
    private const val GENERIC_READ_WRITE = 0x80000000.toInt() or 0x40000000
    private const val WAIT_OBJECT_0 = 0
    private const val WAIT_TIMEOUT = 0x102
    private const val HIDP_STATUS_SUCCESS = 0x00110000
    private const val STRING_BYTES = 256L
    private val PTR = Native.POINTER_SIZE

    private val descriptions = HidDescriptionCache(::describe)

    private fun isInvalid(h: Pointer?): Boolean = h == null || Pointer.nativeValue(h) == -1L

    /** Every HID collection Windows lists right now. Throws only if SetupAPI itself fails; a path that can't be read is skipped. */
    fun list(): List<WinHidCollection> {
        val setup = SetupApi.INSTANCE
        val hidApi = HidApi.INSTANCE
        val guid = Memory(16)
        hidApi.HidD_GetHidGuid(guid)
        val rawSet = setup.SetupDiGetClassDevsW(guid, null, null, DIGCF_PRESENT or DIGCF_DEVICEINTERFACE)
        if (isInvalid(rawSet)) throw IOException("Windows would not list its HID devices")
        val set: Pointer = rawSet!!
        val out = ArrayList<WinHidCollection>()
        val seen = HashSet<String>()
        try {
            val data = Memory(WinHidLayout.interfaceDataSize(PTR).toLong())
            var index = 0
            while (true) {
                data.clear()
                data.setInt(0, WinHidLayout.interfaceDataSize(PTR))
                if (setup.SetupDiEnumDeviceInterfaces(set, null, guid, index, data) == 0) {
                    if (Native.getLastError() == ERROR_NO_MORE_ITEMS) break
                    throw IOException("Windows stopped listing its HID devices")
                }
                index++
                val path = interfacePath(set, data) ?: continue
                seen += path
                descriptions.get(path)?.let { out += it }
            }
            descriptions.retainOnly(seen)
        } finally {
            setup.SetupDiDestroyDeviceInfoList(set)
        }
        return out
    }

    private fun interfacePath(set: Pointer, data: Pointer): String? {
        val setup = SetupApi.INSTANCE
        val needed = IntByReference(0)
        setup.SetupDiGetDeviceInterfaceDetailW(set, data, null, 0, needed, null)
        if (Native.getLastError() != ERROR_INSUFFICIENT_BUFFER || needed.value < WinHidLayout.DETAIL_PATH_OFFSET + 2) return null
        val detail = Memory(needed.value.toLong())
        detail.clear()
        detail.setInt(0, WinHidLayout.detailCbSize(PTR))
        if (setup.SetupDiGetDeviceInterfaceDetailW(set, data, detail, needed.value, null, null) == 0) return null
        return detail.getWideString(WinHidLayout.DETAIL_PATH_OFFSET.toLong())
    }

    /** What one interface is, read with zero access; null when any of the attribute or caps calls fail. */
    private fun describe(path: String): WinHidCollection? {
        val k = Kernel32.INSTANCE
        val hidApi = HidApi.INSTANCE
        val raw = k.CreateFileW(WString(path), 0, FILE_SHARE_READ_WRITE, null, OPEN_EXISTING, 0, null)
        if (isInvalid(raw)) return null
        val handle: Pointer = raw!!
        try {
            val attrs = Memory(12).apply { clear(); setInt(0, 12) }
            if (hidApi.HidD_GetAttributes(handle, attrs).toInt() == 0) return null
            val ids = UsbIds(attrs.getShort(4).toInt() and 0xFFFF, attrs.getShort(6).toInt() and 0xFFFF)

            val preparsed = PointerByReference()
            if (hidApi.HidD_GetPreparsedData(handle, preparsed).toInt() == 0) return null
            val caps = Memory(64).apply { clear() }
            val status = try {
                hidApi.HidP_GetCaps(preparsed.value, caps)
            } finally {
                hidApi.HidD_FreePreparsedData(preparsed.value)
            }
            if (status != HIDP_STATUS_SUCCESS) return null
            val usage = caps.getShort(0).toInt() and 0xFFFF
            val usagePage = caps.getShort(2).toInt() and 0xFFFF
            val inputLength = caps.getShort(4).toInt() and 0xFFFF
            val outputLength = caps.getShort(6).toInt() and 0xFFFF

            val product = string(handle) { h, b -> hidApi.HidD_GetProductString(h, b, STRING_BYTES.toInt()) }
            val maker = string(handle) { h, b -> hidApi.HidD_GetManufacturerString(h, b, STRING_BYTES.toInt()) }
            return WinHidCollection(path, HidCollection(ids, product, usagePage, usage, maker), inputLength, outputLength)
        } finally {
            k.CloseHandle(handle)
        }
    }

    private inline fun string(handle: Pointer, call: (Pointer, Pointer) -> Byte): String? {
        val buf = Memory(STRING_BYTES).apply { clear() }
        if (call(handle, buf).toInt() == 0) return null
        return buf.getWideString(0).trim().takeIf { it.isNotEmpty() }
    }

    /** Opens [c] for reading and writing. Reports are whole, the report id first, both ways. */
    fun open(c: WinHidCollection): HidDevice {
        val handle = Kernel32.INSTANCE.CreateFileW(WString(c.path), GENERIC_READ_WRITE, FILE_SHARE_READ_WRITE, null, OPEN_EXISTING, FILE_FLAG_OVERLAPPED, null)
        if (isInvalid(handle)) {
            val err = Native.getLastError()
            if (err == ERROR_ACCESS_DENIED) throw IOException("Windows didn't let Wubwob open the headset's control channel")
            throw IOException("Windows couldn't open the headset's control channel (error $err)")
        }
        return try {
            Device(handle!!, c.inputLength, c.outputLength)
        } catch (e: Throwable) {
            Kernel32.INSTANCE.CloseHandle(handle!!)
            throw e
        }
    }

    private class Device(private val handle: Pointer, private val inputLength: Int, private val outputLength: Int) : HidDevice {
        private val k = Kernel32.INSTANCE
        private val readLock = Any()
        private val writeLock = Any()
        @Volatile private var open = true

        // One OVERLAPPED, event and buffer each for the read that stays pending between calls and for writes.
        private val readOv = Memory(WinHidLayout.overlappedSize(PTR).toLong())
        private val readBuf = Memory(maxOf(inputLength, 1).toLong())
        private val readEvent: Pointer = k.CreateEventW(null, 1, 0, null) ?: throw IOException("Windows couldn't make an event for the headset")
        private val writeOv = Memory(WinHidLayout.overlappedSize(PTR).toLong())
        private val writeBuf = Memory(maxOf(outputLength, 1).toLong())
        private val writeEvent: Pointer = k.CreateEventW(null, 1, 0, null) ?: run {
            k.CloseHandle(readEvent)
            throw IOException("Windows couldn't make an event for the headset")
        }
        private var pending = false

        private fun arm(ov: Memory, event: Pointer) {
            ov.clear()
            ov.setPointer(WinHidLayout.overlappedEventOffset(PTR).toLong(), event)
        }

        override fun read(timeoutMs: Int): ByteArray? = synchronized(readLock) {
            if (!open) throw IOException("the USB headset is closed")
            if (inputLength <= 0) throw IOException("The headset's control channel gives no input reports")
            if (!pending) {
                arm(readOv, readEvent)
                if (k.ReadFile(handle, readBuf, inputLength, null, readOv) == 0) {
                    val err = Native.getLastError()
                    if (err != ERROR_IO_PENDING) throw readFailure(err)
                }
                pending = true
            }
            when (k.WaitForSingleObject(readEvent, timeoutMs.coerceAtLeast(0))) {
                WAIT_TIMEOUT -> return null // the read stays pending for the next call
                WAIT_OBJECT_0 -> {}
                else -> throw IOException("waiting for the headset failed (error ${Native.getLastError()})")
            }
            val got = IntByReference(0)
            val ok = k.GetOverlappedResult(handle, readOv, got, 0)
            pending = false
            if (ok == 0) throw readFailure(Native.getLastError())
            if (got.value <= 0) null else readBuf.getByteArray(0, got.value)
        }

        private fun readFailure(err: Int) =
            if (err == ERROR_DEVICE_NOT_CONNECTED) IOException("the USB headset is gone") else IOException("reading the headset failed (error $err)")

        override fun write(report: ByteArray) = synchronized(writeLock) {
            if (!open) throw IOException("the USB headset is closed")
            val padded = WinHidLayout.padOutput(report, outputLength)
            writeBuf.write(0, padded, 0, padded.size)
            arm(writeOv, writeEvent)
            if (k.WriteFile(handle, writeBuf, padded.size, null, writeOv) == 0) {
                val err = Native.getLastError()
                if (err != ERROR_IO_PENDING) throw IOException("writing to the headset failed (error $err)")
            }
            val done = IntByReference(0)
            if (k.GetOverlappedResult(handle, writeOv, done, 1) == 0) throw IOException("writing to the headset failed (error ${Native.getLastError()})")
            if (done.value != padded.size) throw IOException("the headset did not take the whole report")
        }

        private val closing = java.util.concurrent.atomic.AtomicBoolean(false)

        override fun close() {
            // One closer only, and the cancel comes before the locks: a write stalled inside GetOverlappedResult
            // holds writeLock until its I/O ends, so cancelling first is what lets it (and close) finish.
            if (!closing.compareAndSet(false, true)) return
            k.CancelIoEx(handle, null)
            synchronized(readLock) {
                synchronized(writeLock) {
                    if (!open) return
                    open = false
                    k.CancelIoEx(handle, null)
                    if (pending) {
                        k.GetOverlappedResult(handle, readOv, IntByReference(0), 1) // wait for the cancelled read; its error is expected
                        pending = false
                    }
                    k.CloseHandle(readEvent)
                    k.CloseHandle(writeEvent)
                    k.CloseHandle(handle)
                }
            }
        }
    }

    @Suppress("FunctionName")
    private interface SetupApi : Library {
        fun SetupDiGetClassDevsW(classGuid: Pointer, enumerator: Pointer?, hwnd: Pointer?, flags: Int): Pointer?
        fun SetupDiEnumDeviceInterfaces(set: Pointer, devInfo: Pointer?, classGuid: Pointer, index: Int, data: Pointer): Int
        fun SetupDiGetDeviceInterfaceDetailW(set: Pointer, data: Pointer, detail: Pointer?, size: Int, required: IntByReference?, devInfo: Pointer?): Int
        fun SetupDiDestroyDeviceInfoList(set: Pointer): Int

        companion object {
            val INSTANCE: SetupApi = Native.load("setupapi", SetupApi::class.java)
        }
    }

    /** hid.dll's BOOLEAN results are one byte, so they come back as Byte, not a 32-bit BOOL. */
    @Suppress("FunctionName")
    private interface HidApi : Library {
        fun HidD_GetHidGuid(guid: Pointer)
        fun HidD_GetAttributes(handle: Pointer, attrs: Pointer): Byte
        fun HidD_GetPreparsedData(handle: Pointer, preparsed: PointerByReference): Byte
        fun HidD_FreePreparsedData(preparsed: Pointer): Byte
        fun HidP_GetCaps(preparsed: Pointer, caps: Pointer): Int
        fun HidD_GetProductString(handle: Pointer, buffer: Pointer, bytes: Int): Byte
        fun HidD_GetManufacturerString(handle: Pointer, buffer: Pointer, bytes: Int): Byte

        companion object {
            val INSTANCE: HidApi = Native.load("hid", HidApi::class.java)
        }
    }

    @Suppress("FunctionName")
    private interface Kernel32 : Library {
        fun CreateFileW(name: WString, access: Int, share: Int, security: Pointer?, disposition: Int, flags: Int, template: Pointer?): Pointer?
        fun ReadFile(handle: Pointer, buffer: Pointer, bytes: Int, read: IntByReference?, overlapped: Pointer): Int
        fun WriteFile(handle: Pointer, buffer: Pointer, bytes: Int, written: IntByReference?, overlapped: Pointer): Int
        fun GetOverlappedResult(handle: Pointer, overlapped: Pointer, transferred: IntByReference, wait: Int): Int
        fun WaitForSingleObject(handle: Pointer, millis: Int): Int
        fun CreateEventW(security: Pointer?, manualReset: Int, initial: Int, name: WString?): Pointer?
        fun CancelIoEx(handle: Pointer, overlapped: Pointer?): Int
        fun CloseHandle(handle: Pointer): Int

        companion object {
            val INSTANCE: Kernel32 = Native.load("kernel32", Kernel32::class.java)
        }
    }
}
