package io.github.langkurst.ruru.platform.linux

import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import io.github.langkurst.ruru.link.ExplainedConnectException
import io.github.langkurst.ruru.link.HidCollection
import io.github.langkurst.ruru.link.HidDescriptor
import io.github.langkurst.ruru.link.HidDevice
import io.github.langkurst.ruru.link.UsbIds
import io.github.langkurst.ruru.link.Words
import java.io.File
import java.io.IOException
import kotlin.concurrent.withLock

/**
 * USB HID headsets on Linux: the list comes from sysfs (`/sys/class/hidraw`), which names each
 * node's bus, ids, product and report descriptor without opening anything; a node is opened (hidraw
 * through libc) only when the maker's match has accepted one of its collections.
 */
internal object LinuxHidraw {
    private const val BUS_USB = 0x0003

    /** Every top-level collection of every USB hidraw node under [sysfsRoot], with the node's `/dev` path; unreadable nodes are skipped. */
    fun collections(sysfsRoot: File = File("/sys/class/hidraw")): List<Pair<String, HidCollection>> {
        val dirs = sysfsRoot.listFiles { f -> f.name.startsWith("hidraw") }?.sortedBy { it.name } ?: return emptyList()
        return dirs.flatMap { dir ->
            try {
                node(dir)
            } catch (e: Exception) {
                emptyList()
            }
        }
    }

    private fun node(dir: File): List<Pair<String, HidCollection>> {
        val uevent = File(dir, "device/uevent").readLines()
        val hidId = uevent.firstOrNull { it.startsWith("HID_ID=") }?.substringAfter('=')?.split(':') ?: return emptyList()
        if (hidId.size != 3 || hidId[0].toInt(16) != BUS_USB) return emptyList()
        val ids = UsbIds(hidId[1].toLong(16).toInt() and 0xFFFF, hidId[2].toLong(16).toInt() and 0xFFFF)
        // Linux already joins the maker and the product in HID_NAME.
        val product = uevent.firstOrNull { it.startsWith("HID_NAME=") }?.substringAfter('=')?.trim()?.takeIf { it.isNotEmpty() }
        val usages = HidDescriptor.topLevelUsages(File(dir, "device/report_descriptor").readBytes())
        return usages.map { (page, usage) -> ("/dev/" + dir.name) to HidCollection(ids, product, page, usage, manufacturer = null) }
    }

    /** Opens [path] read/write. Permission refused is explained (a udev rule is the fix); other failures are plain I/O errors. */
    fun open(path: String): HidDevice {
        val fd = LibC.INSTANCE.open(path, O_RDWR or O_CLOEXEC)
        if (fd < 0) {
            val errno = Native.getLastError()
            if (errno == EACCES) throw ExplainedConnectException(Words("logitech_message_hidraw_permission"), retry = false)
            throw IOException("Linux didn't let Wubwob open the headset's control channel (errno $errno)")
        }
        return HidrawDevice(fd)
    }

    private const val O_RDWR = 2
    private const val O_CLOEXEC = 0x80000
    private const val EACCES = 13
    private const val EINTR = 4
    private const val POLLIN = 1
    private const val POLL_BAD = 0x8 or 0x10 or 0x20 // POLLERR, POLLHUP, POLLNVAL
    private const val MAX_REPORT = 64

    private class HidrawDevice(private val fd: Int) : HidDevice {
        @Volatile private var open = true
        private val lock = Any()

        // Reads and writes share the descriptor; close waits for both, so a write never lands on a closed (and reused) fd.
        private val fdUse = java.util.concurrent.locks.ReentrantReadWriteLock()

        // struct pollfd { int fd; short events; short revents; }
        private val pollfd = Memory(8)
        private val buf = Memory(MAX_REPORT.toLong())

        override fun read(timeoutMs: Int): ByteArray? = fdUse.readLock().withLock { readLocked(timeoutMs) }

        private fun readLocked(timeoutMs: Int): ByteArray? {
            synchronized(lock) {
                if (!open) throw IOException("the USB headset is closed")
                pollfd.setInt(0, fd)
                pollfd.setShort(4, POLLIN.toShort())
                pollfd.setShort(6, 0)
                val n = LibC.INSTANCE.poll(pollfd, 1, timeoutMs)
                if (n < 0) {
                    val errno = Native.getLastError()
                    if (errno == EINTR) return null
                    throw IOException("waiting for the headset failed (errno $errno)")
                }
                if (n == 0) return null
                val revents = pollfd.getShort(6).toInt()
                if (revents and POLL_BAD != 0) throw IOException("the USB headset is gone")
                val got = LibC.INSTANCE.read(fd, buf, MAX_REPORT.toLong())
                if (got < 0) throw IOException("reading the headset failed (errno ${Native.getLastError()})")
                return if (got == 0L) null else buf.getByteArray(0, got.toInt())
            }
        }

        override fun write(report: ByteArray) = fdUse.readLock().withLock { writeLocked(report) }

        private fun writeLocked(report: ByteArray) {
            if (!open) throw IOException("the USB headset is closed")
            val mem = Memory(report.size.toLong()).apply { write(0, report, 0, report.size) }
            val n = LibC.INSTANCE.write(fd, mem, report.size.toLong())
            if (n != report.size.toLong()) throw IOException("the headset did not take the whole report")
        }

        override fun close() {
            open = false // a read in poll() returns within its timeout and sees this
            fdUse.writeLock().withLock {
                synchronized(lock) {
                    if (fdClosed) return
                    fdClosed = true
                    LibC.INSTANCE.close(fd)
                }
            }
        }

        private var fdClosed = false
    }

    @Suppress("FunctionName")
    private interface LibC : Library {
        fun open(path: String, flags: Int): Int
        fun poll(fds: Pointer, nfds: Long, timeout: Int): Int
        fun read(fd: Int, buf: Pointer, count: Long): Long
        fun write(fd: Int, buf: Pointer, count: Long): Long
        fun close(fd: Int): Int

        companion object {
            val INSTANCE: LibC = Native.load("c", LibC::class.java)
        }
    }
}
