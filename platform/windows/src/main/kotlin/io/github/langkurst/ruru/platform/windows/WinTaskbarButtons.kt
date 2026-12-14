package io.github.langkurst.ruru.platform.windows

import com.sun.jna.Callback
import com.sun.jna.Function
import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.Structure
import com.sun.jna.WString
import com.sun.jna.ptr.PointerByReference
import com.sun.jna.win32.StdCallLibrary
import java.awt.BasicStroke
import java.awt.Color
import java.awt.RenderingHints
import java.awt.Window
import java.awt.geom.Path2D
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO

/**
 * Previous, play or pause, and next on the thumbnail that Windows shows when the pointer rests on Ruru's taskbar button.
 *
 * The buttons are the shell's own (ITaskbarList3, called through JNA). Windows draws and lays them out; this class gives them three icons
 * and a tip each, and hears a press as a WM_COMMAND sent to the window. Everything native runs on the window's own thread, from its message
 * handler: [setPlaying] and the first set-up only post a message to it. Every native call is guarded, and if anything fails the buttons
 * are simply not there. The window's earlier handler (the title bar's, if it is on) is always called for anything not handled here.
 */
class WinTaskbarButtons private constructor(
    private val hwnd: Long,
    private val tips: Tips,
    private val onPress: (Button) -> Unit,
) {
    enum class Button { PREVIOUS, PLAY_PAUSE, NEXT }

    /** The tooltips, in the person's language. */
    class Tips(val previous: String, val play: String, val pause: String, val next: String)

    @Volatile
    private var playing = false
    private var previous = 0L
    private var list: Pointer? = null
    private var added = false
    private val icons = HashMap<String, Long>()
    private val createdMessage = u32.RegisterWindowMessageW(WString("TaskbarButtonCreated"))

    private val proc = object : WndProc {
        override fun callback(hwnd: Long, msg: Int, wParam: Long, lParam: Long): Long {
            try {
                when {
                    msg == createdMessage || msg == WM_SET_UP -> setUp()
                    msg == WM_REFRESH -> refresh()
                    msg == WM_COMMAND && ((wParam shr 16) and 0xFFFF).toInt() == THBN_CLICKED -> {
                        Button.entries.getOrNull((wParam and 0xFFFF).toInt() - ID_BASE)?.let(onPress)
                        return 0L
                    }
                }
            } catch (t: Throwable) {
                // A native failure must never reach the window's message loop.
                System.err.println("Ruru: taskbar buttons: $t")
            }
            return u32.CallWindowProcW(previous, hwnd, msg, wParam, lParam)
        }
    }

    private fun install(): Boolean {
        previous = u32.SetWindowLongPtrW(hwnd, GWLP_WNDPROC, proc)
        if (previous == 0L) return false
        keep.add(this) // the native window calls proc until it is destroyed, so it must not be collected
        u32.PostMessageW(hwnd, WM_SET_UP, 0L, 0L)
        return true
    }

    /** Tells the buttons whether a song is playing, so the middle one shows pause or play. Safe from any thread. */
    fun setPlaying(now: Boolean) {
        if (playing == now) return
        playing = now
        u32.PostMessageW(hwnd, WM_REFRESH, 0L, 0L)
    }

    /** Gives the icons back. The handler stays on the window (it only passes messages on) until the window itself is destroyed. */
    fun detach() {
        runCatching {
            icons.values.forEach { u32.DestroyIcon(it) }
            icons.clear()
            added = false
        }
    }

    private fun setUp() {
        if (list == null) {
            ole32.CoInitializeEx(null, COINIT_APARTMENTTHREADED)
            val out = PointerByReference()
            val hr = ole32.CoCreateInstance(Guid(CLSID_TASKBAR_LIST), null, CLSCTX_INPROC_SERVER, Guid(IID_TASKBAR_LIST3), out)
            if (hr != 0) { System.err.println("Ruru: taskbar buttons: CoCreateInstance 0x${Integer.toHexString(hr)}"); return }
            list = out.value
            if (call(HR_INIT) != 0) { list = null; return }
        }
        // The shell forgets the buttons when its taskbar restarts; it then sends the created message again, so add them each time.
        added = false
        val buttons = Structure.newInstance(ThumbButton::class.java).toArray(3) as Array<*>
        fill(buttons)
        val added1 = call(ADD_BUTTONS, Pointer(hwnd), 3, (buttons[0] as Structure).pointer)
        if (added1 == 0) added = true else System.err.println("Ruru: taskbar buttons: add 0x${Integer.toHexString(added1)}")
    }

    private fun refresh() {
        if (!added) return
        val buttons = Structure.newInstance(ThumbButton::class.java).toArray(3) as Array<*>
        fill(buttons)
        // Only the middle button changes; the other two are sent too, which is harmless and keeps the array one block.
        call(UPDATE_BUTTONS, Pointer(hwnd), 3, (buttons[0] as Structure).pointer)
    }

    private fun fill(buttons: Array<*>) {
        val spec = listOf(
            Triple("prev", tips.previous, 0),
            Triple(if (playing) "pause" else "play", if (playing) tips.pause else tips.play, 1),
            Triple("next", tips.next, 2),
        )
        spec.forEachIndexed { i, (icon, tip, n) ->
            val b = buttons[i] as Structure as ThumbButton
            b.dwMask = THB_ICON or THB_TOOLTIP or THB_FLAGS
            b.iId = ID_BASE + n
            b.hIcon = icons.getOrPut(icon) { makeIcon(icon) }
            tip.take(259).forEachIndexed { k, ch -> b.szTip[k] = ch }
            b.dwFlags = 0
            b.write()
        }
    }

    private fun call(index: Int, vararg args: Any): Int {
        val self = list ?: return -1
        val fn = Function.getFunction(self.getPointer(0).getPointer(index.toLong() * Native.POINTER_SIZE), Function.ALT_CONVENTION)
        return fn.invokeInt(arrayOf<Any>(self, *args))
    }

    // ---- native shapes ----

    @Structure.FieldOrder("data1", "data2", "data3", "data4")
    class Guid() : Structure() {
        @JvmField var data1 = 0
        @JvmField var data2: Short = 0
        @JvmField var data3: Short = 0
        @JvmField var data4 = ByteArray(8)

        constructor(text: String) : this() {
            val p = text.split('-')
            data1 = p[0].toLong(16).toInt()
            data2 = p[1].toInt(16).toShort()
            data3 = p[2].toInt(16).toShort()
            val tail = p[3] + p[4]
            for (i in 0 until 8) data4[i] = tail.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }

    @Structure.FieldOrder("dwMask", "iId", "iBitmap", "hIcon", "szTip", "dwFlags")
    class ThumbButton : Structure() {
        @JvmField var dwMask = 0
        @JvmField var iId = 0
        @JvmField var iBitmap = 0
        @JvmField var hIcon = 0L
        @JvmField var szTip = CharArray(260)
        @JvmField var dwFlags = 0
    }

    internal interface WndProc : StdCallLibrary.StdCallCallback {
        fun callback(hwnd: Long, msg: Int, wParam: Long, lParam: Long): Long
    }

    internal interface User32 : Library {
        fun RegisterWindowMessageW(name: WString): Int
        fun SetWindowLongPtrW(hwnd: Long, index: Int, value: Callback): Long
        fun GetWindowLongPtrW(hwnd: Long, index: Int): Long
        fun CallWindowProcW(previous: Long, hwnd: Long, msg: Int, wParam: Long, lParam: Long): Long
        fun PostMessageW(hwnd: Long, msg: Int, wParam: Long, lParam: Long): Boolean
        fun CreateIconFromResourceEx(bits: ByteArray, size: Int, icon: Boolean, version: Int, cx: Int, cy: Int, flags: Int): Long
        fun DestroyIcon(icon: Long): Boolean
    }

    internal interface Ole32 : Library {
        fun CoInitializeEx(reserved: Pointer?, model: Int): Int
        fun CoCreateInstance(clsid: Guid, outer: Pointer?, context: Int, iid: Guid, out: PointerByReference): Int
    }

    companion object {
        private val keep = java.util.Collections.synchronizedList(ArrayList<WinTaskbarButtons>())
        private val u32: User32 by lazy { Native.load("user32", User32::class.java) }
        private val ole32: Ole32 by lazy { Native.load("ole32", Ole32::class.java) }

        private const val GWLP_WNDPROC = -4
        private const val WM_COMMAND = 0x0111
        private const val WM_APP = 0x8000
        private const val WM_SET_UP = WM_APP + 0x51
        private const val WM_REFRESH = WM_APP + 0x52
        private const val THBN_CLICKED = 0x1800
        private const val ID_BASE = 7000
        private const val THB_ICON = 0x2
        private const val THB_TOOLTIP = 0x4
        private const val THB_FLAGS = 0x8
        private const val COINIT_APARTMENTTHREADED = 0x2
        private const val CLSCTX_INPROC_SERVER = 0x1
        private const val CLSID_TASKBAR_LIST = "56FDF344-FD6D-11D0-958A-006097C9A090"
        private const val IID_TASKBAR_LIST3 = "EA1AFB91-9E28-4B86-90E9-9E9F8A5EEFAF"
        private const val HR_INIT = 3
        private const val ADD_BUTTONS = 15
        private const val UPDATE_BUTTONS = 16

        val supported: Boolean
            get() = System.getenv("RURU_NO_TASKBAR_BUTTONS") == null && System.getProperty("os.name").orEmpty().startsWith("Windows") &&
                System.getProperty("os.arch").orEmpty().let { it == "amd64" || it == "aarch64" } &&
                (System.getProperty("os.version").orEmpty().substringBefore('.').toIntOrNull() ?: 0) >= 10

        /** Adds the buttons to [window]'s taskbar thumbnail; null (and nothing changed) if this is not Windows 10 or later or the window has no handle. */
        fun attach(window: Window, tips: Tips, onPress: (Button) -> Unit): WinTaskbarButtons? {
            if (!supported) return null
            return runCatching {
                val handle = Native.getWindowID(window)
                check(handle != 0L) { "no native window yet" }
                WinTaskbarButtons(handle, tips, onPress).takeIf { it.install() }
            }.getOrNull()
        }

        /** A 32 x 32 white glyph with a thin dark edge, so it reads on the thumbnail's dark or light bar. */
        private fun makeIcon(kind: String): Long {
            val img = BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB)
            val g = img.createGraphics()
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            fun shape(s: java.awt.Shape) {
                g.color = Color(0, 0, 0, 150)
                g.stroke = BasicStroke(2.2f)
                g.draw(s)
                g.color = Color.WHITE
                g.fill(s)
            }
            fun triangle(x: Float, w: Float, right: Boolean) = Path2D.Float().apply {
                if (right) { moveTo(x, 8f); lineTo(x + w, 16f); lineTo(x, 24f) } else { moveTo(x + w, 8f); lineTo(x, 16f); lineTo(x + w, 24f) }
                closePath()
            }
            when (kind) {
                "play" -> shape(triangle(10f, 13f, true))
                "pause" -> { shape(RoundRectangle2D.Float(9f, 8f, 5f, 16f, 1f, 1f)); shape(RoundRectangle2D.Float(18f, 8f, 5f, 16f, 1f, 1f)) }
                "next" -> { shape(triangle(8f, 12f, true)); shape(RoundRectangle2D.Float(21f, 8f, 3.5f, 16f, 1f, 1f)) }
                else -> { shape(triangle(12f, 12f, false)); shape(RoundRectangle2D.Float(7.5f, 8f, 3.5f, 16f, 1f, 1f)) }
            }
            g.dispose()
            val bytes = ByteArrayOutputStream().also { ImageIO.write(img, "png", it) }.toByteArray()
            return u32.CreateIconFromResourceEx(bytes, bytes.size, true, 0x00030000, 32, 32, 0)
        }
    }
}
