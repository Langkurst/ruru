package io.github.langkurst.ruru.platform.windows

import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.WString

/** Windows settings Ruru follows. */
object WinSystem {
    private const val SPI_GETCLIENTAREAANIMATION = 0x1042

    /** False when "Show animations in Windows" is off (Settings, Accessibility, Visual effects). */
    fun animationsEnabled(): Boolean = runCatching {
        val out = Memory(4).apply { setInt(0, 1) }
        if (User32.INSTANCE.SystemParametersInfoW(SPI_GETCLIENTAREAANIMATION, 0, out, 0)) out.getInt(0) != 0 else true
    }.getOrDefault(true)

    /** The person's own time format ("HH:mm", "h:mm tt") and am/pm words, from Settings, Time and language, Region. */
    class ClockFormat(val pattern: String, val am: String, val pm: String)

    private const val LOCALE_S1159 = 0x28
    private const val LOCALE_S2359 = 0x29
    private const val LOCALE_SSHORTTIME = 0x79

    /** The user's short time format, or null when Windows won't say. Reads the setting only; nothing is changed. */
    fun clockFormat(): ClockFormat? = runCatching {
        fun info(type: Int): String? {
            val buf = CharArray(80)
            val n = Kernel32Locale.INSTANCE.GetLocaleInfoEx(null, type, buf, buf.size)
            return if (n > 1) String(buf, 0, n - 1) else null
        }
        val pattern = info(LOCALE_SSHORTTIME) ?: return@runCatching null
        ClockFormat(pattern, info(LOCALE_S1159) ?: "AM", info(LOCALE_S2359) ?: "PM")
    }.getOrNull()

    /** The code page console programs such as reg.exe write in (850, 437, 866...), or null when Windows won't say. */
    fun oemCodePage(): Int? = runCatching { Kernel32Locale.INSTANCE.GetOEMCP().takeIf { it > 0 } }.getOrNull()

    @Suppress("FunctionName")
    private interface Kernel32Locale : Library {
        fun GetOEMCP(): Int

        /** [name] null means the user's own locale (LOCALE_NAME_USER_DEFAULT). */
        fun GetLocaleInfoEx(name: WString?, type: Int, out: CharArray, size: Int): Int

        companion object {
            val INSTANCE: Kernel32Locale = Native.load("kernel32", Kernel32Locale::class.java)
        }
    }

    @Suppress("FunctionName")
    private interface User32 : Library {
        fun SystemParametersInfoW(action: Int, param: Int, out: Pointer, winIni: Int): Boolean

        companion object {
            val INSTANCE: User32 = Native.load("user32", User32::class.java)
        }
    }
}
