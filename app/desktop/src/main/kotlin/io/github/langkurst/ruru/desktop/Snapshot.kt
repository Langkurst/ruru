package io.github.langkurst.ruru.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import io.github.langkurst.ruru.app.record.BatteryUse
import io.github.langkurst.ruru.app.record.FirmwareChange
import io.github.langkurst.ruru.app.record.MonthOfUse
import io.github.langkurst.ruru.app.record.PairLook
import io.github.langkurst.ruru.app.record.PairRecord
import io.github.langkurst.ruru.app.record.PairRecords
import io.github.langkurst.ruru.ui.pages.LocalPairRecords
import io.github.langkurst.ruru.app.Feature
import io.github.langkurst.ruru.app.AppModel
import io.github.langkurst.ruru.app.DemoHeadsets
import io.github.langkurst.ruru.media.FakeNowPlaying
import io.github.langkurst.ruru.media.NowPlayingHub
import io.github.langkurst.ruru.media.NowPlayingInfo
import io.github.langkurst.ruru.media.PlayStatus
import java.awt.Color
import java.awt.GradientPaint
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import io.github.langkurst.ruru.app.PairingRequests
import androidx.compose.runtime.CompositionLocalProvider
import io.github.langkurst.ruru.ui.pages.LocalLabAutoStart
import kotlinx.coroutines.launch
import io.github.langkurst.ruru.app.DeskPage
import io.github.langkurst.ruru.desktop.chrome.ChromeKind
import io.github.langkurst.ruru.desktop.chrome.RuruWindowFrame
import io.github.langkurst.ruru.desktop.chrome.WindowChromeState
import io.github.langkurst.ruru.app.Phase
import io.github.langkurst.ruru.app.PhoneTab
import io.github.langkurst.ruru.app.RURU_VERSION
import io.github.langkurst.ruru.app.UnsupportedPlatform
import io.github.langkurst.ruru.app.UpdateState
import io.github.langkurst.ruru.app.Updates
import io.github.langkurst.ruru.app.eq.EqBackendStatus
import io.github.langkurst.ruru.app.eq.EqInstallState
import io.github.langkurst.ruru.app.eq.FakeEqInstaller
import io.github.langkurst.ruru.app.eq.EqStatuses
import io.github.langkurst.ruru.app.eq.FakeEqBackend
import io.github.langkurst.ruru.app.eq.ProEqModel
import io.github.langkurst.ruru.app.night.NightRunner
import io.github.langkurst.ruru.app.eq.DropHover
import io.github.langkurst.ruru.app.eq.EqFiles
import io.github.langkurst.ruru.app.eq.FakeLibraryApi
import io.github.langkurst.ruru.app.eq.FileDropState
import io.github.langkurst.ruru.app.eq.LibraryException
import io.github.langkurst.ruru.app.eq.LibraryModel
import io.github.langkurst.ruru.app.eq.LibraryProfile
import io.github.langkurst.ruru.app.eq.LibraryVersion
import io.github.langkurst.ruru.app.eq.ProfilePrompter
import io.github.langkurst.ruru.app.eq.PickedText
import io.github.langkurst.ruru.app.settings.BackupModel
import io.github.langkurst.ruru.app.settings.MemorySettingsStore
import io.github.langkurst.ruru.dsp.BuiltInPresets
import io.github.langkurst.ruru.core.ModeMeaning
import io.github.langkurst.ruru.core.ModeRef
import io.github.langkurst.ruru.app.eq.EqSetupAction
import io.github.langkurst.ruru.app.eq.EqSetupKind
import io.github.langkurst.ruru.link.Words
import io.github.langkurst.ruru.sleep.DayMode
import io.github.langkurst.ruru.sleep.NightSchedule
import io.github.langkurst.ruru.sleep.AlarmOutput
import io.github.langkurst.ruru.sleep.SavedMix
import io.github.langkurst.ruru.sleep.SleepAlarm
import io.github.langkurst.ruru.sleep.SleepLayer
import io.github.langkurst.ruru.sleep.SleepPlan
import io.github.langkurst.ruru.sleep.SleepSessionState
import io.github.langkurst.ruru.sleep.SleepStorage
import io.github.langkurst.ruru.app.sleep.FakeSleepEngine
import io.github.langkurst.ruru.app.sleep.SleepModel
import kotlinx.datetime.TimeZone
import kotlinx.datetime.LocalTime
import io.github.langkurst.ruru.platform.windows.WindowsHeadsetPlatform
import io.github.langkurst.ruru.ui.PlatformSwitch
import io.github.langkurst.ruru.dsp.EqProfile
import io.github.langkurst.ruru.dsp.EqProfileCurve
import io.github.langkurst.ruru.dsp.FilterType
import io.github.langkurst.ruru.dsp.ParametricBand
import io.github.langkurst.ruru.ui.RuruScreen
import io.github.langkurst.ruru.ui.pages.PageAvailability
import io.github.langkurst.ruru.ui.pages.SystemKind
import io.github.langkurst.ruru.ui.res.*
import io.github.langkurst.ruru.ui.RuruTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.system.exitProcess

/**
 * Renders the real app off-screen to a PNG, for checking the design and for README screenshots.
 * Usage: Snapshot <out.png> [--demo[=<maker>]] [--light] [--width=<dp>] [--height=<dp>] [--scale=<n>] [--page=sound|equaliser|library|night|devices|settings|tools|about] [--tab=headphones|sound|sleep|more|library] [--system=windows|linux|mac|android|iphone] [--all-pages] [--frame] [--mode=<index>] [--eq=notinstalled|downloading|installer|failed|notset|off|on] [--eq-view=graphic|parametric] [--night=on|off|aware] [--none] [--lab] [--library=fake|all|offline] [--library-view=<steps>] [--press=<words>] [--drop=profile|other] [--prompt=1] [--pairing[=plain]] [--update=checking|downloading|ready|installing|uptodate|failed]. Without --demo it connects to the
 * headphones like the app does and waits for them.
 */
fun main(args: Array<String>) {
    val out = File(args.first())
    // --demo shows Bose's simulated headphones; --demo=<maker> (sony, sennheiser, soundcore, jbl, skullcandy, airpods) another maker's.
    val demoArg = args.firstOrNull { it == "--demo" || it.startsWith("--demo=") }
    val demo = demoArg != null
    val demoFamily = DemoHeadsets.familyOf(demoArg?.substringAfter('=', ""))
    val dark = "--light" !in args
    val heightDp = args.firstOrNull { it.startsWith("--height=") }?.substringAfter('=')?.toInt() ?: 1600
    // 400 is the single column; from 880 up the sidebar layout is drawn. --frame adds Ruru's own title bar above it,
    // which is how the window looks on Windows.
    val widthDp = args.firstOrNull { it.startsWith("--width=") }?.substringAfter('=')?.toInt() ?: 400
    val scale = args.firstOrNull { it.startsWith("--scale=") }?.substringAfter('=')?.toFloat() ?: 2f
    val frame = "--frame" in args
    val page = when (args.firstOrNull { it.startsWith("--page=") }?.substringAfter('=')) {
        "equaliser" -> DeskPage.Equaliser
        "library" -> DeskPage.Library
        "night" -> DeskPage.Night
        "devices" -> DeskPage.Devices
        "settings" -> DeskPage.Settings
        "tools" -> DeskPage.Tools
        "about" -> DeskPage.About
        else -> DeskPage.Sound
    }
    val tab = when (args.firstOrNull { it.startsWith("--tab=") }?.substringAfter('=')) {
        "sound" -> PhoneTab.Sound
        "sleep" -> PhoneTab.Sleep
        "library" -> PhoneTab.Library
        "more" -> PhoneTab.More
        else -> PhoneTab.Headphones
    }
    // --all-pages shows the pages that are not built yet too (as placeholders), as on the system named by --system.
    val system = args.firstOrNull { it.startsWith("--system=") }?.substringAfter('=')?.let { name -> SystemKind.entries.firstOrNull { it.name.equals(name, ignoreCase = true) } }
    val pages = when {
        "--all-pages" in args -> PageAvailability(DeskPage.entries.toSet(), system ?: SystemKind.Windows, hasNightRunner = true)
        system != null -> PageAvailability(system = system)
        else -> null
    }
    val update = when (args.firstOrNull { it.startsWith("--update=") }?.substringAfter('=')) {
        "checking" -> UpdateState.Checking
        "downloading" -> UpdateState.Downloading("0.2.1", 0.42f)
        "ready" -> UpdateState.Ready("0.2.1")
        "installing" -> UpdateState.Installing("0.2.1")
        "uptodate" -> UpdateState.UpToDate
        "failed" -> UpdateState.Failed(Words("update_failed_check"))
        else -> null
    }
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    // The Now Playing card in demo mode: a made-up song with a cover drawn here, so the picture path is drawn too.
    if (demo) {
        NowPlayingHub.demoSource = FakeNowPlaying(
            NowPlayingInfo(
                title = "Evening Walk", artist = "Ruru Demo", album = "Quiet Hours", art = demoCover(), artKey = "demo-cover",
                status = PlayStatus.PLAYING, positionMs = 74_000, durationMs = 213_000, app = "demo",
            ),
        )
    }
    // --none shows the screen for a system with no headphones to control, without touching real Bluetooth.
    val none = "--none" in args
    val model = AppModel(if (none) UnsupportedPlatform("this system") else WindowsHeadsetPlatform(), scope, startInDemo = demo, demoFamily = demoFamily)
    model.page.value = page
    model.tab.value = tab
    model.start()
    val connected = runBlocking {
        withTimeoutOrNull(if (none) 1_000 else 30_000) { model.controller.value.state.first { it.phase == Phase.Connected } }
    }
    println(if (connected != null) "connected" else "not connected, rendering the current state")
    // --mode=<n> picks a listening mode in demo mode first (3 is Commute, one of the editable ones).
    args.firstOrNull { it.startsWith("--mode=") }?.substringAfter('=')?.toIntOrNull()?.let { index ->
        model.controller.value.setMode(index)
        runBlocking { withTimeoutOrNull(5_000) { model.controller.value.state.first { it.headset.currentModeIndex == index } } }
    }
    // The switches a real Windows window offers, so the wide layout's "This computer" panel is drawn as people see it.
    val extras = if (widthDp >= 880) listOf(
        PlatformSwitch(Res.string.desktop_start_with_windows, Res.string.desktop_start_with_windows_hint, { false }, {}, id = PlatformSwitch.START_AT_SIGN_IN),
        PlatformSwitch(Res.string.desktop_keep_in_tray, Res.string.desktop_keep_in_tray_hint, { true }, {}),
        PlatformSwitch(Res.string.desktop_spoken_battery, Res.string.desktop_spoken_battery_hint, { false }, {}),
        PlatformSwitch(Res.string.desktop_call_voices, Res.string.desktop_call_voices_hint, { false }, {}),
    ) else emptyList()
    // --record shows the Devices page with a made-up record of the demo headphones; --record=new one that has only been turned on, --record=off one that is off. Nothing is read from this computer.
    val records = args.firstOrNull { it == "--record" || it.startsWith("--record=") }?.let { arg ->
        val names = PairRecords.inMemory(emptyMap())
        val key = names.keyOf(model.controller.value.state.value) ?: return@let null
        PairRecords.inMemory(if (arg == "--record") mapOf(key to sampleRecord()) else emptyMap()).also { if (arg.endsWith("=off")) it.turn(false) }
    }
    val chrome = WindowChromeState(if (frame) ChromeKind.Windows else ChromeKind.None) {}
    // The Equaliser page runs on a stand-in backend and in-memory settings, so a snapshot never touches the real system.
    // --eq=notinstalled|off|on (default on) picks its state, --eq-view=graphic|parametric (default graphic) its editor.
    val eqState = args.firstOrNull { it.startsWith("--eq=") }?.substringAfter('=') ?: "on"
    // notinstalled shows the "Download and install Equalizer APO" button; downloading runs a fake download (nothing goes online) for
    // a few seconds before the picture is taken; installer and failed show the two cards that come after it.
    val installerShown = eqState in setOf("notinstalled", "downloading", "installer", "failed")
    val fakeInstaller = FakeEqInstaller(
        scope,
        initial = when (eqState) {
            "installer" -> EqInstallState.InstallerOpen("1.4.2", "Headphones (QC Ultra Headphones)")
            "failed" -> EqInstallState.Failed(Words("eq_apo_fail_hash"))
            else -> EqInstallState.Idle
        },
        bytesPerSecond = 1_600_000,
    )
    val fake = FakeEqBackend(
        initial = when {
            installerShown -> EqStatuses.apoNotInstalled(canInstall = true)
            // notset: Equalizer APO is installed but not on the headphones' output (the card with the Open Device Selector button).
            eqState == "notset" -> EqBackendStatus.NeedsSetup(
                EqSetupAction(EqSetupKind.OPEN_SELECTOR, Words("eq_apo_not_routed", "Headphones (QC Ultra Headphones)"), Words("eq_apo_open_selector")),
            )
            else -> EqBackendStatus.Ready
        },
        installer = if (installerShown) fakeInstaller else null,
    )
    val proEq = ProEqModel(MemorySettingsStore(), scope, real = fake, demoBackend = { fake }, saveMs = 0, debounceMs = 0)
    if (demo) proEq.setDemo(true)
    if (args.firstOrNull { it.startsWith("--eq-view=") }?.substringAfter('=') == "parametric") {
        proEq.applyPreset(BuiltInPresets.PODCAST_ID)
    } else {
        listOf(4.0, 3.5, 2.0, 0.0, -1.5, 0.0, 1.0, 2.5, 3.0, 1.5).forEachIndexed { i, g -> proEq.setGraphicGain(i, g) }
    }
    if (eqState == "on") proEq.setEnabled(true)
    // --eq-import=mid|done: two saved profiles (one made on these headphones) and then an import of a third, made on other headphones.
    val eqImport = args.firstOrNull { it.startsWith("--eq-import=") }?.substringAfter('=')
    val importCode = EqProfile(
        "Warm bass", RURU_VERSION, "Sony", "WH-1000XM5",
        EqProfileCurve.Parametric(
            -5.0,
            listOf(
                ParametricBand(55.0, 6.0, 0.7, FilterType.LOW_SHELF),
                ParametricBand(250.0, -2.5, 1.2, FilterType.PEAK),
                ParametricBand(3200.0, 3.0, 1.6, FilterType.PEAK),
                ParametricBand(9000.0, -4.0, 0.7, FilterType.HIGH_SHELF),
            ),
        ),
    ).toCode()
    if (eqImport != null) {
        proEq.setHeadphoneIdentity("Bose", "QuietComfort Ultra Headphones")
        proEq.saveAs("Evening")
    }
    // The Night page runs on in-memory settings and is not started, so a snapshot never changes the headset or the real schedule.
    // --night=on (default) shows a typical schedule, off shows it switched off, aware a schedule that goes to Aware and back to Quiet.
    val nightState = args.firstOrNull { it.startsWith("--night=") }?.substringAfter('=') ?: "on"
    val nightSettings = MemorySettingsStore().also {
        val schedule = NightSchedule(
            on = nightState != "off", bedtime = LocalTime(22, 30), wake = LocalTime(7, 0),
            nightMode = ModeRef(if (nightState == "aware") ModeMeaning.AWARE else ModeMeaning.QUIET),
            dayMode = if (nightState == "aware") DayMode.Mode(ModeRef(ModeMeaning.QUIET)) else DayMode.WhatItWas,
        )
        it.putString(SleepStorage.NIGHT_SCHEDULE_KEY, SleepStorage.encodeSchedule(schedule))
    }
    val night = NightRunner(nightSettings, scope, model.nightHeadset())
    // --pairing[=plain] shows the question a Skullcandy Crusher asks when it wants to pair (with a code, or a plain yes or no).
    args.firstOrNull { it == "--pairing" || it.startsWith("--pairing=") }?.let { arg ->
        val plain = arg.substringAfter('=', "") == "plain"
        scope.launch { PairingRequests.shared.ask(if (plain) null else 40213, if (plain) 0 else 6) }
        Thread.sleep(200)
    }
    // The Sleep tab runs on a stand-in engine and in-memory settings. --sleep=idle (default) shows tonight's plan with two alarms,
    // empty a first-time tab, running a night under way, ringing an alarm that is ringing, blocked exact alarms not yet allowed.
    val sleepState = args.firstOrNull { it.startsWith("--sleep=") }?.substringAfter('=') ?: "idle"
    val sleepClock = 1_800_000_000_000L // a fixed moment, so the shot shows the same times every run
    val sleepZone = TimeZone.UTC
    val sleepSettings = MemorySettingsStore().also { store ->
        if (sleepState != "empty") {
            store.putString(SleepStorage.SLEEP_PLAN_KEY, SleepStorage.encodePlan(SleepPlan(durationMinutes = 120, layers = listOf(SleepLayer("rain", 0.7f), SleepLayer("ocean", 0.4f)))))
            store.putString(SleepStorage.SLEEP_ALARMS_KEY, SleepStorage.encodeAlarms(listOf(
                SleepAlarm("a1", 7, 0, days = setOf(1, 2, 3, 4, 5), label = null),
                SleepAlarm("a2", 8, 30, days = setOf(6, 7), output = AlarmOutput.BOTH, enabled = false),
            )))
            store.putString(SleepStorage.SLEEP_MIXES_KEY, SleepStorage.encodeMixes(listOf(SavedMix("m1", "Rain + Ocean", listOf(SleepLayer("rain", 0.7f), SleepLayer("ocean", 0.4f))))))
        }
    }
    val sleepEngine = FakeSleepEngine(clock = { sleepClock }, alarmsAllowed = sleepState != "blocked")
    val sleep = SleepModel(sleepSettings, sleepEngine, now = { sleepClock }, zone = { sleepZone })
    when (sleepState) {
        "running" -> sleepEngine.start(sleep.plan.value)
        "ringing" -> sleepEngine.set(SleepSessionState.Ringing("a1", null, sleepClock, AlarmOutput.EARBUDS, snoozeMinutes = 10))
    }
    // The Backup panel runs on in-memory settings and no file dialogs, so a snapshot never writes or reads a real file.
    val backup = BackupModel(MemorySettingsStore(), object : EqFiles {
        override suspend fun pickText(title: String): PickedText? = null
        override suspend fun saveText(title: String, suggestedName: String, text: String) = false
    }, scope, reload = {})
    // --library=fake gives the Library page a made-up library to show (open it with --page=library, or --tab=library on a phone; all drops the "narrowed to your headphones" start, offline makes the library
    // unreachable), --drop=profile|other draws the drop zone over the curve, --prompt=1 the "Add this sound setting?" card for a made-up profile
    // that has to be adjusted. All of them run on stand-ins, so nothing goes online and nothing is added.
    val prompter = ProfilePrompter()
    val libraryArg = args.firstOrNull { it.startsWith("--library=") }?.substringAfter('=')
    val library = libraryArg?.let {
        // --library=live:<file> draws the page from a saved copy of the real library's answer (curl https://ruru-app.pages.dev/api/library?all=1), so the page can be checked with what people really see.
        val rows = if (it.startsWith("live:")) io.github.langkurst.ruru.app.eq.LibraryClient.parsePage(java.io.File(it.substringAfter(':')).readText())?.profiles.orEmpty() else sampleLibrary()
        val api = FakeLibraryApi(rows, failWith = if (it == "offline") LibraryException("offline") else null, weekFrom = "2026-11-26", versionsOf = sampleVersions())
        // This install has already upvoted Warm evening and saved Podcast clear, and hid one row for itself: the page shows all three.
        val settings = MemorySettingsStore().also { s ->
            s.putString(LibraryModel.VOTED_KEY, "b2")
            s.putString(LibraryModel.SAVED_KEY, "b3")
            s.putString(LibraryModel.HIDDEN_KEY, "b5")
        }
        LibraryModel(api, settings, scope).also { m ->
            m.setHeadphones("Bose", "QuietComfort Ultra Headphones")
            // The page asks the library itself when it opens; "all" then lifts the narrowing a moment later.
            if (it == "all" && args.none { a -> a.startsWith("--library-view=") }) scope.launch { kotlinx.coroutines.delay(400); m.setAllHeadphones(true) }
            // --library-view=<steps>: what the person does a moment after the page opens, separated by commas (versions, saved, hidden, sort=trending, tag=bass, search=text, all, add, owner).
            args.firstOrNull { a -> a.startsWith("--library-view=") }?.substringAfter('=')?.split(',')?.let { steps ->
                scope.launch {
                    kotlinx.coroutines.delay(1200) // after the page has opened (opening resets the filters)
                    if (it == "all") { m.setAllHeadphones(true); kotlinx.coroutines.delay(300) }
                    for (step in steps) when {
                        step == "versions" -> m.toggleVersions("b2")
                        step == "saved" -> m.setShowSaved(true)
                        step == "hidden" -> m.setShowHidden(true)
                        step.startsWith("sort=") -> m.setSort(io.github.langkurst.ruru.app.eq.LibrarySort.entries.first { s -> s.wire == step.substringAfter('=') })
                        step.startsWith("tag=") -> m.setTag(step.substringAfter('='))
                        step.startsWith("search=") -> m.setSearch(step.substringAfter('='))
                        step == "all" -> m.setAllHeadphones(true)
                        // add: the "Add this sound setting?" card for the first row, as pressing its Add gives it (the credit line is written out here).
                        step == "add" -> rows.firstOrNull()?.let { r -> prompter.proposeText(r.code, source = r.credit?.let { c -> io.github.langkurst.ruru.app.eq.measuredBy(c) }?.let { by -> "AutoEq, measured by $by" } ?: r.sharedBy?.let { by -> "Shared by $by" }, title = r.title) }
                        step == "owner" -> m.setOwner(OWNER_SAM, "Sam")
                    }
                }
            }
        }
    }
    val drops = args.firstOrNull { it.startsWith("--drop=") }?.substringAfter('=')?.let {
        FileDropState().also { d -> d.set(if (it == "other") DropHover.Other else DropHover.Profile) }
    }
    if ("--prompt=1" in args) {
        prompter.propose(
            EqProfile(
                "Bright and punchy", RURU_VERSION, "Sony", "WH-1000XM5",
                EqProfileCurve.Parametric(0.0, listOf(ParametricBand(60.0, 9.0, 0.7, FilterType.LOW_SHELF), ParametricBand(3000.0, 14.0, 1.4, FilterType.PEAK), ParametricBand(9000.0, 5.0, 0.7, FilterType.HIGH_SHELF))),
            ),
            source = "a file",
        )
    }
    val scene = ImageComposeScene(width = (widthDp * scale).toInt(), height = (heightDp * scale).toInt(), density = Density(scale)) {
        // --tray draws the tray menu's window (as it opens on Windows) on a plain desktop colour, instead of the app.
        if ("--visuals" in args) io.github.langkurst.ruru.ui.MusicVisuals.enabled = true
        if ("--tray" in args) RuruTheme(dark = dark) {
            androidx.compose.foundation.layout.Box(
                androidx.compose.ui.Modifier
                    .fillMaxSize()
                    .background(if (dark) androidx.compose.ui.graphics.Color(0xFF0A0907) else androidx.compose.ui.graphics.Color(0xFFD8D6CE))
                    .padding(20.dp),
            ) { io.github.langkurst.ruru.ui.TrayPopup(model, onOpen = {}, onQuit = {}, onClose = {}) }
        } else RuruTheme(dark = dark) {
            RuruWindowFrame(chrome) {
                CompositionLocalProvider(LocalLabAutoStart provides ("--lab" in args), LocalPairRecords provides records) {
                    RuruScreen(model, RURU_VERSION, extras = extras, updates = update?.let(::StillUpdates), pages = pages, proEq = proEq, night = night, sleep = sleep, backup = backup, library = library, profiles = prompter, drops = drops)
                }
            }
        }
    }
    if (eqState == "downloading") fakeInstaller.start()
    var image = scene.render(0)
    // A fake download needs a few seconds to show a bar part way with a speed and a time left.
    for (i in 1..(if (eqState == "downloading") 45 else if (args.any { it.startsWith("--library-view=") }) 40 else 12)) {
        Thread.sleep(80)
        image = scene.render(i * 80_000_000L)
    }
    // --press=<words>: presses the button a screen reader calls that ("Hear Gentle bass boost"), then lets two seconds pass. Several are separated by |.
    args.firstOrNull { it.startsWith("--press=") }?.substringAfter('=')?.split('|')?.let { presses ->
        var t = 41 * 80_000_000L
        for (words in presses) {
            scene.press(words)
            repeat(25) {
                Thread.sleep(80)
                t += 80_000_000L
                image = scene.render(t)
            }
        }
    }
    if (eqImport != null) {
        // The import happens now; the frame clock is driven by hand so the picture is taken at a known moment of the ease.
        var t = 13 * 80_000_000L
        proEq.importProfile(importCode)
        image = scene.render(t)
        t += 16_000_000L
        image = scene.render(t) // the page notices the import and starts its clock here
        val after = if (eqImport == "mid") 70L else 900L
        t += after * 1_000_000L
        image = scene.render(t)
    }
    out.parentFile?.mkdirs()
    out.writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes)
    println("wrote ${out.path}")
    scene.close()
    model.stop()
    exitProcess(0)
}

/** Presses the first thing on the page (or in an open menu) whose text or description is [words]. */
private fun ImageComposeScene.press(words: String) {
    fun find(n: SemanticsNode): SemanticsNode? {
        val said = n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
        if (words in said && n.config.getOrNull(SemanticsActions.OnClick) != null) return n
        return n.children.firstNotNullOfOrNull(::find)
    }
    val node = semanticsOwners.firstNotNullOfOrNull { find(it.rootSemanticsNode) } ?: error("nothing to press says \"$words\"")
    node.config.getOrNull(SemanticsActions.OnClick)?.action?.invoke()
}

/** Made-up uploaders: their public owner tags (32 hex characters each), as the library sends them. */
private const val OWNER_AROHA = "3f9a1c0d7b2e4a65c8d1e0f3a4b5c6d7"
private const val OWNER_SAM = "9c4e2b7a1d5f08364ae9c1b2d3e4f5a6"

/**
 * A made-up library: a few profiles for the Bose headphones the demo shows and a few for others, with nicknames, tags, a profile that
 * has three versions, and one the person has hidden for themselves.
 */
private fun sampleLibrary(): List<LibraryProfile> {
    fun code(name: String, maker: String, model: String, preamp: Double, vararg bands: ParametricBand) =
        EqProfile(name, RURU_VERSION, maker, model, EqProfileCurve.Parametric(preamp, bands.toList())).toCode()
    fun profile(
        id: String, title: String, maker: String, model: String, votes: Int, source: String, credit: String?, note: String?, code: String,
        name: String? = null, tags: List<String> = emptyList(), version: Int = 1, versions: Int = 1, owner: String? = null, created: String = "2026-11-12",
    ) = LibraryProfile(id, title, maker, model, null, note, votes, source, credit, code, created, name, tags, version, versions, created, owner)
    return listOf(
        profile("b1", "Harman target", "Bose", "QuietComfort Ultra Headphones", 482, "autoeq", "oratory1990", "Closest to the Harman 2018 target.",
            code("Harman target", "Bose", "QuietComfort Ultra Headphones", -4.5, ParametricBand(80.0, 4.5, 0.7, FilterType.LOW_SHELF), ParametricBand(2800.0, 2.5, 1.5), ParametricBand(8000.0, -3.0, 2.0)),
            tags = listOf("neutral")),
        profile("b2", "Warm evening", "Bose", "QuietComfort Ultra Headphones", 213, "community", null, "Softer treble for late listening.",
            code("Warm evening", "Bose", "QuietComfort Ultra Headphones", -3.0, ParametricBand(100.0, 3.0, 0.8, FilterType.LOW_SHELF), ParametricBand(6000.0, -4.0, 1.2), ParametricBand(12000.0, -2.5, 0.7, FilterType.HIGH_SHELF)),
            name = "Aroha", tags = listOf("warm", "vocals"), version = 3, versions = 3, owner = OWNER_AROHA, created = "2026-11-30"),
        profile("b3", "Podcast clear", "Bose", "QuietComfort Ultra Headphones", 96, "community", null, null,
            code("Podcast clear", "Bose", "QuietComfort Ultra Headphones", -2.0, ParametricBand(150.0, -3.0, 0.9, FilterType.LOW_SHELF), ParametricBand(2500.0, 2.0, 1.1)),
            tags = listOf("podcasts")),
        profile("b4", "Bass, but tidy", "Bose", "QuietComfort Ultra Headphones", 58, "community", null, "Weight in the low end without the boom.",
            code("Bass, but tidy", "Bose", "QuietComfort Ultra Headphones", -4.0, ParametricBand(70.0, 5.0, 0.8, FilterType.LOW_SHELF), ParametricBand(250.0, -2.0, 1.0)),
            name = "Sam", tags = listOf("bass", "gaming"), owner = OWNER_SAM, created = "2026-12-01"),
        profile("b5", "Far too much bass", "Bose", "QuietComfort Ultra Headphones", 4, "community", null, null,
            code("Far too much bass", "Bose", "QuietComfort Ultra Headphones", -8.0, ParametricBand(60.0, 9.0, 0.7, FilterType.LOW_SHELF)),
            name = "Sam", tags = listOf("bass"), owner = OWNER_SAM, created = "2026-11-20"),
        profile("s1", "Neutral", "Sony", "WH-1000XM5", 640, "autoeq", "oratory1990", null,
            code("Neutral", "Sony", "WH-1000XM5", -5.5, ParametricBand(60.0, 5.0, 0.7, FilterType.LOW_SHELF), ParametricBand(3500.0, 3.5, 1.6), ParametricBand(10000.0, -2.0, 0.7, FilterType.HIGH_SHELF)),
            tags = listOf("neutral")),
    )
}

/** The earlier versions of "Warm evening" (newest first, below the latest). */
private fun sampleVersions(): Map<String, List<LibraryVersion>> {
    fun code(name: String, bass: Double) =
        EqProfile(name, RURU_VERSION, "Bose", "QuietComfort Ultra Headphones", EqProfileCurve.Parametric(-3.0, listOf(ParametricBand(100.0, bass, 0.8, FilterType.LOW_SHELF), ParametricBand(6000.0, -3.0, 1.2)))).toCode()
    return mapOf("b2" to listOf(LibraryVersion(2, code("Warm evening", 2.0), "2026-11-21T09:30:00Z"), LibraryVersion(1, code("Warm evening", 1.0), "2026-11-12T20:05:00Z")))
}

/** An updater frozen in one state, to draw that state of the card. */
private class StillUpdates(state: UpdateState) : Updates {
    override val state: StateFlow<UpdateState> = MutableStateFlow(state)
    override fun check() = Unit
    override fun installAndRestart() = Unit
    override fun dismiss() = Unit
}

/** A square of soft colour with a circle in it, as a PNG: stands in for a cover. */
private fun demoCover(): ByteArray {
    val size = 256
    val image = BufferedImage(size, size, BufferedImage.TYPE_INT_RGB)
    val g = image.createGraphics()
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
    g.paint = GradientPaint(0f, 0f, Color(0x2F4B6E), size.toFloat(), size.toFloat(), Color(0xE0A458))
    g.fillRect(0, 0, size, size)
    g.color = Color(255, 255, 255, 70)
    g.fillOval(60, 60, 136, 136)
    g.dispose()
    return ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()
}

/** A made-up record for a picture: a battery that lasts less since an update that took two things away. */
private fun sampleRecord() = PairRecord(
    since = "2026-10-04",
    look = PairLook("10.12.3", setOf(Feature.BATTERY, Feature.MODES, Feature.NOISE), emptyMap()),
    months = listOf(
        MonthOfUse("8.2.20", "2026-10", BatteryUse(140, 1_760)),
        MonthOfUse("10.12.3", "2026-12", BatteryUse(120, 1_220)),
    ),
    changes = listOf(FirmwareChange("2026-12-02", "8.2.20", "10.12.3", lost = setOf(Feature.VOICE_PROMPTS), gained = emptySet(), changed = setOf(Feature.AUTO_OFF, Feature.SELF_VOICE))),
)
