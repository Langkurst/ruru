package io.github.langkurst.ruru.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.semantics.heading
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import io.github.langkurst.ruru.app.AppModel
import io.github.langkurst.ruru.app.AppState
import io.github.langkurst.ruru.app.ConnectionReport
import io.github.langkurst.ruru.app.HeadphoneNaming
import io.github.langkurst.ruru.app.PairingRequests
import io.github.langkurst.ruru.app.DeskPage
import io.github.langkurst.ruru.app.HeadsetController
import io.github.langkurst.ruru.app.Phase
import io.github.langkurst.ruru.app.PhoneTab
import io.github.langkurst.ruru.app.FEEDBACK_URL
import io.github.langkurst.ruru.app.SUPPORT_URL
import io.github.langkurst.ruru.app.UpdateState
import io.github.langkurst.ruru.app.Updates
import io.github.langkurst.ruru.app.WebsiteUpdates
import io.github.langkurst.ruru.core.ControlCategory
import io.github.langkurst.ruru.core.HeadphoneEq
import io.github.langkurst.ruru.core.HeadphoneState
import io.github.langkurst.ruru.core.ListeningMode
import io.github.langkurst.ruru.core.NoiseSettings
import io.github.langkurst.ruru.core.Sidetone
import io.github.langkurst.ruru.core.SpatialAudio
import io.github.langkurst.ruru.app.supportNoteKey
import io.github.langkurst.ruru.link.Words
import io.github.langkurst.ruru.protocol.bose.AutoOffOptions
import io.github.langkurst.ruru.ui.res.*
import io.github.langkurst.ruru.ui.pages.NavIcon
import io.github.langkurst.ruru.ui.pages.NavIconView
import io.github.langkurst.ruru.ui.pages.BottomBar
import io.github.langkurst.ruru.app.eq.ProEqModel
import io.github.langkurst.ruru.app.settings.BackupModel
import io.github.langkurst.ruru.app.night.NightRunner
import io.github.langkurst.ruru.app.sleep.SleepModel
import io.github.langkurst.ruru.ui.pages.LocalBackup
import io.github.langkurst.ruru.ui.pages.LocalNight
import io.github.langkurst.ruru.ui.pages.LocalSleep
import io.github.langkurst.ruru.ui.pages.EqNotPossibleNote
import io.github.langkurst.ruru.ui.pages.DeviceProfileRow
import io.github.langkurst.ruru.ui.pages.ProfileIdentity
import io.github.langkurst.ruru.ui.pages.profileIdentity
import io.github.langkurst.ruru.ui.pages.EqualiserPage
import io.github.langkurst.ruru.ui.pages.LocalProEq
import io.github.langkurst.ruru.ui.pages.LocalFileDrop
import io.github.langkurst.ruru.ui.pages.LocalLibrary
import io.github.langkurst.ruru.ui.pages.LocalProfilePrompter
import io.github.langkurst.ruru.ui.pages.LibraryLinkCard
import io.github.langkurst.ruru.ui.pages.LibraryPageHost
import io.github.langkurst.ruru.ui.pages.LocalHeadphoneTest
import io.github.langkurst.ruru.ui.pages.LocalOpenLibrary
import io.github.langkurst.ruru.ui.pages.LocalOpenTest
import io.github.langkurst.ruru.ui.pages.hasTest
import io.github.langkurst.ruru.ui.pages.ProfilePromptOverlay
import io.github.langkurst.ruru.ui.pages.profileIdentity
import io.github.langkurst.ruru.app.eq.FileDropState
import io.github.langkurst.ruru.app.eq.LibraryModel
import io.github.langkurst.ruru.app.eq.createHeadphoneTest
import io.github.langkurst.ruru.app.eq.ProfilePrompt
import io.github.langkurst.ruru.app.eq.ProfilePrompter
import io.github.langkurst.ruru.ui.pages.LocalSystemKind
import io.github.langkurst.ruru.ui.pages.MorePage
import io.github.langkurst.ruru.ui.pages.PageAvailability
import io.github.langkurst.ruru.ui.pages.SleepPage
import io.github.langkurst.ruru.ui.pages.SystemKind
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** A switch only some platforms have, such as "Start with Windows". */
class PlatformSwitch(
    val label: StringResource,
    val hint: StringResource?,
    val isOn: () -> Boolean,
    val set: (Boolean) -> Unit,
    /** [START_AT_SIGN_IN] for the switch that starts Ruru when the person signs in; the Night page shows that one too. */
    val id: String? = null,
    /** True when [isOn] or [set] starts a program (reg.exe): they are then run off the UI thread and the switch shows off until [isOn] answers. */
    val slow: Boolean = false,
) {
    companion object {
        const val START_AT_SIGN_IN = "start-at-sign-in"
    }
}

/**
 * The whole app. From 880dp wide it is the sidebar and its pages; narrower (phones, narrow windows) it is
 * one scrolling column per tab of the bottom bar. [updates] runs the Check for updates button; left out,
 * the button opens the download page in the browser (phones). [pages] says which pages have content
 * (docs/DESIGN.md, "Pages"); left out, it is what this build ships on the model's system.
 */
@Composable
fun RuruScreen(
    model: AppModel,
    appVersion: String,
    modifier: Modifier = Modifier,
    extras: List<PlatformSwitch> = emptyList(),
    updates: Updates? = null,
    pages: PageAvailability? = null,
    proEq: ProEqModel? = null,
    night: NightRunner? = null,
    pairing: PairingRequests = PairingRequests.shared,
    sleep: SleepModel? = null,
    /** Saves and restores the settings; left out where the system has no file dialogs (the iPhone), and the Backup panel is left out too. */
    backup: BackupModel? = null,
    /** The profile library, on a system that can fetch it (a computer). Left out, Browse opens the library page in the browser. */
    library: LibraryModel? = null,
    /** Where profiles arrive from outside (files, links, drops, the library) to be shown on the "Add this profile?" card. */
    profiles: ProfilePrompter = ProfilePrompter.shared,
    /** What is being dragged over the window, on a computer. */
    drops: FileDropState? = null,
) {
    val controller by model.controller.collectAsState()
    val system = SystemKind.of(model.platformName)
    val available = pages ?: remember(model, proEq, night, sleep) { PageAvailability(system = system, hasProEq = proEq != null, hasNightRunner = night != null, hasSleep = sleep != null) }
    val state by controller.state.collectAsState()
    val c = Ruru.colors
    val browser = LocalUriHandler.current
    val updater = updates ?: remember(appVersion) { WebsiteUpdates(appVersion) { runCatching { browser.openUri(it) }.isSuccess } }
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    val copyReport = { clipboard.setText(AnnotatedString(ConnectionReport.build(state, appVersion))) }
    // The page colour goes on before the caller's modifier, so it also fills the strips behind a
    // phone's status and navigation bars that the safe-area padding in [modifier] leaves.
    val identity = if (state.phase == Phase.Connected) profileIdentity(state.headset) else null
    // The library narrows to the connected headphones; this only tells it which they are and asks for nothing.
    LaunchedEffect(library, identity) { library?.setHeadphones(identity?.maker, identity?.model) }
    val prompt by profiles.state.collectAsState()
    val addProfile: (ProfilePrompt.Ready) -> Unit = { ready ->
        when {
            proEq != null -> {
                proEq.addProfile(ready.safe.profile)
                // Show the person where it went: the Equaliser page eases to the new sound and says "Imported".
                if (available.shows(DeskPage.Equaliser)) {
                    model.page.value = DeskPage.Equaliser
                    model.tab.value = PhoneTab.Sound
                }
            }
            state.headset.eq != null -> {
                val range = state.headset.eqRange ?: -10..10
                val (bass, mid, treble) = ready.original.deviceValues()
                controller.setEq(HeadphoneEq(bass.coerceIn(range), mid.coerceIn(range), treble.coerceIn(range)))
            }
        }
        profiles.confirmed(ready)
        profiles.dismiss()
    }
    // The Library page is a row in the sidebar (or a card on the phone's Sound tab); the Equaliser page's link goes to it too.
    val openLibrary: (() -> Unit)? = if (library == null) null else model::openLibrary
    val owlReactions = remember { OwlReactions() }
    // Test my headphones. It follows the connection so a test that was cut short is undone, and it sends nothing until Send is pressed.
    val givenTest = LocalHeadphoneTest.current
    val test = givenTest ?: remember(controller, appVersion) { createHeadphoneTest(controller, appVersion) }
    DisposableEffect(test) {
        test.watch()
        onDispose { if (givenTest == null) test.close() }
    }
    // A press of Test my headphones on another page is the test's first press: it goes to the panel and the look starts there.
    val goToTest = remember(model, test) { { model.openTools(); test.open() } }
    val openTest: (() -> Unit)? = if (available.shows(DeskPage.Tools) && state.phase == Phase.Connected && hasTest(state.headset)) goToTest else null
    CompositionLocalProvider(LocalHeadphoneTest provides test, LocalOpenTest provides openTest, LocalOwlReactions provides owlReactions, LocalOpenLibrary provides openLibrary, LocalProEq provides proEq, LocalNight provides night, LocalSleep provides sleep, LocalBackup provides backup, LocalSystemKind provides available.system, LocalLibrary provides library, LocalProfilePrompter provides profiles, LocalFileDrop provides drops) {
    BoxWithConstraints(Modifier.fillMaxSize().background(c.night).then(modifier)) {
        if (maxWidth >= DeskMinWidth) {
            // A computer window: sidebar and pages, as in docs/DESIGN.md.
            CompositionLocalProvider(LocalDesk provides true) {
                DeskLayout(model, state, controller, appVersion, extras, updater, copyReport, available)
            }
        } else {
            // A phone or a narrow window: one scrolling column for the tab chosen in the bottom bar.
            val tabs = available.phoneTabs()
            val chosen by model.tab.collectAsState()
            // The Library page has no tab of its own: the Sound tab's card opens it, and Sound stays lit while it is open.
            val tab = if (chosen in tabs || (chosen == PhoneTab.Library && library != null)) chosen else PhoneTab.Headphones
            // Every tab is a column of flat sections (the pane look of the computer pages), with hairlines the width of the screen between them.
            CompositionLocalProvider(LocalPaneWidth provides maxWidth, LocalPanelStyle provides PanelStyle.Section) {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    // Each tab starts at its top: the scroll position is not carried from one to the next.
                    key(tab) {
                        if (tab == PhoneTab.Library) {
                            // Its list scrolls by itself (a lazy list), so this column does not.
                            Column(Modifier.fillMaxSize()) {
                                LibraryPageHost(state, controller, onBack = model::leaveLibrary)
                            }
                        } else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                            when (tab) {
                                PhoneTab.Headphones -> {
                                    val change = remember { ModeChange() }
                                    val waiting = change.pending?.let { i -> state.headset.modes.firstOrNull { it.index == i } }?.let { modeName(it) }
                                    // The header under it already says "Connected", so the strip leaves the connected tick out here and says it once.
                                    StatusStrip(state, waiting, connectedTick = false)
                                    Header(state, copyReport)
                                    state.message?.let { Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) { MessageBar(it.text(), controller::dismissMessage) } }
                                    if (state.phase == Phase.Connected) Connected(state, controller, change) else NotConnected(state, controller, model)
                                }
                                PhoneTab.Sound -> {
                                    EqualiserPage(state, controller, top = if (library != null && available.shows(DeskPage.Library)) ({ LibraryLinkCard(model::openLibrary) }) else null)
                                }
                                PhoneTab.Sleep -> SleepPage(state, controller)
                                PhoneTab.More -> MorePage(model, state, controller, appVersion, extras, updater, copyReport, showNight = available.shows(DeskPage.Night))
                                PhoneTab.Library -> Unit
                            }
                            Spacer(Modifier.height(24.dp))
                        }
                    }
                }
                // The Headphones tab already opens with the full Now playing card, so the slim player is for the other tabs.
                if (state.phase == Phase.Connected && tab != PhoneTab.Headphones) PlayerBar(state.headset, controller)
                if (tabs.size > 1) BottomBar(tabs, if (tab == PhoneTab.Library) PhoneTab.Sound else tab) { model.tab.value = it }
            }
            }
        }
        // The library is asked once when the Library page comes up and let go of when it goes, not when the window crosses the width where
        // the layout changes (that rebuilds the page but is not the person opening it again).
        if (library != null) {
            val pageNow by model.page.collectAsState()
            val tabNow by model.tab.collectAsState()
            val wide = maxWidth >= DeskMinWidth
            val here = if (wide) pageNow == DeskPage.Library else tabNow == PhoneTab.Library
            var libraryOpen by remember { mutableStateOf(here) }
            var layoutWide by remember { mutableStateOf(wide) }
            LaunchedEffect(here, wide) {
                if (wide == layoutWide) {
                    libraryOpen = here
                } else {
                    // The window crossed the width where the layout changes: carry "on the Library page" over to the other layout's page or
                    // tab, and keep the library as it is (this is not the person opening or leaving the page).
                    layoutWide = wide
                    model.carryLibraryTo(wide)
                }
            }
            val openNow = libraryOpen
            DisposableEffect(library, openNow) {
                if (openNow) library.open()
                onDispose { if (openNow) library.close() }
            }
        }
        PairingOverlay(pairing)
        ProfilePromptOverlay(prompt, canAdd = proEq != null || state.headset.eq != null, deviceOnly = proEq == null, onAdd = addProfile, onCancel = profiles::dismiss)
    }
    }
}

/**
 * What the headphones are called as the key for settings kept per headset (the equaliser presets): the system's own name, as it has always been.
 * What to show is [headphoneName].
 */
internal fun deviceName(state: AppState): String {
    val h = state.headset
    return h.info?.customName?.takeIf { it.isNotBlank() }
        ?: h.connection.deviceName
        ?: (state.phase as? Phase.Connecting)?.name
        ?: "Ruru"
}

/** The one line under the name. [connected] is what to say when the headphones are connected. */
@Composable
internal fun statusLine(state: AppState, connected: String): String = when (state.phase) {
    Phase.Connected -> connected
    is Phase.Connecting -> stringResource(Res.string.header_connecting)
    is Phase.Failed -> stringResource(Res.string.header_not_connected)
    is Phase.NoHeadset -> stringResource(Res.string.header_not_connected)
    Phase.Starting -> stringResource(Res.string.header_looking)
    Phase.Unsupported -> stringResource(Res.string.header_demo_available)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Header(state: AppState, onCopyReport: () -> Unit) {
    val c = Ruru.colors
    val t = Ruru.type
    val h = state.headset
    val tier = supportTier(state)
    var supportOpen by remember { mutableStateOf(false) }
    val name = headphoneName(state)
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 16.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            DeviceOwl(36.dp, state)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                // As short as it reads well ("Bose QC Ultra"); the accessible name is the full one.
                Txt(
                    headphoneShortName(state),
                    t.title.copy(fontSize = 17.sp, lineHeight = 22.sp),
                    c.ink,
                    Modifier.semantics { contentDescription = name; heading() },
                    maxLines = 2,
                )
                // STATUS over its value; the chips follow the value on the same line and wrap under it when the line is long. (A LAST SEEN beside it waits until Ruru records the time.)
                StatusStamp(state, Modifier.padding(top = 4.dp)) {
                    if (state.phase == Phase.Connected && showMicChip(h)) MicChip()
                    if (tier != null) SupportChip(tier, supportOpen, { supportOpen = !supportOpen })
                }
            }
        }
        if (tier != null && supportOpen) SupportNote(tier, onCopyReport, Modifier.padding(top = 12.dp))
        if (state.phase == Phase.Connected) h.batteryPercent?.let {
            Spacer(Modifier.height(14.dp))
            Battery(it, h.isCharging == true, minutesLeft(h))
        }
    }
}

/**
 * Battery on one line, as the sidebar has it: the word in ink-3, a 3dp bar, the figure in mono, then the time left when the
 * headphones give it. A screen reader hears the whole battery sentence once.
 */
@Composable
private fun Battery(percent: Int, charging: Boolean, minutesLeft: Int?) {
    val c = Ruru.colors
    val low = percent <= 15 && !charging
    val full = stringResource(if (charging) Res.string.battery_percent_charging else Res.string.battery_percent, percent)
    Row(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = full },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Measured last (weight), so on a narrow phone the label is what gets cut short, never the bar or the figure.
        Txt(batteryLabel(full, percent), Ruru.type.small, if (low) c.alarm else c.ink3, Modifier.weight(1f, fill = false), maxLines = 1)
        Spacer(Modifier.width(10.dp))
        Box(Modifier.width(72.dp).height(3.dp).clip(RoundedCornerShape(2.dp)).background(c.lineSoft)) {
            Box(Modifier.width(72.dp * (percent.coerceIn(0, 100) / 100f)).height(3.dp).clip(RoundedCornerShape(2.dp)).background(if (low) c.alarm else c.ink2))
        }
        Spacer(Modifier.width(10.dp))
        Txt("$percent%", Ruru.type.mono, if (low) c.alarm else c.ink2, maxLines = 1)
        if (minutesLeft != null) {
            Spacer(Modifier.width(10.dp))
            Txt(hoursLeftText(minutesLeft), Ruru.type.small, c.ink3, maxLines = 1)
        }
    }
}

@Composable
internal fun MessageBar(text: String, onDismiss: () -> Unit) {
    val c = Ruru.colors
    val shape = Shapes.Panel
    Row(
        Modifier.fillMaxWidth().clip(shape).background(c.bough).border(1.dp, c.alarm.copy(alpha = 0.5f), shape).padding(horizontal = 16.dp, vertical = 10.dp)
            .semantics { liveRegion = LiveRegionMode.Polite }, // screen readers announce it when it appears
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Txt(text, Ruru.type.body, c.ink, Modifier.weight(1f).padding(end = 12.dp))
        QuietButton(stringResource(Res.string.action_ok), onDismiss)
    }
}

/** The title and the sentence for a state with no headphones to control. */
@Composable
internal fun notConnectedWords(state: AppState): Pair<String, String> {
    val phone = state.platformName == "Android" || state.platformName == "iPhone"
    return when (val p = state.phase) {
        Phase.Starting -> stringResource(Res.string.starting_title) to stringResource(
            when {
                state.platformName == "iPhone" -> Res.string.starting_body_iphone
                phone -> Res.string.starting_body_phone
                else -> Res.string.starting_body_computer
            },
        )
        is Phase.NoHeadset -> if (p.blocked != null) {
            stringResource(Res.string.blocked_title) to p.blocked.text()
        } else if (state.platformName == "iPhone") {
            // The iPhone finds headphones over Bluetooth LE, not from the paired list.
            stringResource(Res.string.none_found_title) to stringResource(Res.string.none_found_body_iphone)
        } else {
            // Close the other app, pair, wake: the checklist under the title shows the three causes.
            stringResource(Res.string.firstrun_title) to stringResource(Res.string.firstrun_sub)
        }
        is Phase.Connecting -> stringResource(Res.string.connecting_title, HeadphoneNaming.sentenceName(p.name)) to stringResource(
            if (state.platformName == "iPhone") Res.string.connecting_body_iphone else Res.string.connecting_body,
        )
        is Phase.Failed -> stringResource(Res.string.failed_title, HeadphoneNaming.sentenceName(p.name)) to p.reason.text()
        Phase.Unsupported -> stringResource(Res.string.unsupported_title) to stringResource(Res.string.unsupported_body)
        Phase.Connected -> "" to ""
    }
}

/** Try again and Try the demo, for the states where they make sense. */
@Composable
internal fun NotConnectedButtons(state: AppState, controller: HeadsetController, model: AppModel) {
    ButtonRow {
        if (state.phase !is Phase.Unsupported && state.phase !is Phase.Connecting) QuietButton(stringResource(Res.string.action_try_again), controller::retryNow)
        if (!state.demo) QuietButton(stringResource(Res.string.action_try_demo), { model.setDemo(true) })
    }
}

@Composable
private fun NotConnected(state: AppState, controller: HeadsetController, model: AppModel) {
    val c = Ruru.colors
    val (title, body) = notConnectedWords(state)
    Panel(null) {
        Txt(title, Ruru.type.bodyMedium, c.ink)
        Spacer(Modifier.height(4.dp))
        Txt(body, Ruru.type.body, c.ink2)
        Spacer(Modifier.height(12.dp))
        if (showsFirstRunChecklist(state)) {
            Spacer(Modifier.height(12.dp))
            FirstRunChecklist(state)
        }
        Spacer(Modifier.height(12.dp))
        NotConnectedButtons(state, controller, model)
    }
}

@Composable
private fun Connected(state: AppState, controller: HeadsetController, change: ModeChange) {
    val h = state.headset
    val caps = h.capabilities
    // Ruru on the dial, as on a computer's Sound page. Low enough that the player under it still shows on a small phone.
    val noise = h.noise?.takeIf { caps.noiseCancelling }
    if (noise != null || hasVolume(h)) DialCard(state, noise, controller, Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp).height(330.dp))
    NowPlayingSection(h, controller)
    if (caps.listeningModes && h.modes.isNotEmpty()) ModesPanel(h, controller, change = change)
    if (caps.noiseCancelling && h.noise != null) NoisePanel(h, h.noise!!, controller)
    h.eq?.let { EqPanel(it, h.eqRange ?: -10..10, controller, identity = profileIdentity(h)) }
    BrandControlsPanel(h, ControlCategory.SOUND, controller)
}

/** Whether the headphones offer more than one thing for the shortcut button to do. */
internal fun hasShortcutChoices(h: HeadphoneState) = (h.shortcutButton?.supportedActions?.size ?: 0) > 1

@Composable
internal fun ShortcutPanel(h: HeadphoneState, controller: HeadsetController, modifier: Modifier = Modifier) {
    val button = h.shortcutButton ?: return
    if (button.supportedActions.size <= 1) return
    Panel(stringResource(Res.string.panel_shortcut), modifier) {
        ChoiceRow(
            label = buttonEventResource(button.eventLabel)?.let { stringResource(it) } ?: button.eventLabel ?: stringResource(Res.string.shortcut_press),
            options = button.supportedActions.map { it to stringResource(it.resource()) },
            selected = button.action,
            onSelect = controller::setShortcut,
        )
    }
}

/** Whether the Sound page has anything on it. */
internal fun hasSound(h: HeadphoneState): Boolean {
    val caps = h.capabilities
    return (caps.listeningModes && h.modes.isNotEmpty()) || (caps.noiseCancelling && h.noise != null) || h.eq != null || hasNowPlaying(h) || hasBrandSound(h)
}

internal fun ListeningMode.isEmptySlot() = !isPreset && (!isConfigured || name.isBlank())

@Composable
internal fun ModesPanel(h: HeadphoneState, controller: HeadsetController, modifier: Modifier = Modifier, change: ModeChange = remember { ModeChange() }) {
    val c = Ruru.colors
    val shown = h.modes.filter { !it.isEmptySlot() || it.index == h.currentModeIndex }
    val freeSlot = h.modes.firstOrNull { it.isEditable && it.isEmptySlot() }
    val current = h.modes.firstOrNull { it.index == h.currentModeIndex }
    var adding by remember { mutableStateOf(false) }
    var confirmRemove by remember(h.currentModeIndex) { mutableStateOf(false) }
    val pendingMode = change.pending?.let { i -> h.modes.firstOrNull { it.index == i } }
    change.Watch(h.currentModeIndex, pendingMode?.let { modeName(it) })
    Panel(stringResource(Res.string.panel_modes), modifier.animateContentSize(moveSpec())) {
        // The same two groups and two-line rows as the Sound page's list pane. The rows reach 10dp past the section's text edge, so their glyphs line up with it.
        Column(Modifier.fillMaxWidth().bleed(10.dp)) {
            val builtIn = shown.filter { it.isPreset }
            val yours = shown.filter { !it.isPreset }
            if (builtIn.isNotEmpty()) {
                ModeGroupLabel(stringResource(Res.string.sound_group_built_in), builtIn.size)
                ModeRows(builtIn, h.currentModeIndex, change, controller, h.capabilities.favoriteModes, inset = 0.dp)
            }
            if (yours.isNotEmpty()) {
                ModeGroupLabel(stringResource(Res.string.sound_group_yours), yours.size)
                ModeRows(yours, h.currentModeIndex, change, controller, h.capabilities.favoriteModes, inset = 0.dp)
            }
        }
        change.confirmed?.let {
            Spacer(Modifier.height(10.dp))
            ActivityLine(stringResource(Res.string.mode_confirmed, it.name), stringResource(Res.string.seconds_short, secondsText(it.millis, stringResource(Res.string.transfer_decimal))))
        }
        if (adding && freeSlot != null) {
            Spacer(Modifier.height(8.dp))
            NewModeEditor(onSave = { name ->
                controller.saveMode(freeSlot.index, name, h.noise ?: NoiseSettings())
                adding = false
            }, onCancel = { adding = false })
        } else if (confirmRemove && current != null) {
            Spacer(Modifier.height(8.dp))
            Txt(stringResource(Res.string.modes_remove_confirm, current.name), Ruru.type.body, c.ink2)
            Spacer(Modifier.height(8.dp))
            ButtonRow {
                QuietButton(stringResource(Res.string.action_remove), { controller.removeMode(current.index); confirmRemove = false }, small = true, danger = true)
                QuietButton(stringResource(Res.string.action_cancel), { confirmRemove = false }, small = true)
            }
        } else if (h.capabilities.editableModes) {
            Spacer(Modifier.height(4.dp))
            ButtonRow {
                if (freeSlot != null) QuietButton(stringResource(Res.string.sound_add_mode_short), { adding = true }, small = true)
                if (current != null && !current.isPreset && current.isEditable) QuietButton(stringResource(Res.string.modes_remove_named, current.name), { confirmRemove = true }, small = true, onHold = { controller.removeMode(current.index); confirmRemove = false })
            }
        }
    }
}

/** A group's name inside the Listening mode section: small sentence-case ink-3 with its count in mono, under the section's own uppercase heading. */
@Composable
private fun ModeGroupLabel(text: String, count: Int) {
    val c = Ruru.colors
    Row(Modifier.padding(start = 10.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Txt(text, Ruru.type.small, c.ink3)
        Spacer(Modifier.width(6.dp))
        Txt(count.toString(), Ruru.type.monoSmall, c.ink3)
    }
}

@Composable
internal fun modeName(mode: ListeningMode): String = mode.name.ifBlank { stringResource(Res.string.modes_fallback_name, mode.index + 1) }

@Composable
internal fun modeSummary(mode: ListeningMode): String {
    val s = mode.settings ?: return ""
    val parts = buildList {
        add(stringResource(Res.string.modes_summary_noise, s.cancellingLevel))
        if (s.windBlock) add(stringResource(Res.string.noise_wind_block))
        if (s.spatialAudio != SpatialAudio.OFF) add(stringResource(Res.string.modes_summary_immersive))
    }
    return parts.joinToString(stringResource(Res.string.list_separator))
}

@Composable
internal fun NewModeEditor(onSave: (String) -> Unit, onCancel: () -> Unit) {
    val c = Ruru.colors
    var name by remember { mutableStateOf("") }
    val shape = Shapes.Row
    val focus = remember { FocusRequester() }
    val fieldLabel = stringResource(Res.string.modes_new_label)
    fun save() { if (name.isNotBlank()) onSave(name.trim()) }
    // Typing can start straight away; Enter saves and Escape cancels, as in any small form.
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Txt(stringResource(Res.string.modes_new_hint), Ruru.type.small, c.ink3)
    Spacer(Modifier.height(6.dp))
    BasicTextField(
        value = name,
        onValueChange = { if (it.length <= 24) name = it },
        singleLine = true,
        textStyle = Ruru.type.body.copy(color = c.ink),
        cursorBrush = SolidColor(c.ink),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { save() }),
        modifier = Modifier
            .fillMaxWidth()
            .focusRequester(focus)
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (e.key) {
                    Key.Enter, Key.NumPadEnter -> { save(); true }
                    Key.Escape -> { onCancel(); true }
                    else -> false
                }
            }
            .semantics { contentDescription = fieldLabel },
        decorationBox = { field ->
            Box(Modifier.fillMaxWidth().clip(shape).background(c.night).border(1.dp, c.line, shape).padding(horizontal = 12.dp, vertical = 9.dp)) {
                if (name.isEmpty()) Txt(stringResource(Res.string.modes_new_placeholder), Ruru.type.body, c.ink3)
                field()
            }
        },
    )
    Spacer(Modifier.height(8.dp))
    ButtonRow {
        QuietButton(stringResource(Res.string.action_save), { save() }, enabled = name.isNotBlank())
        QuietButton(stringResource(Res.string.action_cancel), onCancel)
    }
}

/** One plain line under a control row saying what the control does: 12sp, ink-3. */
@Composable
internal fun ExplainLine(text: String, modifier: Modifier = Modifier) {
    Txt(text, Ruru.type.small, Ruru.colors.ink3, modifier.fillMaxWidth().padding(bottom = 6.dp), maxLines = 3)
}

@Composable
internal fun NoisePanel(h: HeadphoneState, noise: NoiseSettings, controller: HeadsetController, modifier: Modifier = Modifier) {
    val c = Ruru.colors
    val caps = h.capabilities
    val active = h.modes.firstOrNull { it.index == h.currentModeIndex }
    val editable = caps.liveNoiseControl || (active != null && !active.isPreset && active.isEditable)
    var level by remember(noise.cancellingLevel) { mutableStateOf(noise.cancellingLevel) }
    val writing by controller.writes.collectAsState()
    val levelLabel = stringResource(Res.string.noise_cancelling_level)
    val onLabel = stringResource(Res.string.noise_cancelling_on)
    val windLabel = stringResource(Res.string.noise_wind_block)
    val immersiveLabel = stringResource(Res.string.noise_immersive)
    Panel(stringResource(Res.string.panel_noise), modifier) {
        if (LocalPanelStyle.current == PanelStyle.Section) {
            // A flat pane section (the wide Sound page): one control row each. The pane's header says "Can't be changed" for a built-in mode in the
            // list; whenever the controls are off and the header does not say it, the sentence under the rows does.
            ControlRow(stringResource(Res.string.noise_cancelling), figure = { ControlFigure("$level") }) {
                LevelSlider(
                    value = noise.cancellingLevel,
                    range = 0..10,
                    onPreview = { level = it },
                    onCommit = { controller.setNoise(noise.copy(cancellingLevel = it), live = true) },
                    live = true,
                    holdWhile = writing > 0,
                    chip = true,
                    label = levelLabel,
                    enabled = editable && (noise.ancEnabled || !caps.ancToggle),
                )
            }
            if (caps.ancToggle) ControlRow(onLabel) { Toggle(noise.ancEnabled, { controller.setNoise(noise.copy(ancEnabled = it)) }, onLabel, editable) }
            if (caps.windBlock) {
                ControlRow(windLabel) { Toggle(noise.windBlock, { controller.setNoise(noise.copy(windBlock = it)) }, windLabel, editable) }
                ExplainLine(stringResource(Res.string.noise_wind_explain))
            }
            if (caps.spatialAudio) {
                ControlRow(immersiveLabel) {
                    Segmented(SpatialAudio.entries.map { it to stringResource(it.resource()) }, noise.spatialAudio, { controller.setNoise(noise.copy(spatialAudio = it)) }, immersiveLabel, editable)
                }
                // A little room under the control: the pill is tall and the line is small.
                ExplainLine(stringResource(Res.string.noise_immersive_explain), Modifier.padding(top = 8.dp))
            }
            val headerSaysIt = LocalDesk.current && caps.listeningModes && h.modes.isNotEmpty() && active?.isPreset == true
            if (!editable && !headerSaysIt) {
                val activeName = active?.name?.ifBlank { null }
                Spacer(Modifier.height(6.dp))
                Txt(
                    if (activeName != null) stringResource(Res.string.noise_built_in_named, activeName) else stringResource(Res.string.noise_built_in_unnamed),
                    Ruru.type.small,
                    c.ink3,
                    Modifier.widthIn(max = HintMaxWidth),
                )
            }
            return@Panel
        }
        SettingRow(stringResource(Res.string.noise_cancelling), enabled = editable) { Txt("$level", Ruru.type.figure, if (editable) c.ink else c.ink3, Modifier.width(32.dp), maxLines = 1, align = TextAlign.End) }
        LevelSlider(
            value = noise.cancellingLevel,
            range = 0..10,
            onPreview = { level = it },
            onCommit = { controller.setNoise(noise.copy(cancellingLevel = it), live = true) },
            live = true,
            holdWhile = writing > 0,
            chip = true,
            label = levelLabel,
            enabled = editable && (noise.ancEnabled || !caps.ancToggle),
        )
        if (LocalDesk.current) {
            // The scale under the slider, as on the wide layout's mockup: both ends and the middle.
            Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp)) {
                listOf(0, 5, 10).forEachIndexed { i, mark ->
                    Txt("$mark", Ruru.type.monoSmall, c.ink4, Modifier.weight(1f), align = when (i) { 0 -> TextAlign.Start; 1 -> TextAlign.Center; else -> TextAlign.End })
                }
            }
        }
        if (caps.ancToggle) {
            SettingRow(onLabel, enabled = editable) {
                Toggle(noise.ancEnabled, { controller.setNoise(noise.copy(ancEnabled = it)) }, onLabel, editable)
            }
        }
        if (caps.windBlock) {
            SettingRow(windLabel, stringResource(Res.string.noise_wind_block_hint), enabled = editable) {
                Toggle(noise.windBlock, { controller.setNoise(noise.copy(windBlock = it)) }, windLabel, editable)
            }
        }
        if (caps.spatialAudio) {
            Spacer(Modifier.height(4.dp))
            Txt(immersiveLabel, Ruru.type.body, if (editable) c.ink else c.ink3)
            Spacer(Modifier.height(6.dp))
            Segmented(SpatialAudio.entries.map { it to stringResource(it.resource()) }, noise.spatialAudio, { controller.setNoise(noise.copy(spatialAudio = it)) }, immersiveLabel, editable)
            Spacer(Modifier.height(4.dp))
            ExplainLine(stringResource(Res.string.noise_immersive_explain))
        }
        if (!editable) {
            Spacer(Modifier.height(10.dp))
            val activeName = active?.name?.ifBlank { null }
            Txt(
                if (activeName != null) stringResource(Res.string.noise_built_in_named, activeName) else stringResource(Res.string.noise_built_in_unnamed),
                Ruru.type.small,
                c.ink3,
            )
        }
    }
}

private val EqSlidersMaxWidth = 480.dp

@Composable
internal fun EqPanel(
    eq: HeadphoneEq,
    range: IntRange,
    controller: HeadsetController,
    modifier: Modifier = Modifier,
    identity: ProfileIdentity? = null,
    /** In a flat pane section: opens the Equaliser page (null where that page is not listed, and the link is left out). */
    onOpenEqualiser: (() -> Unit)? = null,
) {
    val flat = LocalPanelStyle.current == PanelStyle.Section
    // Tap, Enter and a screen reader ask first; holding the button resets at once.
    var asking by remember { mutableStateOf(false) }
    val back = rememberFocusBack(asking && eq != HeadphoneEq())
    val trailing: (@Composable () -> Unit)? = if (!flat) null else ({
        if (asking && eq != HeadphoneEq()) {
            // The question takes the place of the link that was pressed, as it does on the Equaliser page.
            ConfirmAsk(stringResource(Res.string.eq_reset_ask), stringResource(Res.string.eq_reset_yes), { controller.setEq(HeadphoneEq()); asking = false }, { asking = false })
        } else Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            // The "Open" link is measured first and keeps its width; "Reset" gives way (and wraps) if a language makes the line too long.
            if (eq != HeadphoneEq()) Box(Modifier.weight(1f, fill = false)) { LinkText(stringResource(Res.string.eq_reset), onHold = { controller.setEq(HeadphoneEq()); asking = false }, modifier = Modifier.focusRequester(back)) { asking = true } }
            if (onOpenEqualiser != null) AccentLink(stringResource(Res.string.sound_open_eq), onOpenEqualiser)
        }
    })
    Panel(stringResource(Res.string.panel_equaliser), modifier, trailing = trailing) {
        if (flat) {
            EqBands(eq, range, controller)
        } else if (LocalDesk.current) {
            // Wide: the response curve and its reset on the left, the three sliders on the right.
            // The sliders stop growing at 480dp (a slider across a whole screen is hard to place); the curve takes the rest.
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val sliders = ((maxWidth - 32.dp) / 2).coerceAtMost(EqSlidersMaxWidth)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(32.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        EqCurve(eq, range, Modifier.fillMaxWidth().height(96.dp))
                        if (eq != HeadphoneEq()) {
                            Spacer(Modifier.height(10.dp))
                            ResetRow(asking, back, { asking = it }) { controller.setEq(HeadphoneEq()) }
                        }
                    }
                    Column(Modifier.width(sliders)) { EqBands(eq, range, controller) }
                }
            }
        } else {
            EqBands(eq, range, controller)
            if (eq != HeadphoneEq()) {
                Spacer(Modifier.height(8.dp))
                ResetRow(asking, back, { asking = it }) { controller.setEq(HeadphoneEq()) }
            }
        }
        EqNotPossibleNote()
        // Where there is no Pro EQ page (an iPhone, a Mac), the three values can still be shared as a code.
        if (LocalProEq.current == null) DeviceProfileRow(eq, range, controller, identity)
    }
}

/** The "Reset to flat" button row of a card panel; while the question is open it is the question, in the same place. */
@Composable
private fun ResetRow(asking: Boolean, back: FocusRequester, setAsking: (Boolean) -> Unit, reset: () -> Unit) {
    if (asking) {
        ConfirmAsk(stringResource(Res.string.eq_reset_ask), stringResource(Res.string.eq_reset_yes), { reset(); setAsking(false) }, { setAsking(false) })
    } else {
        ButtonRow { QuietButton(stringResource(Res.string.eq_reset), { setAsking(true) }, Modifier.focusRequester(back), small = true, onHold = { reset(); setAsking(false) }) }
    }
}

/** Bass, Mid and Treble: a name, a slider and the number. */
@Composable
private fun EqBands(eq: HeadphoneEq, range: IntRange, controller: HeadsetController) {
    val c = Ruru.colors
    val writing by controller.writes.collectAsState()
    val bands = listOf(
        stringResource(Res.string.eq_bass) to eq.bass,
        stringResource(Res.string.eq_mid) to eq.mid,
        stringResource(Res.string.eq_treble) to eq.treble,
    )
    bands.forEachIndexed { i, (name, value) ->
        var shown by remember(value) { mutableStateOf(value) }
        if (LocalPanelStyle.current == PanelStyle.Section) {
            ControlRow(name, figure = { ControlFigure(signed(shown)) }) {
                LevelSlider(
                    value = value,
                    range = range,
                    onPreview = { shown = it },
                    onCommit = { v -> controller.setEq(when (i) { 0 -> eq.copy(bass = v); 1 -> eq.copy(mid = v); else -> eq.copy(treble = v) }, live = true) },
                    live = true,
                    holdWhile = writing > 0,
                    label = name,
                )
            }
            return@forEachIndexed
        }
        Row(Modifier.fillMaxWidth().height(36.dp), verticalAlignment = Alignment.CenterVertically) {
            Txt(name, Ruru.type.body, c.ink, Modifier.width(60.dp))
            LevelSlider(
                value = value,
                range = range,
                onPreview = { shown = it },
                onCommit = { v -> controller.setEq(when (i) { 0 -> eq.copy(bass = v); 1 -> eq.copy(mid = v); else -> eq.copy(treble = v) }, live = true) },
                live = true,
                holdWhile = writing > 0,
                label = name,
                modifier = Modifier.weight(1f),
            )
            Txt(signed(shown), Ruru.type.figure, c.ink, Modifier.width(40.dp), maxLines = 1, align = TextAlign.End)
        }
    }
}

/** Whether the headphones have any of the settings the Settings panel shows. */
internal fun hasHeadphoneSettings(h: HeadphoneState) = h.sidetone != null || h.multipointEnabled != null || h.autoOffMinutes != null ||
    h.autoPlayPause != null || h.autoAnswer != null || h.voicePrompts != null || h.touchControlsEnabled != null

@Composable
internal fun SettingsPanel(h: HeadphoneState, controller: HeadsetController, modifier: Modifier = Modifier, title: String = stringResource(Res.string.panel_settings)) {
    // The maker's own general settings (Sony, Soundcore...) go in the same panel, under the ones every maker has.
    val brand = brandControls(h, ControlCategory.GENERAL)
    if (!hasHeadphoneSettings(h) && brand.isEmpty()) return
    val c = Ruru.colors
    val selfVoice = stringResource(Res.string.setting_self_voice)
    val multipoint = stringResource(Res.string.setting_multipoint)
    val autoPlayPause = stringResource(Res.string.setting_auto_play_pause)
    val autoAnswer = stringResource(Res.string.setting_auto_answer)
    val voicePrompts = stringResource(Res.string.setting_voice_prompts)
    val touchControls = stringResource(Res.string.setting_touch_controls)
    Panel(title, modifier) {
        h.sidetone?.let { level ->
            Txt(selfVoice, Ruru.type.body, c.ink)
            Txt(stringResource(Res.string.setting_self_voice_hint), Ruru.type.small, c.ink3)
            Spacer(Modifier.height(6.dp))
            Segmented(Sidetone.entries.map { it to stringResource(it.resource()) }, level, controller::setSidetone, selfVoice)
            Spacer(Modifier.height(6.dp))
        }
        h.multipointEnabled?.let { on ->
            SettingRow(multipoint, stringResource(Res.string.setting_multipoint_hint)) { Toggle(on, controller::setMultipoint, multipoint) }
        }
        h.autoOffMinutes?.let { minutes ->
            ChoiceRow(
                label = stringResource(Res.string.setting_auto_off),
                hint = stringResource(Res.string.setting_auto_off_hint),
                options = AutoOffOptions.MINUTES.map { it to autoOffLabel(it) },
                selected = minutes,
                onSelect = controller::setAutoOff,
            )
        }
        h.autoPlayPause?.let { on ->
            SettingRow(autoPlayPause, stringResource(Res.string.setting_auto_play_pause_hint)) { Toggle(on, controller::setAutoPlayPause, autoPlayPause) }
        }
        h.autoAnswer?.let { on ->
            SettingRow(autoAnswer, stringResource(Res.string.setting_auto_answer_hint)) { Toggle(on, controller::setAutoAnswer, autoAnswer) }
        }
        h.voicePrompts?.let { prompts ->
            SettingRow(voicePrompts, stringResource(Res.string.setting_voice_prompts_hint)) { Toggle(prompts.enabled, controller::setVoicePrompts, voicePrompts) }
        }
        // Only headphones that answer the touch setting have the row; the 1st Gen answers "not supported", so it has none.
        h.touchControlsEnabled?.let { on ->
            SettingRow(touchControls, stringResource(Res.string.setting_touch_controls_hint)) { Toggle(on, controller::setTouchControls, touchControls) }
        }
        if (brand.isNotEmpty()) {
            if (hasHeadphoneSettings(h)) Spacer(Modifier.height(4.dp))
            BrandRows(brand, controller)
        }
    }
}

@Composable
private fun autoOffLabel(minutes: Int): String = when {
    minutes == AutoOffOptions.NEVER -> stringResource(Res.string.setting_auto_off_never)
    minutes < 60 -> pluralStringResource(Res.plurals.setting_auto_off_minutes, minutes, minutes)
    else -> (minutes / 60).let { hours -> pluralStringResource(Res.plurals.setting_auto_off_hours, hours, hours) }
}

@Composable
internal fun AboutPanel(h: HeadphoneState, modifier: Modifier = Modifier) {
    val info = h.info ?: return
    val c = Ruru.colors
    Panel(stringResource(Res.string.panel_about), modifier) {
        InfoRow(stringResource(Res.string.about_model), info.modelName)
        // Firmware reads like "1.6.7+g6ebabd2"; the part after + is a build tag, kept for the report.
        InfoRow(stringResource(Res.string.about_firmware), info.firmwareVersion?.substringBefore('+'))
        InfoRow(stringResource(Res.string.about_protocol), info.bmapVersion?.let { "BMAP $it" })
        // "Tested" means the code has run on this model's real hardware; "verified" only that its
        // layout matches captures, which is not the same promise.
        h.capabilities.supportNote?.let {
            Spacer(Modifier.height(6.dp))
            Txt(supportNoteKey(it)?.let { key -> Words(key).text() } ?: it, Ruru.type.small, c.ink3)
        }
        if (!h.capabilities.tested) {
            Spacer(Modifier.height(6.dp))
            Txt(stringResource(Res.string.about_untested), Ruru.type.small, c.ink3)
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String?) {
    if (value.isNullOrBlank()) return
    val c = Ruru.colors
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Txt(label, Ruru.type.body, c.ink2, Modifier.weight(1f))
        Txt(value, Ruru.type.figure, c.ink, maxLines = 1)
    }
}

/** The switches only some systems have (Start with Windows, Keep running in the tray). */
@Composable
internal fun ExtraSwitches(extras: List<PlatformSwitch>) {
    extras.forEach { extra ->
        // Reading or writing the setting can start a program (reg.exe), so it never runs while drawing or on the UI thread.
        var on by remember(extra) { mutableStateOf(if (extra.slow) false else extra.isOn()) }
        val scope = rememberCoroutineScope()
        if (extra.slow) LaunchedEffect(extra) { on = withContext(Dispatchers.Default) { extra.isOn() } }
        val extraLabel = stringResource(extra.label)
        SettingRow(extraLabel, extra.hint?.let { stringResource(it) }) {
            Toggle(on, { wanted ->
                if (!extra.slow) {
                    extra.set(wanted)
                    on = extra.isOn()
                } else {
                    on = wanted
                    scope.launch { on = withContext(Dispatchers.Default) { extra.set(wanted); extra.isOn() } }
                }
            }, extraLabel)
        }
    }
}

@Composable
internal fun DemoSwitch(state: AppState, model: AppModel) {
    val demoLabel = stringResource(Res.string.footer_demo_mode)
    SettingRow(demoLabel, stringResource(Res.string.footer_demo_mode_hint, model.demoName)) {
        Toggle(state.demo, model::setDemo, demoLabel)
    }
}

@Composable
internal fun Footer(state: AppState, model: AppModel, appVersion: String, extras: List<PlatformSwitch>, updates: Updates, onCopyReport: () -> Unit) {
    val c = Ruru.colors
    var copied by remember { mutableStateOf(false) }
    val browser = LocalUriHandler.current
    val update by updates.state.collectAsState()
    Panel(null) {
        ExtraSwitches(extras)
        DemoSwitch(state, model)
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Txt(stringResource(Res.string.footer_version, appVersion), Ruru.type.mono, c.ink3, Modifier.weight(1f).padding(end = 8.dp))
            // The desktop app checks, downloads and installs; phones open the download page.
            val busy = update is UpdateState.Checking || update is UpdateState.Downloading || update is UpdateState.Ready || update is UpdateState.Installing
            QuietButton(stringResource(Res.string.footer_check_updates), updates::check, enabled = !busy)
        }
        if (update != UpdateState.Idle) {
            Spacer(Modifier.height(8.dp))
            UpdateCard(update, updates)
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Txt(stringResource(Res.string.footer_report_hint), Ruru.type.small, c.ink3, Modifier.weight(1f).padding(end = 8.dp))
            QuietButton(stringResource(if (copied) Res.string.footer_report_copied else Res.string.footer_report_copy), { onCopyReport(); copied = true })
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Txt(stringResource(Res.string.footer_support_hint), Ruru.type.small, c.ink3, Modifier.weight(1f).padding(end = 8.dp))
            // Opens the page in the browser. With no browser to hand, the button does nothing.
            QuietButton(stringResource(Res.string.footer_support), { runCatching { browser.openUri(SUPPORT_URL) } }, leading = { NavIconView(NavIcon.Coffee, it, 16.dp) })
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Txt(stringResource(Res.string.footer_feedback_hint), Ruru.type.small, c.ink3, Modifier.weight(1f).padding(end = 8.dp))
            QuietButton(stringResource(Res.string.footer_feedback), { runCatching { browser.openUri(FEEDBACK_URL) } }, leading = { NavIconView(NavIcon.Bug, it, 16.dp) })
        }
        // The sleep sounds are recordings by people who gave them away; phones have them, so phones say who made them.
        if (LocalSleep.current != null && LocalSystemKind.current.phone) {
            Spacer(Modifier.height(10.dp))
            Txt(stringResource(Res.string.about_sound_credits), Ruru.type.small, c.ink3)
        }
    }
}
