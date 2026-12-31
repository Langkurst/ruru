package io.github.langkurst.ruru.app

import io.github.langkurst.ruru.app.night.NightHeadset
import io.github.langkurst.ruru.core.HeadphoneState
import io.github.langkurst.ruru.link.HeadsetPlatform
import io.github.langkurst.ruru.vendors.DeviceFamily
import io.github.langkurst.ruru.vendors.HeadsetCommand
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlin.concurrent.Volatile

/**
 * The pages of the app, in sidebar order (docs/DESIGN.md, "Pages"). [Sleep] and [More] are the phone's
 * tabs of the same names. [Status] is the "no headphones" screen and is never remembered.
 */
enum class DeskPage { Sound, Equaliser, Library, Night, Devices, Settings, Tools, Sleep, More, About, Status }

/** The tabs of the bottom bar on a phone or a narrow window. */
enum class PhoneTab {
    Headphones, Sound, Sleep, More,

    /** The shared library: opened from a card on the Sound tab, so it has no icon in the bar (the Sound tab stays lit). */
    Library,
}

/** Holds the running controller and swaps it when the user turns demo mode on or off. */
class AppModel(
    private val platform: HeadsetPlatform,
    private val scope: CoroutineScope,
    startInDemo: Boolean = false,
    /** Which maker's simulated headset demo mode shows. Chosen by a hidden setting or the snapshot task, never in the UI. */
    private val demoFamily: DeviceFamily = DeviceFamily.BOSE,
) {
    /** Whether the window is on screen; passed to each controller (it searches less often while hidden). */
    @Volatile private var windowVisible = true
    private val current = MutableStateFlow(create(startInDemo))
    val controller: StateFlow<HeadsetController> = current

    /** The page the wide layout shows. It lives here, not in the window, so closing and opening the window keeps it. */
    val page = MutableStateFlow(DeskPage.Sound)

    /** The tab the bottom bar shows (phones and narrow windows). Kept here for the same reason as [page]. */
    val tab = MutableStateFlow(PhoneTab.Headphones)

    private var libraryFromTab = PhoneTab.Sound
    private var libraryFromPage = DeskPage.Equaliser

    /** Goes to the Library page, remembering where the person came from so [leaveLibrary] can return there. */
    fun openLibrary() {
        if (tab.value != PhoneTab.Library) libraryFromTab = tab.value
        if (page.value != DeskPage.Library) libraryFromPage = page.value
        page.value = DeskPage.Library
        tab.value = PhoneTab.Library
    }

    /** Goes to the tools: a page on a computer, part of More on a phone. */
    fun openTools() {
        page.value = DeskPage.Tools
        tab.value = PhoneTab.More
    }

    /** The window changed layout: the page (wide) and the tab (narrow) both say whether the Library is showing, so make the new one agree with the old. */
    fun carryLibraryTo(wide: Boolean) {
        if (wide) {
            if (tab.value == PhoneTab.Library) page.value = DeskPage.Library else if (page.value == DeskPage.Library) page.value = libraryFromPage
        } else {
            if (page.value == DeskPage.Library) tab.value = PhoneTab.Library else if (tab.value == PhoneTab.Library) tab.value = libraryFromTab
        }
    }

    /** Back from the Library page to the tab and page it was opened from. Does nothing when the Library is not open. */
    fun leaveLibrary() {
        if (tab.value == PhoneTab.Library) tab.value = libraryFromTab
        if (page.value == DeskPage.Library) page.value = libraryFromPage
    }

    /** What the simulated headset of demo mode is called, for the demo switch's hint. */
    val demoName: String by lazy { DemoHeadsets.nameOf(demoFamily) }

    /** The name of the real system's platform ("Windows", "Android"...), also while the demo is on. */
    val platformName: String get() = platform.name

    fun start() = current.value.start()

    fun setDemo(on: Boolean) {
        val old = current.value
        if (old.demo == on) return
        old.stop()
        current.value = create(on).also { it.start() }
        old.dispose() // its state sharing would otherwise outlive it on the app's scope
    }

    /** The window opened or closed (desktop). A hidden window lets the search for a headset slow down. */
    fun setWindowVisible(visible: Boolean) {
        windowVisible = visible
        current.value.setWindowVisible(visible)
    }

    fun stop() = current.value.stop()

    /**
     * The headset the night schedule drives: whichever controller is running now, so turning demo mode
     * on or off moves the schedule between the simulated headset and the real one.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun nightHeadset(): NightHeadset = object : NightHeadset {
        override val headset: Flow<HeadphoneState> = current.flatMapLatest { c -> c.state.map { it.headset } }
        override suspend fun send(command: HeadsetCommand): Boolean = current.value.send(command)
    }

    private fun create(demo: Boolean) =
        HeadsetController(if (demo) DemoHeadsets.platform(demoFamily) else platform, scope, demo).also { it.setWindowVisible(windowVisible) }
}
