package io.github.langkurst.ruru.platform.macos

import com.sun.jna.Callback
import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.NativeLibrary
import com.sun.jna.Pointer
import io.github.langkurst.ruru.link.HidCollection
import io.github.langkurst.ruru.link.HidDevice
import io.github.langkurst.ruru.link.UsbIds
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * One HID collection macOS lists, with the opaque [key] of the IOHIDDevice it belongs to. All
 * collections of one IOHIDDevice share the key.
 */
class MacHidCollection(val key: String, val collection: HidCollection)

/**
 * USB HID headsets on macOS, through IOKit's IOHIDManager and CoreFoundation (JNA). Listing only
 * reads each device's registry properties: the manager is never opened (opening it opens every HID
 * device and can raise the Input Monitoring prompt). Only a device the maker's match accepted is
 * opened, on its own, non-exclusively.
 */
object MacHid {
    private const val UTF8 = 0x08000100
    private const val SINT32 = 3
    private const val KIO_HID_REPORT_TYPE_OUTPUT = 1
    private const val MAX_REPORT = 64
    private const val RUN_SLICE_SECONDS = 0.25

    /** The key for one IOHIDDevice: its USB location, ids and primary usage (several interfaces of one device share the first two). Pure. */
    internal fun keyOf(location: Long, ids: UsbIds, primaryPage: Int, primaryUsage: Int): String =
        "mac:" + location.toString(16) + ":" + ids + ":" + primaryPage.toString(16) + ":" + primaryUsage.toString(16)

    /** Every USB HID collection macOS lists right now. */
    fun list(): List<MacHidCollection> = withDevices { devices -> devices.flatMap { describe(it) } }

    /** Opens the IOHIDDevice named by [key], found again in a fresh listing. */
    fun open(key: String): HidDevice {
        val cf = CoreFoundation.INSTANCE
        val io = IOKit.INSTANCE
        val manager = io.IOHIDManagerCreate(null, 0) ?: throw IOException("macOS would not list its HID devices")
        var keep = false
        try {
            io.IOHIDManagerSetDeviceMatching(manager, null)
            val set = io.IOHIDManagerCopyDevices(manager) ?: throw IOException("The USB headset is no longer plugged in")
            val device = try {
                devicesOf(set).firstOrNull { d -> describe(d).any { it.key == key } }?.also { cf.CFRetain(it) }
            } finally {
                cf.CFRelease(set)
            }
            if (device == null) throw IOException("The USB headset is no longer plugged in")
            try {
                val dev = Device(manager, device)
                keep = true
                return dev
            } catch (e: Throwable) {
                cf.CFRelease(device)
                throw e
            }
        } finally {
            if (!keep) cf.CFRelease(manager)
        }
    }

    private fun <T> withDevices(block: (List<Pointer>) -> T): T {
        val cf = CoreFoundation.INSTANCE
        val io = IOKit.INSTANCE
        val manager = io.IOHIDManagerCreate(null, 0) ?: throw IOException("macOS would not list its HID devices")
        try {
            io.IOHIDManagerSetDeviceMatching(manager, null)
            val set = io.IOHIDManagerCopyDevices(manager) ?: return block(emptyList())
            try {
                return block(devicesOf(set))
            } finally {
                cf.CFRelease(set)
            }
        } finally {
            cf.CFRelease(manager)
        }
    }

    private fun devicesOf(set: Pointer): List<Pointer> {
        val cf = CoreFoundation.INSTANCE
        val count = cf.CFSetGetCount(set).toInt()
        if (count <= 0) return emptyList()
        val values = Memory(count * 8L)
        cf.CFSetGetValues(set, values)
        return (0 until count).map { values.getPointer(it * 8L) }
    }

    /** The collections of one IOHIDDevice, empty unless it is a USB one. */
    private fun describe(dev: Pointer): List<MacHidCollection> {
        if (string(dev, "Transport") != "USB") return emptyList()
        val vendor = number(dev, "VendorID") ?: return emptyList()
        val product = number(dev, "ProductID") ?: return emptyList()
        if (vendor !in 0..0xFFFF || product !in 0..0xFFFF) return emptyList()
        val ids = UsbIds(vendor.toInt(), product.toInt())
        val name = string(dev, "Product")
        val maker = string(dev, "Manufacturer")
        val location = number(dev, "LocationID") ?: 0L
        val primaryPage = number(dev, "PrimaryUsagePage")?.toInt() ?: 0
        val primaryUsage = number(dev, "PrimaryUsage")?.toInt() ?: 0
        val key = keyOf(location, ids, primaryPage, primaryUsage)
        val pairs = usagePairs(dev).ifEmpty { if (primaryPage != 0) listOf(primaryPage to primaryUsage) else emptyList() }
        return pairs.map { (page, usage) -> MacHidCollection(key, HidCollection(ids, name, page, usage, maker)) }
    }

    private fun usagePairs(dev: Pointer): List<Pair<Int, Int>> {
        val cf = CoreFoundation.INSTANCE
        val array = property(dev, "DeviceUsagePairs") ?: return emptyList()
        if (cf.CFGetTypeID(array) != cf.CFArrayGetTypeID()) return emptyList()
        val out = ArrayList<Pair<Int, Int>>()
        for (i in 0 until cf.CFArrayGetCount(array)) {
            val dict = cf.CFArrayGetValueAtIndex(array, i) ?: continue
            if (cf.CFGetTypeID(dict) != cf.CFDictionaryGetTypeID()) continue
            val page = dictNumber(dict, "DeviceUsagePage") ?: continue
            val usage = dictNumber(dict, "DeviceUsage") ?: continue
            out += page.toInt() to usage.toInt()
        }
        return out
    }

    /** A CFString constant for [text], released after [block]. */
    private inline fun <T> withKey(text: String, block: (Pointer) -> T): T {
        val cf = CoreFoundation.INSTANCE
        val key = cf.CFStringCreateWithCString(null, text, UTF8) ?: throw IOException("macOS would not make a string")
        try {
            return block(key)
        } finally {
            cf.CFRelease(key)
        }
    }

    private fun property(dev: Pointer, name: String): Pointer? = withKey(name) { IOKit.INSTANCE.IOHIDDeviceGetProperty(dev, it) }

    private fun string(dev: Pointer, name: String): String? {
        val cf = CoreFoundation.INSTANCE
        val value = property(dev, name) ?: return null
        if (cf.CFGetTypeID(value) != cf.CFStringGetTypeID()) return null
        val buf = Memory(256).apply { clear() }
        if (cf.CFStringGetCString(value, buf, 256, UTF8).toInt() == 0) return null
        return buf.getString(0, "UTF-8").trim().takeIf { it.isNotEmpty() }
    }

    private fun number(dev: Pointer, name: String): Long? = property(dev, name)?.let { numberOf(it) }

    private fun dictNumber(dict: Pointer, name: String): Long? =
        withKey(name) { CoreFoundation.INSTANCE.CFDictionaryGetValue(dict, it) }?.let { numberOf(it) }

    private fun numberOf(value: Pointer): Long? {
        val cf = CoreFoundation.INSTANCE
        if (cf.CFGetTypeID(value) != cf.CFNumberGetTypeID()) return null
        val out = Memory(4)
        if (cf.CFNumberGetValue(value, SINT32, out).toInt() == 0) return null
        return out.getInt(0).toLong() and 0xFFFFFFFFL
    }

    /**
     * One opened IOHIDDevice. A daemon thread owns its run loop: it schedules the device, collects
     * input reports into [reports] and stops when the device is closed or unplugged.
     */
    private class Device(private val manager: Pointer, private val device: Pointer) : HidDevice {
        private val io = IOKit.INSTANCE
        private val cf = CoreFoundation.INSTANCE
        private val reports = LinkedBlockingQueue<ByteArray>()
        @Volatile private var closed = false
        @Volatile private var gone = false
        private val buffer = Memory(MAX_REPORT.toLong())

        // The callbacks are fields so the JVM never collects them while macOS still holds them.
        private val inputCallback = object : InputReportCallback {
            override fun callback(context: Pointer?, result: Int, sender: Pointer?, type: Int, reportId: Int, report: Pointer?, length: Long) {
                if (report == null || length <= 0) return
                val bytes = report.getByteArray(0, length.toInt().coerceAtMost(MAX_REPORT))
                reports.offer(withReportId(bytes, reportId))
            }
        }
        private val removalCallback = object : RemovalCallback {
            override fun callback(context: Pointer?, result: Int, sender: Pointer?) {
                gone = true
            }
        }

        private val ready = CountDownLatch(1)
        private val thread: Thread

        init {
            val rc = io.IOHIDDeviceOpen(device, 0)
            if (rc != 0) {
                throw IOException(
                    if (rc == KIO_RETURN_NOT_PERMITTED) "macOS didn't let Wubwob open the headset's control channel (check Privacy settings)"
                    else "macOS couldn't open the headset's control channel (error 0x${rc.toUInt().toString(16)})",
                )
            }
            thread = Thread(::runLoop, "ruru-hid-runloop").apply { isDaemon = true }
            thread.start()
            if (!ready.await(5, TimeUnit.SECONDS)) {
                closed = true
                thread.join(2_000)
                throw IOException("macOS was slow to start the headset's control channel")
            }
            if (gone) throw IOException("macOS couldn't start the headset's control channel")
        }

        private fun runLoop() {
            val mode: Pointer
            val loop: Pointer
            try {
                mode = NativeLibrary.getInstance("CoreFoundation").getGlobalVariableAddress("kCFRunLoopDefaultMode").getPointer(0)
                loop = cf.CFRunLoopGetCurrent()
            } catch (e: Throwable) {
                // Nothing was scheduled: close the device here, and let init's wait end now rather than time out.
                io.IOHIDDeviceClose(device, 0)
                gone = true
                ready.countDown()
                return
            }
            try {
                io.IOHIDDeviceRegisterInputReportCallback(device, buffer, MAX_REPORT.toLong(), inputCallback, null)
                io.IOHIDDeviceRegisterRemovalCallback(device, removalCallback, null)
                io.IOHIDDeviceScheduleWithRunLoop(device, loop, mode)
                ready.countDown()
                while (!closed && !gone) cf.CFRunLoopRunInMode(mode, RUN_SLICE_SECONDS, 0)
            } finally {
                ready.countDown()
                io.IOHIDDeviceUnscheduleFromRunLoop(device, loop, mode)
                io.IOHIDDeviceClose(device, 0)
            }
        }

        override fun read(timeoutMs: Int): ByteArray? {
            reports.poll()?.let { return it }
            if (gone) throw IOException("the USB headset is gone")
            if (closed) throw IOException("the USB headset is closed")
            val next = reports.poll(timeoutMs.toLong().coerceAtLeast(0), TimeUnit.MILLISECONDS)
            if (next == null && gone) throw IOException("the USB headset is gone")
            return next
        }

        override fun write(report: ByteArray) {
            if (closed) throw IOException("the USB headset is closed")
            if (gone) throw IOException("the USB headset is gone")
            if (report.isEmpty()) throw IOException("An empty report can't be sent")
            val mem = Memory(report.size.toLong()).apply { write(0, report, 0, report.size) }
            val rc = io.IOHIDDeviceSetReport(device, KIO_HID_REPORT_TYPE_OUTPUT, (report[0].toLong() and 0xFF), mem, report.size.toLong())
            if (rc != 0) throw IOException("writing to the headset failed (error 0x${rc.toUInt().toString(16)})")
        }

        override fun close() {
            if (closed) return
            closed = true
            thread.join(2_000)
            // Only let go of the device once its thread is done with it; if it never finishes, leak rather than crash.
            if (!thread.isAlive) {
                cf.CFRelease(device)
                cf.CFRelease(manager)
            }
        }
    }

    /** An input report as the callback hands it over: the id first (numbered reports sometimes arrive without it). Pure. */
    internal fun withReportId(bytes: ByteArray, reportId: Int): ByteArray =
        if (reportId != 0 && (bytes.isEmpty() || (bytes[0].toInt() and 0xFF) != reportId)) byteArrayOf(reportId.toByte()) + bytes else bytes

    private const val KIO_RETURN_NOT_PERMITTED = 0xE00002E2.toInt()

    /** `void (*IOHIDReportCallback)(void *context, IOReturn result, void *sender, IOHIDReportType type, uint32_t reportID, uint8_t *report, CFIndex length)` */
    internal interface InputReportCallback : Callback {
        fun callback(context: Pointer?, result: Int, sender: Pointer?, type: Int, reportId: Int, report: Pointer?, length: Long)
    }

    /** `void (*IOHIDCallback)(void *context, IOReturn result, void *sender)` */
    internal interface RemovalCallback : Callback {
        fun callback(context: Pointer?, result: Int, sender: Pointer?)
    }

    @Suppress("FunctionName")
    private interface CoreFoundation : Library {
        fun CFRelease(value: Pointer)
        fun CFRetain(value: Pointer): Pointer?
        fun CFGetTypeID(value: Pointer): Long
        fun CFNumberGetTypeID(): Long
        fun CFStringGetTypeID(): Long
        fun CFArrayGetTypeID(): Long
        fun CFDictionaryGetTypeID(): Long
        fun CFSetGetCount(set: Pointer): Long
        fun CFSetGetValues(set: Pointer, values: Pointer)
        fun CFArrayGetCount(array: Pointer): Long
        fun CFArrayGetValueAtIndex(array: Pointer, index: Long): Pointer?
        fun CFDictionaryGetValue(dict: Pointer, key: Pointer): Pointer?
        fun CFStringCreateWithCString(allocator: Pointer?, text: String, encoding: Int): Pointer?
        fun CFStringGetCString(string: Pointer, buffer: Pointer, size: Long, encoding: Int): Byte
        fun CFNumberGetValue(number: Pointer, type: Int, out: Pointer): Byte
        fun CFRunLoopGetCurrent(): Pointer
        fun CFRunLoopRunInMode(mode: Pointer, seconds: Double, returnAfterSourceHandled: Byte): Int

        companion object {
            val INSTANCE: CoreFoundation = Native.load("CoreFoundation", CoreFoundation::class.java)
        }
    }

    @Suppress("FunctionName")
    private interface IOKit : Library {
        fun IOHIDManagerCreate(allocator: Pointer?, options: Int): Pointer?
        fun IOHIDManagerSetDeviceMatching(manager: Pointer, matching: Pointer?)
        fun IOHIDManagerCopyDevices(manager: Pointer): Pointer?
        fun IOHIDDeviceGetProperty(device: Pointer, key: Pointer): Pointer?
        fun IOHIDDeviceOpen(device: Pointer, options: Int): Int
        fun IOHIDDeviceClose(device: Pointer, options: Int): Int
        fun IOHIDDeviceRegisterInputReportCallback(device: Pointer, report: Pointer, length: Long, callback: InputReportCallback, context: Pointer?)
        fun IOHIDDeviceRegisterRemovalCallback(device: Pointer, callback: RemovalCallback, context: Pointer?)
        fun IOHIDDeviceScheduleWithRunLoop(device: Pointer, runLoop: Pointer, mode: Pointer)
        fun IOHIDDeviceUnscheduleFromRunLoop(device: Pointer, runLoop: Pointer, mode: Pointer)
        fun IOHIDDeviceSetReport(device: Pointer, type: Int, reportId: Long, report: Pointer, length: Long): Int

        companion object {
            val INSTANCE: IOKit = Native.load("IOKit", IOKit::class.java)
        }
    }
}
