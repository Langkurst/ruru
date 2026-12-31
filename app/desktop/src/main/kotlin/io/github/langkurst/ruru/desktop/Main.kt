package io.github.langkurst.ruru.desktop

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import io.github.langkurst.ruru.app.AppModel
import io.github.langkurst.ruru.app.DemoHeadsets
import io.github.langkurst.ruru.media.NowPlayingHub
import io.github.langkurst.ruru.media.NowPlayingSource
import io.github.langkurst.ruru.platform.windows.WindowsNowPlaying
import io.github.langkurst.ruru.app.PairingRequests
import io.github.langkurst.ruru.app.eq.ChildProcess
import io.github.langkurst.ruru.app.night.OsClock
import io.github.langkurst.ruru.app.night.OsClockSource
import io.github.langkurst.ruru.app.settings.SettingsBragiStorage
import io.github.langkurst.ruru.vendors.bragi.BragiSecurity
import io.github.langkurst.ruru.vendors.bragi.PairingPrompt
import io.github.langkurst.ruru.vendors.bragi.BragiTrustFiles
import io.github.langkurst.ruru.link.HidHeadsetMatch
import io.github.langkurst.ruru.vendors.logitech.LogitechVendor
import io.github.langkurst.ruru.app.RURU_VERSION
import io.github.langkurst.ruru.ui.FrameLog
import io.github.langkurst.ruru.app.SingleInstance
import io.github.langkurst.ruru.app.UnsupportedPlatform
import io.github.langkurst.ruru.app.CloseAction
import io.github.langkurst.ruru.app.PrefsRoot
import io.github.langkurst.ruru.app.MusicVisualsPreference
import io.github.langkurst.ruru.app.TrayPreference
import io.github.langkurst.ruru.app.WindowMemory
import io.github.langkurst.ruru.desktop.chrome.CaptionButtonWidth
import io.github.langkurst.ruru.desktop.chrome.ChromeKind
import io.github.langkurst.ruru.desktop.chrome.RuruWindowFrame
import io.github.langkurst.ruru.desktop.chrome.TitleBarHeight
import io.github.langkurst.ruru.desktop.chrome.WindowChromeState
import io.github.langkurst.ruru.app.Updates
import io.github.langkurst.ruru.app.update.DesktopUpdates
import io.github.langkurst.ruru.app.eq.ApoEqBackend
import io.github.langkurst.ruru.app.eq.ApoInstaller
import io.github.langkurst.ruru.app.eq.ApoRelease
import io.github.langkurst.ruru.app.eq.FakeEqBackend
import io.github.langkurst.ruru.app.eq.EqBackend
import io.github.langkurst.ruru.app.eq.LinuxPipeWireEqBackend
import io.github.langkurst.ruru.app.eq.DesktopEqFiles
import io.github.langkurst.ruru.app.eq.ProEqModel
import io.github.langkurst.ruru.app.eq.FileDropState
import io.github.langkurst.ruru.app.eq.createLibraryModel
import io.github.langkurst.ruru.app.eq.OpenedProfiles
import io.github.langkurst.ruru.app.eq.ProfilePrompter
import io.github.langkurst.ruru.app.eq.WindowFileDrop
import io.github.langkurst.ruru.app.settings.SettingsStore
import io.github.langkurst.ruru.app.night.NightRunner
import io.github.langkurst.ruru.app.record.PairRecorder
import io.github.langkurst.ruru.app.record.PairRecords
import io.github.langkurst.ruru.app.settings.BackupModel
import io.github.langkurst.ruru.app.settings.createSettingsStore
import io.github.langkurst.ruru.link.HeadsetPlatform
import io.github.langkurst.ruru.link.LogRing
import io.github.langkurst.ruru.link.Logging
import io.github.langkurst.ruru.platform.macos.MacHeadsetPlatform
import io.github.langkurst.ruru.platform.windows.WinSystem
import io.github.langkurst.ruru.platform.windows.WinTaskbarButtons
import io.github.langkurst.ruru.ui.res.Res
import io.github.langkurst.ruru.ui.res.transport_next
import io.github.langkurst.ruru.ui.res.transport_pause
import io.github.langkurst.ruru.ui.res.transport_play
import io.github.langkurst.ruru.ui.res.transport_previous
import io.github.langkurst.ruru.platform.windows.WinWindowChrome
import io.github.langkurst.ruru.platform.windows.WindowsHeadsetPlatform
import io.github.langkurst.ruru.ui.DarkColors
import io.github.langkurst.ruru.ui.LightColors
import io.github.langkurst.ruru.ui.AppMarkPainter
import io.github.langkurst.ruru.ui.RuruScreen
import io.github.langkurst.ruru.ui.RuruTheme
import io.github.langkurst.ruru.ui.pages.LocalPairRecords
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.launch
import java.awt.Desktop
import java.awt.Dimension
import java.awt.Frame
import java.awt.SystemTray
import java.awt.desktop.AppReopenedListener
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import javax.swing.SwingUtilities
import javax.swing.Timer
import kotlin.math.roundToInt
import io.github.langkurst.ruru.app.QuickExit
import kotlin.system.exitProcess

internal val os: String = System.getProperty("os.name").orEmpty()

/** [text] with this person's home folder and sign-in name taken out, for the log that goes into a bug report. */
private fun scrubbed(text: String): String {
    var out = text
    System.getProperty("user.home")?.takeIf { it.length > 3 }?.let { out = out.replace(it, "~") }
    System.getProperty("user.name")?.takeIf { it.length > 2 }?.let { out = out.replace(it, "user") }
    return out
}

/**
 * Ruru on the desktop. The tray icon is plain AWT, so starting hidden (as "Start with Windows"
 * does) never loads the UI toolkit; the window is created when opened and fully released when
 * closed. The headphone connection lives in [AppModel] the whole time.
 */
@OptIn(ExperimentalCoroutinesApi::class)
fun main(args: Array<String>) {
    StartTiming.mark("main entered")
    // RURU_FRAME_LOG=1: every slider drag logs its frame times (median, p95, max, dropped) to the log ring and to this console.
    if (System.getenv("RURU_FRAME_LOG") == "1" || System.getProperty("ruru.frameLog") == "true") {
        FrameLog.enabled = true
        FrameLog.echo = { println("[frames] $it") }
    }
    // The build's warm-up run only has to draw one frame. It must not read or write any setting, or the
    // window size and "still running" notice it leaves behind would be the owner's first start.
    if ("--warm-up" in args) PrefsRoot.disabled = true
    // The graphics card draws the window (Skiko picks Direct3D, OpenGL or Metal, and falls back to software by itself where
    // none works). Software was the choice while the window hardly moved; with the dial it is the lag: measured on Windows at
    // 2560x1440, 240 Hz, 40 frames a second in software against 240 on Direct3D, for about 130 MB more memory. The build's
    // warm-up run stays in software, as build machines have no graphics card. SKIKO_RENDER_API still overrides this.
    if ("--warm-up" in args && !os.startsWith("Mac") && System.getProperty("skiko.renderApi") == null) {
        System.setProperty("skiko.renderApi", "SOFTWARE_FAST")
    }
    // A crash on any thread goes into the connection report's log (and stderr, as before), so a bug report shows it.
    val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
    Thread.setDefaultUncaughtExceptionHandler { thread, e ->
        runCatching { LogRing.add('E', "Crash", scrubbed("${thread.name}: ${e.javaClass.name}: ${e.message}")) }
        if (previousHandler != null) previousHandler.uncaughtException(thread, e) else e.printStackTrace()
    }
    // Windows says how the person writes the time; the packaged runtime cannot work it out (no locale data).
    if (os.startsWith("Windows")) {
        OsClockSource.read = { WinSystem.clockFormat()?.let { OsClock(it.pattern, it.am, it.pm) } }
        ChildProcess.consoleCharset = WinSystem.oemCodePage()?.let { ChildProcess.charsetOfCodePage(it) }
    }
    if (System.getenv("RURU_DEBUG") == "1") {
        Logging.sink = { _, tag, msg, t -> System.err.println("$tag $msg${t?.let { " (${it.message})" } ?: ""}") }
    }
    // One Ruru per person. Opening it again (the desktop shortcut while it sits in the tray)
    // shows the running copy's window instead of starting a second copy beside it.
    val single = SingleInstance(System.getenv("RURU_INSTANCE_DIR")?.let { java.nio.file.Path.of(it) } ?: SingleInstance.defaultDir())
    val show = AtomicReference<() -> Unit> {}
    // A profile the system opened Ruru with (a .ruru-eq file or a ruru:// link) is the words of the command line that are not switches.
    val opened = args.filterNot { it.startsWith("--") }
    // A later launch hands what it was opened with to this copy, which shows "Add this sound setting?" and brings its window forward.
    val onlyCopy = runCatching { single.claimWithArguments { forwarded -> OpenedProfiles.handle(forwarded); show.get()() } }.getOrDefault(true)
    if (!onlyCopy) {
        if ("--hidden" !in args || opened.isNotEmpty()) runCatching { single.askToShow(opened) }
        exitProcess(0)
    }
    val openedProfile = OpenedProfiles.handle(opened) > 0
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    // Skullcandy pairing: the keys live in an owner-only file in the app-data folder (older ones are moved out of the settings), and a Crusher's request to pair is asked on screen.
    val settings = createSettingsStore()
    BragiSecurity.trustStore = BragiTrustFiles.open(BragiTrustFiles.desktopDir(), SettingsBragiStorage(settings))
    BragiSecurity.pairingPrompt = PairingPrompt { code, digits -> PairingRequests.shared.ask(code, digits) }
    // Demo mode shows Bose's simulated headphones, or another maker's when --demo=<maker> or the hidden "demo.brand" setting says so.
    val demoArg = args.firstOrNull { it == "--demo" || it.startsWith("--demo=") }
    val demoFamily = DemoHeadsets.familyOf(demoArg?.substringAfter('=', "")?.ifBlank { null } ?: settings.getString(DemoHeadsets.SETTING_KEY))
    val model = AppModel(platformForThisSystem(), scope, startInDemo = demoArg != null, demoFamily = demoFamily)
    // What is playing on this computer, for the Now Playing card: Windows' media sessions or Linux's MPRIS. It is
    // only started when the card is first drawn, and a Mac has none (it cannot see other apps' playback).
    NowPlayingHub.source = nowPlayingForThisSystem()
    // No window yet (or none when started hidden in the tray): searching for a headset may slow down until one opens.
    model.setWindowVisible(false)
    model.start()
    // The night schedule: carried out here, in the tray process, for as long as Ruru runs. Idle (no timer
    // beyond a minute's wake) when the schedule is off.
    val night = NightRunner(createSettingsStore(), scope, model.nightHeadset()).also { it.start() }
    StartTiming.mark("model started")
    val hasTray = runCatching { SystemTray.isSupported() }.getOrDefault(false)
    // The only ways Ruru reaches the internet: the Check for updates button, and the Equaliser page's Download and install
    // Equalizer APO button (built below). Nothing runs until one of them is pressed.
    val debug = System.getenv("RURU_DEBUG") == "1"
    val quickExit = QuickExit(skipHooks = os.startsWith("Windows"), exit = { exitProcess(it) }, halt = { Runtime.getRuntime().halt(it) }, log = { if (debug) System.err.println("quit $it") })
    val updates = DesktopUpdates.forThisSystem(
        scope,
        quit = {
            // Quick: the installer is waiting for Ruru to be gone. The link close is bounded, then the process ends.
            quickExit.now {
                model.stop()
                single.release() // so the copy the installer opens can start
            }
        },
        log = { if (debug) System.err.println("update $it"); LogRing.add('I', "Update", scrubbed(it)) },
    )
    // The Equaliser page's model, made when the window first needs it. Windows filters through Equalizer APO and
    // Linux through PipeWire; a Mac has no way to.
    val proEq = lazy {
        val backend: ((SettingsStore) -> EqBackend)? = when {
            // Equalizer APO's installer is offered only on 64-bit Windows (the pinned file is the 64-bit one), and only a button starts it.
            os.startsWith("Windows") -> { s ->
                val installer = if (ApoRelease.supportedHere()) ApoInstaller.forThisSystem(scope, "Ruru/$RURU_VERSION", log = { if (debug) System.err.println("apo $it"); LogRing.add('I', "Apo", scrubbed(it)) }) else null
                ApoEqBackend(s, scope, installer = installer)
            }
            os.startsWith("Linux") -> { s -> LinuxPipeWireEqBackend(s, scope) }
            else -> null
        }
        backend?.let {
            val settings = createSettingsStore()
            // Demo mode on Windows shows the first run with a fake download, so nothing real is installed or fetched.
            val demo: () -> EqBackend = if (os.startsWith("Windows")) { { FakeEqBackend.demoWithInstall(scope) } } else { { FakeEqBackend() } }
            ProEqModel(settings, scope, it(settings), demoBackend = demo, files = DesktopEqFiles())
        }
    }
    val quit = {
        quickExit.now {
            if (proEq.isInitialized()) proEq.value?.close()
            model.stop()
        }
    }
    // Saving and restoring the settings. A restored equaliser is read again at once (if its model exists; otherwise it reads the store when first made); the night runner watches the store.
    val backup = BackupModel(createSettingsStore(), DesktopEqFiles(), scope, reload = { if (proEq.isInitialized()) proEq.value?.reloadFromStore() })
    // Says the battery level when the headphones connect, once the person has turned that on.
    val voice = BatteryVoice(model, scope).also { it.start() }
    // A trial, off by default: changes the headphones to Aware while a calling program uses a microphone.
    val calls = CallSwitch(model, scope).also { it.start() }
    // The record of each pair (battery life, what an update changed), once the person has turned it on. It only looks at what was read anyway.
    val records = PairRecords(settings)
    scope.launch { PairRecorder(records).run(model.controller.flatMapLatest { it.state }) }
    var trayMenu: TrayMenu? = null
    // The profile library: asked for only when the person presses Browse (and an upvote sent only when they press Upvote), through the
    // updater's one HTTP file. Making these opens no connection.
    val library = createLibraryModel(scope)
    val drops = FileDropState()
    val window = WindowHost(model, updates, proEq, night, backup, TrayPreference(), hasTray, library, drops, voice, calls, records, onQuit = quit, onFirstTrayClose = { trayMenu?.notifyStillRunning() }, exitAfterFirstFrame = "--warm-up" in args)
    show.set(window::open)
    // A test aid for timing the close (see HandoverCheck): RURU_QUIT_AFTER=<milliseconds>:<file> quits like the tray's Quit
    // after that long and first writes the moment it began to the file. Not set in normal use.
    System.getenv("RURU_QUIT_AFTER")?.split(':', limit = 2)?.takeIf { it.size == 2 }?.let { (ms, note) ->
        Thread({
            Thread.sleep(ms.toLongOrNull() ?: 5_000)
            runCatching { java.io.File(note).writeText("QUIT_CALLED ${System.currentTimeMillis()} PID ${ProcessHandle.current().pid()}") }
            quit()
        }, "ruru-quit-after").apply { isDaemon = true; start() }
    }
    macAppHooks(window::open)

    if (hasTray) {
        // Windows draws the tray menu in the app's own look (a small window); the other systems keep their own menu.
        val themed = if (os.startsWith("Windows")) TrayPopupHost(model, window::open, quit, voice, onFailure = { trayMenu?.useSystemMenu() }) else null
        trayMenu = TrayMenu(model, scope, onOpen = window::open, onQuit = quit, voice = voice, popupHost = themed).also { it.install() }
        if ("--hidden" !in args || openedProfile) window.open()
    } else {
        // No tray (some Linux desktops): the window is the app, and closing it quits.
        window.openAndWait()
        model.stop()
        exitProcess(0)
    }
}

/**
 * macOS: clicking the Dock icon while the window is closed opens it again, and the menu's
 * "About Ruru" opens the window, whose footer shows the real version, instead of the system panel.
 */
private fun macAppHooks(open: () -> Unit) {
    runCatching {
        val desktop = Desktop.getDesktop()
        // A .ruru-eq file opened with Ruru, or a ruru:// link, shows "Add this sound setting?" in the window.
        if (desktop.isSupported(Desktop.Action.APP_OPEN_FILE)) {
            desktop.setOpenFileHandler { e ->
                OpenedProfiles.handle(e.files.map { it.path })
                open()
            }
        }
        if (desktop.isSupported(Desktop.Action.APP_OPEN_URI)) {
            desktop.setOpenURIHandler { e ->
                OpenedProfiles.handle(listOf(e.uri.toString()))
                open()
            }
        }
        if (desktop.isSupported(Desktop.Action.APP_EVENT_REOPENED)) {
            desktop.addAppEventListener(AppReopenedListener { open() })
        }
        if (desktop.isSupported(Desktop.Action.APP_ABOUT)) {
            desktop.setAboutHandler { open() }
        }
    }
}

/** Opens the window on demand, one at a time; closing it releases everything it used. */
private class WindowHost(
    private val model: AppModel,
    private val updates: Updates,
    private val proEq: Lazy<ProEqModel?>,
    private val night: NightRunner,
    private val backup: BackupModel,
    private val closing: TrayPreference,
    private val hasTray: Boolean,
    private val library: io.github.langkurst.ruru.app.eq.LibraryModel,
    private val drops: FileDropState,
    private val voice: BatteryVoice,
    private val calls: CallSwitch,
    private val records: PairRecords,
    private val onQuit: () -> Unit,
    private val onFirstTrayClose: () -> Unit,
    private val exitAfterFirstFrame: Boolean = false,
) {
    private val open = AtomicBoolean(false)
    @Volatile private var taskbarPlaying = false
    @Volatile private var taskbarSink: WinTaskbarButtons? = null
    private val memory = WindowMemory()
    private val reduceMotion = os.startsWith("Windows") && !WinSystem.animationsEnabled()
    private val extras = listOfNotNull(StartWithWindows.switchOrNull(), StartAtSignIn.switchOrNull(), keepInTraySwitch(closing, hasTray), voice.switchOrNull(), calls.switchOrNull(), musicVisualsSwitch(MusicVisualsPreference()), MiniPlayerSetting.switch)

    @Volatile
    private var frame: Frame? = null

    /** Opens the window, or brings it to the front if it is already open. */
    fun open() {
        StartTiming.request()
        if (!open.compareAndSet(false, true)) {
            bringToFront()
            return
        }
        Thread({
            try {
                openBlocking()
            } finally {
                open.set(false)
                Thread.sleep(1_500)
                System.gc() // hand the window's freed heap back to the system
            }
        }, "ruru-window").start()
    }

    /** Opens the window and returns once it has been closed. */
    fun openAndWait() {
        StartTiming.request()
        if (!open.compareAndSet(false, true)) return
        try {
            openBlocking()
        } finally {
            open.set(false)
        }
    }

    /** The window is on screen from here to the end of [body]; the headset search only slows down while it is not. */
    private fun <T> shown(body: () -> T): T {
        model.setWindowVisible(true)
        try {
            return body()
        } finally {
            model.setWindowVisible(false)
        }
    }

    private fun openBlocking() = shown { openWindow() }

    private fun openWindow() = application(exitProcessOnExit = false) {
        val saved = remember { memory.load() }
        // Where the next window opens: the remembered spot, or (after a fallback) where the last one was.
        val resume = remember { arrayOf(saved?.bounds) }
        var kind by remember { mutableStateOf(wantedChrome()) }
        val dark = themeOverride() ?: isSystemInDarkTheme()
        val darkNow by rememberUpdatedState(dark)
        // The close button, Alt+F4, the taskbar and the macOS red button all end up here.
        val requestClose = {
            when (closing.closeAction(hasTray)) {
                CloseAction.Quit -> onQuit()
                CloseAction.CloseToTray -> {
                    exitApplication()
                    if (closing.takeFirstTrayNotice()) onFirstTrayClose()
                }
            }
        }
        // A different kind of title bar needs a different window, so the window is keyed on it.
        key(kind) {
            val chrome = remember { WindowChromeState(kind, requestClose) }
            // The remembered window, or the first one: 1240 x 800 or 92% of the screen's work area, centred.
            val start = resume[0] ?: TEST_PLACE ?: WindowMemory.defaultBounds(WindowMemory.primaryWorkArea())
            val state = rememberWindowState(
                width = start.width.dp,
                height = start.height.dp,
                position = WindowPosition(start.x.dp, start.y.dp),
            )
            // A test window is shown only once it is told not to take the keyboard. Making it unfocusable instead would cost it its taskbar button,
            // and Windows then leaves a small strip on the main screen when it is minimised.
            var ready by remember { mutableStateOf(TEST_PLACE == null) }
            Window(
                visible = ready,
                onCloseRequest = requestClose,
                title = "Ruru",
                icon = AppMarkPainter(),
                state = state,
                undecorated = kind == ChromeKind.Windows,
            ) {
                window.minimumSize = Dimension(WindowMemory.MIN_WIDTH, WindowMemory.MIN_HEIGHT)
                DisposableEffect(Unit) {
                    window.isAutoRequestFocus = TEST_PLACE == null
                    ready = true
                    frame = window
                    chrome.awt = window
                    val page = (if (darkNow) DarkColors else LightColors).night
                    window.background = java.awt.Color(page.red, page.green, page.blue)
                    if (kind == ChromeKind.Mac) macTitleBar(window)
                    // Last position and size when not maximised, kept for the next start.
                    // Before it is on screen the window still says it is at the corner of the main one, so go by where it is about to open.
                    var normal = if (window.isShowing) window.bounds else java.awt.Rectangle(start.x, start.y, start.width, start.height)
                    lastPlace = normal
                    // The size the window opened at; a different size afterwards means the person resized it.
                    var openedSize: Dimension? = null
                    var userResized = false
                    val track = object : ComponentAdapter() {
                        fun note() {
                            // Some set-ups shrink a minimised window to a small strip and say so before they say it is minimised.
                            if (window.width < WindowMemory.MIN_WIDTH || window.height < WindowMemory.MIN_HEIGHT) return
                            if (window.isShowing && !chrome.isMaximised && window.extendedState and Frame.ICONIFIED == 0) {
                                normal = window.bounds
                                if (screenIndex(normal, java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.map { it.defaultConfiguration.bounds }) != null) lastPlace = normal
                                val first = openedSize
                                if (first != null && window.size != first) userResized = true
                            }
                        }
                        override fun componentResized(e: ComponentEvent) = note()
                        override fun componentMoved(e: ComponentEvent) = note()
                    }
                    window.addComponentListener(track)
                    // A .ruru-eq or AutoEq file dropped anywhere on the window goes to "Add this sound setting?"; dragging one over lights the drop zone.
                    val dropper = WindowFileDrop(drops)
                    dropper.attach(window.contentPane)
                    fun drawOwnTitleBar() {
                        if (kind != ChromeKind.Windows || chrome.native != null) return
                        val attached = WinWindowChrome.attach(window, WINDOW_GEOMETRY, chrome.listener)
                        if (attached == null) {
                            // Whatever went wrong, the person still gets a normal window with the system title bar.
                            System.err.println("Ruru: custom title bar unavailable, using the system one")
                            resume[0] = normal
                            kind = ChromeKind.None
                            return
                        }
                        chrome.native = attached
                        attached.uiScale = chrome.uiScale.toDouble()
                        applyWindowTheme(attached, darkNow)
                        if (saved?.maximised == true) attached.toggleMaximise()
                    }
                    // A window opened for a second launch belongs to the copy in the tray, which Windows
                    // would otherwise show behind whatever is in front. Raise it once it is on screen.
                    val opened = object : WindowAdapter() {
                        override fun windowOpened(e: WindowEvent) {
                            StartTiming.mark("window shown")
                            drawOwnTitleBar()
                            openedSize = window.size
                            track.note()
                            bringToFront()
                        }
                    }
                    // Previous, play or pause and next on the taskbar thumbnail (Windows 10 or later). Without them nothing else changes.
                    var taskbar: WinTaskbarButtons? = null
                    fun addTaskbarButtons() {
                        if (taskbar != null || !WinTaskbarButtons.supported) return
                        taskbar = WinTaskbarButtons.attach(window, taskbarTips()) { button ->
                            val action = when (button) {
                                WinTaskbarButtons.Button.PREVIOUS -> io.github.langkurst.ruru.media.MediaAction.PREVIOUS
                                WinTaskbarButtons.Button.NEXT -> io.github.langkurst.ruru.media.MediaAction.NEXT
                                WinTaskbarButtons.Button.PLAY_PAUSE ->
                                    if (taskbarPlaying) io.github.langkurst.ruru.media.MediaAction.PAUSE else io.github.langkurst.ruru.media.MediaAction.PLAY
                            }
                            io.github.langkurst.ruru.ui.pressTransport(action, model.controller.value)
                        }
                        taskbarSink = taskbar
                    }
                    window.addWindowListener(object : WindowAdapter() {
                        override fun windowOpened(e: WindowEvent) = addTaskbarButtons()
                    })
                    window.addWindowListener(opened)
                    if (window.isShowing) {
                        addTaskbarButtons()
                        drawOwnTitleBar() // already on screen: its "opened" event has been and gone
                        openedSize = window.size
                        bringToFront()
                    }
                    onDispose {
                        taskbarSink = null
                        taskbar?.detach()
                        memory.save(normal, chrome.isMaximised, userResized)
                        dropper.detach(window.contentPane)
                        window.removeWindowListener(opened)
                        window.removeComponentListener(track)
                        chrome.native = null
                        chrome.awt = null
                        frame = null
                    }
                }
                LaunchedEffect(dark) { chrome.native?.let { applyWindowTheme(it, dark) } }
                // The middle taskbar button shows pause while a song plays.
                LaunchedEffect(Unit) {
                    val source = io.github.langkurst.ruru.media.NowPlayingHub.source ?: return@LaunchedEffect
                    source.start()
                    source.info.collect { info ->
                        taskbarPlaying = info?.playing == true
                        taskbarSink?.setPlaying(taskbarPlaying)
                    }
                }
                if (StartTiming.on || exitAfterFirstFrame) LaunchedEffect(Unit) {
                    withFrameNanos { }
                    withFrameNanos { }
                    StartTiming.mark("first frame drawn")
                    // Build time only (--warm-up): leave through a normal exit, which is when the JVM writes
                    // its class archive. Nothing else asks for this.
                    if (exitAfterFirstFrame) onQuit()
                }
                // Minimised, nobody sees the window, so nothing in it may move: a scrolling song title alone would keep the whole window drawing.
                RuruTheme(dark = dark, reduceMotion = reduceMotion || state.isMinimized) {
                    CompositionLocalProvider(LocalPairRecords provides records) {
                        RuruWindowFrame(chrome) { RuruScreen(model, RURU_VERSION, extras = extras, updates = updates, proEq = proEq.value, night = night, backup = backup, library = library, drops = drops) }
                    }
                }
            }
            if (state.isMinimized && MiniPlayerSetting.on) MiniPlayerWindow(model, lastPlace)
        }
    }

    /** Where the window was before it was minimised or maximised, so the mini player opens on the same screen. */
    private var lastPlace: java.awt.Rectangle? = null

    private fun taskbarTips() = kotlinx.coroutines.runBlocking {
        WinTaskbarButtons.Tips(
            org.jetbrains.compose.resources.getString(Res.string.transport_previous),
            org.jetbrains.compose.resources.getString(Res.string.transport_play),
            org.jetbrains.compose.resources.getString(Res.string.transport_pause),
            org.jetbrains.compose.resources.getString(Res.string.transport_next),
        )
    }

    private fun bringToFront() = SwingUtilities.invokeLater {
        if (TEST_PLACE != null) return@invokeLater
        val shown = frame ?: return@invokeLater
        if (shown.extendedState and Frame.ICONIFIED != 0) shown.extendedState = shown.extendedState and Frame.ICONIFIED.inv()
        // Windows only lets a program lift its own window over another program's by making it
        // "always on top". Hold that for a moment so it takes effect, then let it go.
        val lift = os.startsWith("Windows")
        if (lift) shown.isAlwaysOnTop = true
        // toFront() activates the window and hands keyboard focus back to its content. Don't call
        // requestFocus() on the frame: that gives focus to the frame itself, and the keyboard then
        // does nothing until the window is clicked.
        shown.toFront()
        if (lift) Timer(RAISE_HOLD_MS) { if (shown.isDisplayable) shown.isAlwaysOnTop = false }.apply { isRepeats = false }.start()
    }

    private companion object {
        const val RAISE_HOLD_MS = 400
    }
}

/**
 * For measuring a build on a computer someone is using: RURU_TEST_WINDOW=x,y,width,height opens the window there, and it never takes the
 * keyboard or comes to the front.
 */
private val TEST_PLACE = System.getenv("RURU_TEST_WINDOW")?.split(',')?.mapNotNull { it.trim().toIntOrNull() }?.takeIf { it.size == 4 }
    ?.let { (x, y, width, height) -> java.awt.Rectangle(x, y, width, height) }

private val WINDOW_GEOMETRY = WinWindowChrome.Geometry(
    titleBarDp = TitleBarHeight.value.toInt(),
    buttonDp = CaptionButtonWidth.value.toInt(),
)

/**
 * Windows draws Ruru's own title bar, macOS puts the page under the traffic lights, and Linux keeps
 * its native one. RURU_NATIVE_TITLEBAR=1 forces the system title bar everywhere, for testing the fallback.
 */
private fun wantedChrome(): ChromeKind = when {
    System.getenv("RURU_NATIVE_TITLEBAR") == "1" -> ChromeKind.None
    os.startsWith("Windows") && WinWindowChrome.supported -> ChromeKind.Windows
    os.startsWith("Mac") -> ChromeKind.Mac
    else -> ChromeKind.None
}

/** RURU_THEME=light or dark (or -Druru.theme) overrides the system theme, for screenshots. */
internal fun themeOverride(): Boolean? = when ((System.getProperty("ruru.theme") ?: System.getenv("RURU_THEME")).orEmpty().lowercase()) {
    "dark" -> true
    "light" -> false
    else -> null
}

/** The system's own parts of the window (shadow, border line, anything it still draws) follow the app theme. */
private fun applyWindowTheme(chrome: WinWindowChrome, dark: Boolean) {
    val colors = if (dark) DarkColors else LightColors
    val edge = colors.line.compositeOver(colors.night)
    chrome.setDark(dark)
    chrome.setBorderColor((edge.red * 255).roundToInt(), (edge.green * 255).roundToInt(), (edge.blue * 255).roundToInt())
}

/** macOS: the page runs under a transparent title bar, and the traffic lights stay where they are. */
private fun macTitleBar(window: Frame) {
    runCatching {
        val pane = (window as javax.swing.RootPaneContainer).rootPane
        pane.putClientProperty("apple.awt.fullWindowContent", true)
        pane.putClientProperty("apple.awt.transparentTitleBar", true)
        pane.putClientProperty("apple.awt.windowTitleVisible", false)
    }
}

internal fun platformForThisSystem(): HeadsetPlatform = when {
    // Bose over Bluetooth LE instead of RFCOMM: an internal setting, off by default (0.3 B2, not yet tried on hardware).
    // USB headsets: Logitech's rule decides which HID collections are listed (never a mouse or keyboard receiver).
    os.startsWith("Windows") -> WindowsHeadsetPlatform(
        boseOverLe = createSettingsStore().getBoolean("windows.boseOverLe", false),
        hid = LogitechVendor.HID_MATCH,
    )
    os.startsWith("Linux") -> linuxPlatform(LogitechVendor.HID_MATCH)?.takeIf { it.supported } ?: UnsupportedPlatform("Linux without BlueZ")
    os.startsWith("Mac") -> MacHeadsetPlatform(hid = LogitechVendor.HID_MATCH).takeIf { it.supported } ?: UnsupportedPlatform("macOS")
    else -> UnsupportedPlatform(os.ifBlank { "this system" })
}

/** The source for the Now Playing card on this system, or null (a Mac, or no helper found). */
private fun nowPlayingForThisSystem(): NowPlayingSource? = when {
    os.startsWith("Windows") -> WindowsNowPlaying.find()
    os.startsWith("Linux") -> try {
        // By name, like the Linux Bluetooth module: Windows and Mac builds carry no D-Bus classes.
        Class.forName("io.github.langkurst.ruru.platform.linux.LinuxNowPlaying").getMethod("create").invoke(null) as NowPlayingSource
    } catch (_: ReflectiveOperationException) {
        null
    } catch (_: LinkageError) {
        null
    }
    else -> null
}

/**
 * The Linux Bluetooth module (dbus-java, junixsocket) is only packed into Linux builds, so it is looked up by
 * name: Windows and macOS builds never load it, and a direct reference would not link there.
 */
private fun linuxPlatform(hid: HidHeadsetMatch): HeadsetPlatform? = try {
    // By name, so Windows and Mac builds need no Linux classes; the public constructor takes the USB rule.
    Class.forName("io.github.langkurst.ruru.platform.linux.LinuxHeadsetPlatform").getConstructor(HidHeadsetMatch::class.java).newInstance(hid) as HeadsetPlatform
} catch (_: ReflectiveOperationException) {
    null
} catch (_: LinkageError) {
    null
}
