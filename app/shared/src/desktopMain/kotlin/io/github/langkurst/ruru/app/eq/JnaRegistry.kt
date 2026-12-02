package io.github.langkurst.ruru.app.eq

import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.WString
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.PointerByReference

/**
 * Reads the playback outputs from HKLM\SOFTWARE\Microsoft\Windows\CurrentVersion\MMDevices\Audio\Render with Windows' own
 * registry calls. Read only: the only calls are open (read access), enumerate, query and close. No child process, so no
 * window and no waiting on a program; it takes a few hundredths of a second.
 */
internal object JnaRegistry {
    interface Advapi32 : Library {
        fun RegOpenKeyExW(key: Pointer, subKey: WString, options: Int, sam: Int, result: PointerByReference): Int
        fun RegCloseKey(key: Pointer): Int
        fun RegEnumKeyExW(key: Pointer, index: Int, name: CharArray, nameLen: IntByReference, reserved: Pointer?, cls: Pointer?, classLen: Pointer?, lastWrite: Pointer?): Int
        fun RegEnumValueW(key: Pointer, index: Int, name: CharArray, nameLen: IntByReference, reserved: Pointer?, type: IntByReference, data: ByteArray, dataLen: IntByReference): Int
        fun RegQueryValueExW(key: Pointer, name: WString, reserved: Pointer?, type: IntByReference, data: ByteArray, dataLen: IntByReference): Int
    }

    private const val KEY_READ = 0x20019
    private const val KEY_WOW64_64KEY = 0x100
    private const val NO_MORE_ITEMS = 259
    private const val REG_SZ = 1
    private const val REG_EXPAND_SZ = 2
    private const val REG_MULTI_SZ = 7
    private const val MAX_DEPTH = 4
    private val hklm: Pointer = Pointer.createConstant(-2147483646L) // 0xFFFFFFFF80000002

    private val api: Advapi32 by lazy { Native.load("advapi32", Advapi32::class.java) }

    private fun open(parent: Pointer, path: String): Pointer? {
        val out = PointerByReference()
        return if (api.RegOpenKeyExW(parent, WString(path), 0, KEY_READ or KEY_WOW64_64KEY, out) == 0) out.value else null
    }

    private inline fun <T> withKey(parent: Pointer, path: String, block: (Pointer) -> T): T? {
        val key = open(parent, path) ?: return null
        try {
            return block(key)
        } finally {
            api.RegCloseKey(key)
        }
    }

    private fun subkeys(key: Pointer): List<String> {
        val names = ArrayList<String>()
        var i = 0
        while (true) {
            val buf = CharArray(256)
            val len = IntByReference(buf.size)
            val rc = api.RegEnumKeyExW(key, i, buf, len, null, null, null, null)
            if (rc == NO_MORE_ITEMS) break
            if (rc == 0) names += String(buf, 0, len.value)
            i++
            if (i > 10_000) break
        }
        return names
    }

    private fun text(data: ByteArray, size: Int) = String(data, 0, size.coerceAtMost(data.size), Charsets.UTF_16LE).trimEnd('\u0000')

    private fun stringValue(key: Pointer, name: String): String? {
        val data = ByteArray(2048)
        val len = IntByReference(data.size)
        val type = IntByReference()
        if (api.RegQueryValueExW(key, WString(name), null, type, data, len) != 0) return null
        return if (type.value == REG_SZ || type.value == REG_EXPAND_SZ) text(data, len.value).ifEmpty { null } else null
    }

    private fun dword(key: Pointer, name: String): Long? {
        val data = ByteArray(4)
        val len = IntByReference(4)
        val type = IntByReference()
        if (api.RegQueryValueExW(key, WString(name), null, type, data, len) != 0 || len.value != 4) return null
        return (data[0].toLong() and 0xFF) or ((data[1].toLong() and 0xFF) shl 8) or ((data[2].toLong() and 0xFF) shl 16) or ((data[3].toLong() and 0xFF) shl 24)
    }

    /** Whether APO's id is the data of any text value in this key or the keys below it (as `reg query /s` would show it). */
    private fun hasApoId(key: Pointer, depth: Int): Boolean {
        var i = 0
        while (true) {
            val name = CharArray(512)
            val nameLen = IntByReference(name.size)
            val type = IntByReference()
            val data = ByteArray(4096)
            val dataLen = IntByReference(data.size)
            val rc = api.RegEnumValueW(key, i, name, nameLen, null, type, data, dataLen)
            if (rc == NO_MORE_ITEMS) break
            if (rc == 0 && (type.value == REG_SZ || type.value == REG_EXPAND_SZ || type.value == REG_MULTI_SZ) &&
                text(data, dataLen.value).contains(RenderOutputs.APO_CLSID, ignoreCase = true)
            ) return true
            i++
            if (i > 10_000) break
        }
        if (depth >= MAX_DEPTH) return false
        for (sub in subkeys(key)) {
            if (withKey(key, sub) { hasApoId(it, depth + 1) } == true) return true
        }
        return false
    }

    fun readOutputs(): List<RenderOutput>? = withKey(hklm, "SOFTWARE\\Microsoft\\Windows\\CurrentVersion\\MMDevices\\Audio\\Render") { root ->
        subkeys(root).mapNotNull { id ->
            withKey(root, id) { device ->
                val state = dword(device, "DeviceState") ?: 0L
                val names = withKey(device, "Properties") { props ->
                    stringValue(props, "{a45c254e-df1c-4efd-8020-67d146a850e0},2") to stringValue(props, "{b3f8fa53-0004-438e-9003-51a46e139bfc},6")
                }
                val apo = withKey(device, "FxProperties") { hasApoId(it, 0) } ?: false
                RenderOutput(id, state == 1L, names?.first, names?.second, apo)
            }
        }
    }
}
