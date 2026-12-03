package io.github.langkurst.ruru.app.eq

import com.sun.jna.LastErrorException
import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.Structure
import com.sun.jna.WString
import java.nio.file.Path

/** What happened when the installer was asked to start. */
sealed interface LaunchOutcome {
    /** The person accepted the Windows prompt and the installer is running; [waitForExit] returns when it has ended. */
    class Started(val waitForExit: () -> Unit) : LaunchOutcome

    /** The person chose No on the Windows prompt. */
    data object Declined : LaunchOutcome

    /** Windows would not start it; [code] is the Windows error number (see the connection report). */
    data class Error(val code: Int) : LaunchOutcome
}

/** Starts the downloaded installer. Behind an interface so tests never run one. */
fun interface InstallerLauncher {
    fun launch(file: Path): LaunchOutcome
}

/** The answer to one ShellExecuteEx call. [process] is the handle of the started process, 0 when there is none. */
class ShellResult(val started: Boolean, val errorCode: Int, val process: Long = 0)

/** The two Windows calls the launcher needs, so a test can stand in for them. */
interface ShellApi {
    /**
     * ShellExecuteEx with [verb] on [file], started in [directory]; with [showErrors] false Windows shows no error box
     * of its own.
     */
    fun execute(verb: String, file: String, directory: String?, showErrors: Boolean): ShellResult

    /** Wait for the process [handle] to end, then let go of it. */
    fun waitForExit(handle: Long)
}

/**
 * Starts the installer with the "runas" verb, which is what makes Windows show its administrator prompt (User Account
 * Control). Equalizer APO's installer needs it; the plain "open" that java.awt.Desktop uses gave no prompt at all on a
 * real PC. Saying No to the prompt is Windows error 1223 and comes back as [LaunchOutcome.Declined].
 */
class RunAsLauncher(
    private val shell: ShellApi = JnaShell,
    private val showErrors: Boolean = true,
) : InstallerLauncher {
    override fun launch(file: Path): LaunchOutcome {
        val result = try {
            // Started in its own folder, like a Start menu shortcut does: Equalizer APO's Device Selector finds its Qt
            // files from there, and runas would otherwise start it in System32.
            val absolute = file.toAbsolutePath()
            shell.execute(VERB, absolute.toString(), absolute.parent?.toString(), showErrors)
        } catch (e: Throwable) {
            // No Windows library at all (UnsatisfiedLinkError, a security program): report it like any other error.
            return LaunchOutcome.Error(UNKNOWN)
        }
        return when {
            result.started -> LaunchOutcome.Started { if (result.process != 0L) shell.waitForExit(result.process) }
            result.errorCode == ERROR_CANCELLED -> LaunchOutcome.Declined
            else -> LaunchOutcome.Error(result.errorCode)
        }
    }

    companion object {
        const val VERB = "runas"
        const val ERROR_CANCELLED = 1223
        const val UNKNOWN = -1
    }
}

/** ShellExecuteExW and WaitForSingleObject through JNA, with the structure declared here (jna-platform is not shipped). */
internal object JnaShell : ShellApi {
    private const val SEE_MASK_NOCLOSEPROCESS = 0x00000040
    private const val SEE_MASK_FLAG_NO_UI = 0x00000400
    private const val SEE_MASK_NO_CONSOLE = 0x00008000
    private const val SW_HIDE = 0
    private const val SW_SHOWNORMAL = 1
    private const val INFINITE = -1

    @Structure.FieldOrder(
        "cbSize", "fMask", "hwnd", "lpVerb", "lpFile", "lpParameters", "lpDirectory", "nShow", "hInstApp",
        "lpIDList", "lpClass", "hKeyClass", "dwHotKey", "hIconOrMonitor", "hProcess",
    )
    class ShellExecuteInfo : Structure() {
        @JvmField var cbSize: Int = 0
        @JvmField var fMask: Int = 0
        @JvmField var hwnd: Pointer? = null
        @JvmField var lpVerb: WString? = null
        @JvmField var lpFile: WString? = null
        @JvmField var lpParameters: WString? = null
        @JvmField var lpDirectory: WString? = null
        @JvmField var nShow: Int = 0
        @JvmField var hInstApp: Pointer? = null
        @JvmField var lpIDList: Pointer? = null
        @JvmField var lpClass: WString? = null
        @JvmField var hKeyClass: Pointer? = null
        @JvmField var dwHotKey: Int = 0
        @JvmField var hIconOrMonitor: Pointer? = null
        @JvmField var hProcess: Pointer? = null
    }

    interface Shell32 : Library {
        @Throws(LastErrorException::class)
        fun ShellExecuteExW(info: ShellExecuteInfo): Boolean
    }

    interface Kernel32 : Library {
        fun WaitForSingleObject(handle: Pointer, milliseconds: Int): Int
        fun CloseHandle(handle: Pointer): Boolean
    }

    private val shell32: Shell32 by lazy { Native.load("shell32", Shell32::class.java) }
    private val kernel32: Kernel32 by lazy { Native.load("kernel32", Kernel32::class.java) }

    override fun execute(verb: String, file: String, directory: String?, showErrors: Boolean): ShellResult {
        val info = ShellExecuteInfo()
        info.cbSize = info.size()
        info.fMask = SEE_MASK_NOCLOSEPROCESS or (if (showErrors) 0 else SEE_MASK_FLAG_NO_UI)
        info.lpVerb = WString(verb)
        info.lpFile = WString(file)
        if (directory != null) info.lpDirectory = WString(directory)
        info.nShow = SW_SHOWNORMAL
        return try {
            if (shell32.ShellExecuteExW(info)) ShellResult(true, 0, info.hProcess?.let { Pointer.nativeValue(it) } ?: 0L)
            else ShellResult(false, 0)
        } catch (e: LastErrorException) {
            // JNA reports a non-zero last error even for a call that worked; the process handle says which it was.
            info.read()
            val process = info.hProcess
            if (process != null) ShellResult(true, 0, Pointer.nativeValue(process)) else ShellResult(false, e.errorCode)
        }
    }

    /**
     * Starts [file] with [parameters] and lets go of it: no process handle is kept (no NOCLOSEPROCESS), no error box is
     * shown, and the new process is made by Windows' shell from [directory], not by Java, so it holds none of Ruru's
     * pipes or handles and nothing ties it to Ruru's own process. Returns 0 when it started, else the Windows error.
     */
    fun openDetached(file: String, parameters: String, directory: String?, hidden: Boolean): Int {
        val info = ShellExecuteInfo()
        info.cbSize = info.size()
        info.fMask = SEE_MASK_FLAG_NO_UI or SEE_MASK_NO_CONSOLE
        info.lpVerb = WString("open")
        info.lpFile = WString(file)
        if (parameters.isNotEmpty()) info.lpParameters = WString(parameters)
        if (directory != null) info.lpDirectory = WString(directory)
        info.nShow = if (hidden) SW_HIDE else SW_SHOWNORMAL
        return try {
            if (shell32.ShellExecuteExW(info)) 0 else 1
        } catch (e: LastErrorException) {
            // JNA reports a non-zero last error even for a call that worked; the instance handle says which it was
            // (above 32 is success for ShellExecute).
            info.read()
            val h = info.hInstApp?.let { Pointer.nativeValue(it) } ?: 0L
            if (h > 32) 0 else e.errorCode.takeIf { it != 0 } ?: 1
        }
    }

    override fun waitForExit(handle: Long) {
        val process = Pointer(handle)
        try {
            kernel32.WaitForSingleObject(process, INFINITE)
        } finally {
            kernel32.CloseHandle(process)
        }
    }
}
