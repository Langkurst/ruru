package io.github.langkurst.ruru.platform.windows

import com.sun.jna.Function
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.WString
import com.sun.jna.ptr.PointerByReference
import com.sun.jna.win32.StdCallLibrary
import io.github.langkurst.ruru.platform.windows.WinTaskbarButtons.Guid

/**
 * Speaks a sentence with the voice the person picked in Windows (SAPI's ISpVoice, called through JNA). It goes straight to one
 * playback output when that is given, so it is heard in the headphones even while Windows plays other sound somewhere else.
 */
object WinVoice {
    /** English (United States), for [speak]. */
    const val ENGLISH = 0x409

    /** Whether Windows [said] the words, and whether it took the output it was given ([atEndpoint]); if not, they went to its default output. */
    class Result(val said: Boolean, val atEndpoint: Boolean)

    /**
     * Says [text] and returns when it has been said. Blocks, so call it on a thread of its own.
     * [endpoint] is the output's id under MMDevices\Audio\Render ("{guid}"); null, or one the voice can't use, means Windows' default
     * output. [language] asks for an installed voice of that language; null keeps the person's own voice.
     */
    fun speak(text: String, endpoint: String? = null, language: Int? = null): Result = runCatching {
        val ready = ole32.CoInitializeEx(null, COINIT_MULTITHREADED)
        try {
            val voice = create(CLSID_VOICE, IID_VOICE) ?: return FAILED
            try {
                val taken = endpoint != null && sendTo(voice, endpoint)
                Result(said = voice.call(SPEAK, WString(xml(text, language)), SPF_IS_XML, Pointer.NULL) >= 0, atEndpoint = taken)
            } finally {
                voice.call(RELEASE)
            }
        } finally {
            if (ready >= 0) ole32.CoUninitialize()
        }
    }.getOrDefault(FAILED)

    /** Points [voice] at [endpoint]; false when Windows doesn't know it or refuses it. */
    private fun sendTo(voice: Pointer, endpoint: String): Boolean {
        val token = create(CLSID_TOKEN, IID_TOKEN) ?: return false
        return try {
            token.call(SET_ID, Pointer.NULL, WString(outputToken(endpoint)), 0) >= 0 && voice.call(SET_OUTPUT, token, 1) >= 0
        } finally {
            token.call(RELEASE)
        }
    }

    /** What SAPI calls the playback output [endpoint]. */
    internal fun outputToken(endpoint: String) =
        "HKEY_LOCAL_MACHINE\\SOFTWARE\\Microsoft\\Speech\\AudioOutput\\TokenEnums\\MMAudioOut\\{0.0.0.00000000}.$endpoint"

    /** [text] as SAPI's own markup, with everything in it kept as plain words. */
    internal fun xml(text: String, language: Int?): String {
        val plain = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        return if (language == null) plain else "<lang langid=\"${language.toString(16)}\">$plain</lang>"
    }

    private fun create(clsid: String, iid: String): Pointer? {
        val out = PointerByReference()
        return if (ole32.CoCreateInstance(Guid(clsid), null, CLSCTX_ALL, Guid(iid), out) == 0) out.value else null
    }

    private fun Pointer.call(index: Int, vararg args: Any?): Int =
        Function.getFunction(getPointer(0).getPointer(index.toLong() * Native.POINTER_SIZE), Function.ALT_CONVENTION).invokeInt(arrayOf(this, *args))

    private interface Ole32 : StdCallLibrary {
        fun CoInitializeEx(reserved: Pointer?, model: Int): Int
        fun CoUninitialize()
        fun CoCreateInstance(clsid: Guid, outer: Pointer?, context: Int, iid: Guid, out: PointerByReference): Int
    }

    private val ole32: Ole32 by lazy { Native.load("ole32", Ole32::class.java) }

    private val FAILED = Result(said = false, atEndpoint = false)
    private const val COINIT_MULTITHREADED = 0x0
    private const val CLSCTX_ALL = 0x17
    private const val CLSID_VOICE = "96749377-3391-11D2-9EE3-00C04F797396"
    private const val IID_VOICE = "6C44DF74-72B9-4992-A1EC-EF996E0422D4"
    private const val CLSID_TOKEN = "EF411752-3736-4CB4-9C8C-8EF4CCB58EFE"
    private const val IID_TOKEN = "14056589-E16C-11D2-BB90-00C04F8EE6C0"

    // Places in the objects' function tables (sapi.h). IUnknown is 0 to 2, ISpNotifySource 3 to 9, ISpEventSource 10 to 12, then ISpVoice.
    private const val RELEASE = 2
    private const val SET_OUTPUT = 13
    private const val SPEAK = 20

    // ISpDataKey is 3 to 14, then ISpObjectToken.
    private const val SET_ID = 15
    private const val SPF_IS_XML = 0x8
}
