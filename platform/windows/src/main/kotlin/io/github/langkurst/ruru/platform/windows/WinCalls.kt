package io.github.langkurst.ruru.platform.windows

import com.sun.jna.Function
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.PointerByReference
import com.sun.jna.win32.StdCallLibrary
import io.github.langkurst.ruru.platform.windows.WinTaskbarButtons.Guid

/**
 * Whether the person is on a call: a program people make calls with is using a microphone. Windows keeps a list of who is using each
 * microphone for its volume mixer (Core Audio's sessions, read through JNA). This only reads that list. It opens no microphone and hears
 * nothing.
 */
object WinCalls {
    /** The calling programs using a microphone now: none means no call is on, and null that Windows doesn't answer. Takes a few milliseconds; call it off the UI thread. */
    fun callers(): List<String>? = microphoneUsers()?.filter(::isCallProgram)

    /** The file names of the programs using a microphone now, or null when Windows doesn't answer. */
    fun microphoneUsers(): Set<String>? = runCatching {
        val ready = ole32.CoInitializeEx(null, COINIT_MULTITHREADED)
        try {
            val programs = mutableSetOf<String>()
            val devices = create() ?: return null
            devices.use {
                val microphones = out { devices.call(ENUM_ENDPOINTS, CAPTURE, ACTIVE_DEVICES, it) } ?: return null
                microphones.use {
                    for (i in 0 until count(microphones)) out { microphones.call(ITEM, i, it) }?.use { users(it, programs) }
                }
            }
            programs
        } finally {
            if (ready >= 0) ole32.CoUninitialize()
        }
    }.getOrNull()

    /** Adds the programs using [microphone] to [programs]. */
    private fun users(microphone: Pointer, programs: MutableSet<String>) {
        out { microphone.call(ACTIVATE, Guid(IID_SESSION_MANAGER), CLSCTX_ALL, Pointer.NULL, it) }?.use { manager ->
            out { manager.call(SESSION_ENUMERATOR, it) }?.use { sessions ->
                for (i in 0 until count(sessions)) out { sessions.call(ITEM, i, it) }?.use { session ->
                    val state = IntByReference()
                    if (session.call(GET_STATE, state) >= 0 && state.value == SESSION_ACTIVE) {
                        out { session.call(QUERY_INTERFACE, Guid(IID_SESSION_CONTROL), it) }?.use { control ->
                            val pid = IntByReference()
                            if (control.call(GET_PROCESS_ID, pid) >= 0 && pid.value != 0) program(pid.value)?.let(programs::add)
                        }
                    }
                }
            }
        }
    }

    private fun program(pid: Int): String? =
        ProcessHandle.of(Integer.toUnsignedLong(pid)).flatMap { it.info().command() }.orElse(null)?.substringAfterLast('\\')

    /** Whether people make calls with the program called [file]. Anything else that records (a game, a dictation tool, OBS) is not a call. */
    fun isCallProgram(file: String): Boolean {
        val name = file.lowercase().removeSuffix(".exe")
        return name in CALL_PROGRAMS || name in BROWSERS
    }

    /** What people call the program in [file], or null when it isn't a calling program or its file doesn't say whose it is. */
    fun callName(file: String): String? = file.lowercase().removeSuffix(".exe").let { CALL_PROGRAMS[it] ?: BROWSERS[it] }

    // Newer calling programs are partly web pages in Windows' own web view (msedgewebview2), so that counts as well. Whose page it is isn't known.
    private val CALL_PROGRAMS = mapOf(
        "ms-teams" to "Teams", "teams" to "Teams", "msedgewebview2" to null, "zoom" to "Zoom", "discord" to "Discord", "discordptb" to "Discord", "discordcanary" to "Discord",
        "vesktop" to "Discord", "slack" to "Slack", "skype" to "Skype", "webex" to "Webex", "ciscocollabhost" to "Webex", "webexmta" to "Webex", "atmgr" to "Webex",
        "whatsapp" to "WhatsApp", "whatsapp.root" to "WhatsApp", "telegram" to "Telegram", "signal" to "Signal", "viber" to "Viber", "facetime" to "FaceTime", "messenger" to "Messenger",
        "phoneexperiencehost" to "Phone Link", "ringcentral" to "RingCentral", "g2mcomm" to "GoTo Meeting", "gotomeeting" to "GoTo Meeting", "element" to "Element",
    )

    /** Google Meet and the web versions of the rest. A page that records something else counts too: a browser doesn't say which page it is. */
    private val BROWSERS = mapOf(
        "chrome" to "Chrome", "msedge" to "Edge", "firefox" to "Firefox", "brave" to "Brave", "opera" to "Opera", "opera_gx" to "Opera GX", "vivaldi" to "Vivaldi", "arc" to "Arc",
        "zen" to "Zen", "librewolf" to "LibreWolf", "chromium" to "Chromium",
    )

    private fun create(): Pointer? = out { ole32.CoCreateInstance(Guid(CLSID_ENUMERATOR), null, CLSCTX_ALL, Guid(IID_ENUMERATOR), it) }

    private fun count(list: Pointer): Int = IntByReference().let { if (list.call(GET_COUNT, it) >= 0) it.value else 0 }

    /** The object a call hands back, or null when the call failed. */
    private inline fun out(call: (PointerByReference) -> Int): Pointer? = PointerByReference().let { if (call(it) >= 0) it.value else null }

    private inline fun <T> Pointer.use(block: (Pointer) -> T): T = try { block(this) } finally { call(RELEASE) }

    private fun Pointer.call(index: Int, vararg args: Any?): Int =
        Function.getFunction(getPointer(0).getPointer(index.toLong() * Native.POINTER_SIZE), Function.ALT_CONVENTION).invokeInt(arrayOf(this, *args))

    private interface Ole32 : StdCallLibrary {
        fun CoInitializeEx(reserved: Pointer?, model: Int): Int
        fun CoUninitialize()
        fun CoCreateInstance(clsid: Guid, outer: Pointer?, context: Int, iid: Guid, out: PointerByReference): Int
    }

    private val ole32: Ole32 by lazy { Native.load("ole32", Ole32::class.java) }

    private const val COINIT_MULTITHREADED = 0x0
    private const val CLSCTX_ALL = 0x17
    private const val CLSID_ENUMERATOR = "BCDE0395-E52F-467C-8E3D-C4579291692E"
    private const val IID_ENUMERATOR = "A95664D2-9614-4F35-A746-DE8DB63617E6"
    private const val IID_SESSION_MANAGER = "77AA99A0-1BD6-484F-8BC7-2C654C9A9B6F" // IAudioSessionManager2
    private const val IID_SESSION_CONTROL = "BFB7FF88-7239-4FC9-8FA2-07C950BE9C6D" // IAudioSessionControl2
    private const val CAPTURE = 1 // eCapture
    private const val ACTIVE_DEVICES = 1 // DEVICE_STATE_ACTIVE
    private const val SESSION_ACTIVE = 1 // AudioSessionStateActive

    // Places in the objects' function tables (mmdeviceapi.h, audiopolicy.h). IUnknown is 0 to 2.
    private const val QUERY_INTERFACE = 0
    private const val RELEASE = 2
    private const val ENUM_ENDPOINTS = 3 // IMMDeviceEnumerator
    private const val GET_COUNT = 3 // IMMDeviceCollection and IAudioSessionEnumerator
    private const val ITEM = 4 // the same two
    private const val ACTIVATE = 3 // IMMDevice
    private const val SESSION_ENUMERATOR = 5 // IAudioSessionManager2, after the two of IAudioSessionManager
    private const val GET_STATE = 3 // IAudioSessionControl
    private const val GET_PROCESS_ID = 14 // IAudioSessionControl2, after the nine of IAudioSessionControl and two of its own
}
