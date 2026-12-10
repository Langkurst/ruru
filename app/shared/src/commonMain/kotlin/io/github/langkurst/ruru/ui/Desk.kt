package io.github.langkurst.ruru.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.langkurst.ruru.app.AppModel
import io.github.langkurst.ruru.app.AppState
import io.github.langkurst.ruru.app.DeskPage
import io.github.langkurst.ruru.app.HeadsetController
import io.github.langkurst.ruru.app.Phase
import io.github.langkurst.ruru.app.FEEDBACK_URL
import io.github.langkurst.ruru.app.SUPPORT_URL
import io.github.langkurst.ruru.app.UpdateState
import io.github.langkurst.ruru.app.Updates
import io.github.langkurst.ruru.core.HeadphoneEq
import io.github.langkurst.ruru.ui.pages.Columns
import io.github.langkurst.ruru.ui.pages.DevicesPage
import io.github.langkurst.ruru.ui.pages.EqualiserPage
import io.github.langkurst.ruru.ui.pages.LocalAudioTools
import io.github.langkurst.ruru.ui.pages.hasBackup
import io.github.langkurst.ruru.ui.pages.NavIcon
import io.github.langkurst.ruru.ui.pages.NavIconView
import io.github.langkurst.ruru.ui.pages.LibraryPageHost
import io.github.langkurst.ruru.ui.pages.LocalLibrary
import io.github.langkurst.ruru.ui.pages.LocalSystemKind
import io.github.langkurst.ruru.ui.pages.SystemKind
import io.github.langkurst.ruru.ui.pages.NightPage
import io.github.langkurst.ruru.ui.pages.PageAvailability
import io.github.langkurst.ruru.ui.pages.PageFrame
import io.github.langkurst.ruru.ui.pages.SettingsPage
import io.github.langkurst.ruru.ui.pages.SleepPage
import io.github.langkurst.ruru.ui.pages.SoundPage
import io.github.langkurst.ruru.ui.pages.ToolsPage
import io.github.langkurst.ruru.ui.pages.column
import io.github.langkurst.ruru.ui.pages.hasDevices
import io.github.langkurst.ruru.ui.pages.hasLab
import io.github.langkurst.ruru.ui.pages.hasTools
import io.github.langkurst.ruru.ui.pages.pageIcon
import io.github.langkurst.ruru.ui.pages.pageTitle
import io.github.langkurst.ruru.ui.res.*
import org.jetbrains.compose.resources.stringResource
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/** Ctrl+1 to Ctrl+7 (Command on a Mac): the keys for the first seven pages of the sidebar. */
private val pageKeys = listOf(Key.One, Key.Two, Key.Three, Key.Four, Key.Five, Key.Six, Key.Seven)

/** The pages of the "This computer" group, in the order they are listed. Every other listed page is in the "Headphones" group. */
private val ComputerPages = listOf(DeskPage.Settings, DeskPage.Tools, DeskPage.Night)

/**
 * The listed [pages] split into the sidebar's two groups: Headphones first (Sound, Equaliser, Library, Devices, then any page
 * not named in the other group, in the order given) and This computer second (Settings, Tools, Night). A group without pages is empty.
 */
internal fun deskNavGroups(pages: List<DeskPage>): Pair<List<DeskPage>, List<DeskPage>> {
    val computer = ComputerPages.filter { it in pages }
    return pages.filter { it !in ComputerPages } to computer
}

/** The listed pages top to bottom as the sidebar shows them: the numbering of Ctrl+1, Ctrl+2 and so on. */
internal fun deskNavOrder(pages: List<DeskPage>): List<DeskPage> = deskNavGroups(pages).let { (a, b) -> a + b }

/** From this window width the app draws the sidebar layout; below it, the single column. */
internal val DeskMinWidth = 880.dp

private val SidebarWidth = 232.dp

/**
 * The computer layout (docs/DESIGN.md, "Desktop layout"): a sidebar with the headphones and the
 * pages, a hairline, and the chosen page on the flat area beside it. It reuses the same panels as the
 * single column; only the way they are arranged is different.
 */
@Composable
internal fun DeskLayout(
    model: AppModel,
    state: AppState,
    controller: HeadsetController,
    appVersion: String,
    extras: List<PlatformSwitch>,
    updates: Updates,
    onCopyReport: () -> Unit,
    pages: PageAvailability,
) {
    val requested by model.page.collectAsState()
    val h = state.headset
    val connected = state.phase == Phase.Connected
    val hasLibrary = LocalLibrary.current != null
    // The pages in the sidebar. With no headphones there is nothing to tune, so only what belongs to the app,
    // and a page whose feature is not built yet is not listed (see PageAvailability).
    val navPages = pages.deskPages(
        sound = connected && hasSound(h),
        settings = (connected && (hasHeadphoneSettings(h) || hasShortcutChoices(h) || hasBrandSettings(h))) || extras.isNotEmpty() || hasBackup(),
        devices = connected && hasDevices(h),
        tools = hasTools(LocalAudioTools.current, connected, hasLab(h)),
        library = hasLibrary,
    )
    val navOrder = deskNavOrder(navPages)
    val shown = when {
        requested == DeskPage.About -> DeskPage.About
        // The Library page is also reached from the Equaliser page's link on a system with no row for it (a Mac).
        requested == DeskPage.Library && hasLibrary -> DeskPage.Library
        requested in navPages -> requested
        connected -> navPages.firstOrNull() ?: DeskPage.About
        else -> DeskPage.Status
    }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Column(Modifier.fillMaxSize()) {
    Row(
        Modifier
            .weight(1f)
            .fillMaxWidth()
            .focusRequester(focus)
            .focusable()
            // Ctrl+1 to 7 (Command on a Mac) open the pages in the sidebar, top to bottom.
            .onPreviewKeyEvent { e ->
                // Escape on the Library page goes back to the page it was opened from.
                if (e.type == KeyEventType.KeyDown && e.key == Key.Escape && shown == DeskPage.Library) {
                    model.leaveLibrary()
                    return@onPreviewKeyEvent true
                }
                if (e.type != KeyEventType.KeyDown || !(e.isCtrlPressed || e.isMetaPressed)) return@onPreviewKeyEvent false
                val index = pageKeys.indexOf(e.key)
                if (index < 0) return@onPreviewKeyEvent false
                val target = navOrder.getOrNull(index) ?: return@onPreviewKeyEvent false
                model.page.value = target
                true
            },
    ) {
        Sidebar(model, state, navPages, shown, updates, appVersion, onCopyReport)
        Box(Modifier.weight(1f).fillMaxHeight()) {
            val reduce = LocalReduceMotion.current
            val rise = with(LocalDensity.current) { 8.dp.roundToPx() }
            AnimatedContent(
                targetState = shown,
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.TopStart,
                transitionSpec = {
                    // The old page fades out quickly, the new one starts a little later and rises into place.
                    if (reduce) {
                        EnterTransition.None togetherWith ExitTransition.None
                    } else {
                        (fadeIn(tween(Motion.PANEL_IN_MS, delayMillis = Motion.PAGE_DELAY_MS, easing = Motion.EaseOut)) +
                            slideInVertically(tween(Motion.PANEL_IN_MS, delayMillis = Motion.PAGE_DELAY_MS, easing = Motion.EaseOut)) { rise }) togetherWith
                            fadeOut(tween(Motion.PANEL_OUT_MS, easing = Motion.EaseOut))
                    }
                },
                label = "page",
            ) { page ->
                when (page) {
                    DeskPage.Sound -> SoundPage(state, controller, if (DeskPage.Equaliser in navPages) ({ model.page.value = DeskPage.Equaliser }) else null)
                    DeskPage.Equaliser -> EqualiserPage(state, controller)
                    DeskPage.Library -> LibraryPageHost(state, controller)
                    DeskPage.Night -> NightPage(state, controller, extras)
                    DeskPage.Devices -> DevicesPage(state, controller)
                    DeskPage.Settings -> SettingsPage(state, controller, extras)
                    DeskPage.Tools -> ToolsPage(state, controller, appVersion)
                    // The phone's tabs: never chosen in the sidebar, but a remembered page may name one.
                    DeskPage.Sleep -> SleepPage(state, controller)
                    DeskPage.More -> SettingsPage(state, controller, extras)
                    DeskPage.About -> AboutPage(model, state, appVersion, updates, onCopyReport)
                    DeskPage.Status -> StatusPage(state, controller, model)
                }
            }
        }
    }
    // The player along the bottom of every page, so the music can be stopped from anywhere.
    if (connected) PlayerBar(h, controller)
    }
}

// ---------------------------------------------------------------- sidebar

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Sidebar(
    model: AppModel,
    state: AppState,
    navPages: List<DeskPage>,
    shown: DeskPage,
    updates: Updates,
    appVersion: String,
    onCopyReport: () -> Unit,
) {
    val c = Ruru.colors
    val t = Ruru.type
    val h = state.headset
    val tier = supportTier(state)
    var supportOpen by remember { mutableStateOf(false) }
    val connected = state.phase == Phase.Connected
    val browser = LocalUriHandler.current
    val update by updates.state.collectAsState()
    val (headphonePages, computerPages) = deskNavGroups(navPages)
    val mac = LocalSystemKind.current == SystemKind.Mac
    Column(
        Modifier
            .width(SidebarWidth)
            .fillMaxHeight()
            .drawBehind { drawRect(c.line, Offset(size.width - 1.dp.toPx(), 0f), Size(1.dp.toPx(), size.height)) }
            .padding(start = 10.dp, end = 11.dp, top = 6.dp, bottom = 12.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 6.dp, top = 8.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            DeviceOwl(34.dp, state)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                // As short as it reads well ("Bose QC Ultra"), on two lines at most; the full name is the accessible name and is in Settings.
                val name = headphoneName(state)
                Txt(headphoneShortName(state), t.device.copy(fontSize = 14.sp, lineHeight = 19.sp), c.ink, Modifier.semantics { contentDescription = name }, maxLines = 2)
                val line = statusLine(state, stringResource(Res.string.header_connected))
                val dot = when (state.phase) {
                    Phase.Connected -> c.calm
                    is Phase.Failed -> c.alarm
                    else -> c.ink4
                }
                // The status in small sans, then the chips; they wrap under it when the sidebar is too narrow for all of them.
                FlowRow(Modifier.padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.heightIn(min = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(6.dp).clip(CircleShape).background(dot))
                        Spacer(Modifier.width(6.dp))
                        Txt(if (state.demo) stringResource(Res.string.header_with_demo, line) else line, t.small, c.ink3, maxLines = 2)
                    }
                    if (connected && showMicChip(h)) PillChip(stringResource(Res.string.mic_muted_chip))
                    if (tier != null) SupportChip(tier, supportOpen, { supportOpen = !supportOpen })
                }
            }
        }
        if (tier != null && supportOpen) {
            SupportNote(tier, onCopyReport, Modifier.padding(start = 6.dp, end = 6.dp, bottom = 14.dp))
        }
        if (connected) h.batteryPercent?.let { SidebarBattery(it, h.isCharging == true, minutesLeft(h)) }
        val pagesLabel = stringResource(Res.string.nav_pages)
        Column(Modifier.selectableGroup().semantics { contentDescription = pagesLabel }) {
            var number = 0
            fun hint(): String? = (number++).let { i -> if (i < pageKeys.size) (if (mac) "\u2318${i + 1}" else "Ctrl ${i + 1}") else null }
            if (headphonePages.isNotEmpty()) {
                GroupLabel(stringResource(Res.string.panel_headphones), modifier = Modifier.padding(start = 10.dp, top = 4.dp, bottom = 6.dp))
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    headphonePages.forEach { page ->
                        NavRow(pageTitle(page), pageIcon(page), selected = shown == page, hint = hint()) { model.page.value = page }
                    }
                }
            }
            if (computerPages.isNotEmpty()) {
                GroupLabel(stringResource(Res.string.panel_computer), modifier = Modifier.padding(start = 10.dp, top = if (headphonePages.isEmpty()) 4.dp else 16.dp, bottom = 6.dp))
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    computerPages.forEach { page ->
                        NavRow(pageTitle(page), pageIcon(page), selected = shown == page, hint = hint()) { model.page.value = page }
                    }
                }
            }
        }
        Spacer(Modifier.weight(1f))
        when {
            update == UpdateState.Idle -> Unit
            update is UpdateState.Ready -> ReadyCard(update as UpdateState.Ready, updates)
            else -> UpdateCard(update, updates, fill = c.bough)
        }
        Spacer(Modifier.height(8.dp))
        // One line: the version at the left, "Check for updates" at the right (while nothing is being checked or downloaded). Under it the small links.
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Txt(stringResource(Res.string.side_version, appVersion), t.monoSmall, c.ink4, maxLines = 1)
            Spacer(Modifier.width(8.dp))
            Spacer(Modifier.weight(1f))
            if (update == UpdateState.Idle) LinkText(stringResource(Res.string.footer_check_updates)) { updates.check() }
        }
        Spacer(Modifier.height(4.dp))
        FlowRow(Modifier.fillMaxWidth().padding(horizontal = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LinkText(stringResource(Res.string.footer_about)) { model.page.value = DeskPage.About }
            LinkText(stringResource(Res.string.footer_support)) { runCatching { browser.openUri(SUPPORT_URL) } }
            LinkText(stringResource(Res.string.footer_feedback)) { runCatching { browser.openUri(FEEDBACK_URL) } }
        }
    }
}

/**
 * "Battery" in ink-3 at the left, the figure in mono at the right (the alarm colour at 15% or less), a 3dp bar under them and, when the
 * headphones say, "about 14 h left". The words come from the one battery string with its figure taken out, so every language keeps its own.
 */
@Composable
private fun SidebarBattery(percent: Int, charging: Boolean, minutesLeft: Int?) {
    val c = Ruru.colors
    val low = percent <= 15 && !charging
    val full = stringResource(if (charging) Res.string.battery_percent_charging else Res.string.battery_percent, percent)
    val label = batteryLabel(full, percent)
    val ink = if (low) c.alarm else c.ink2
    Column(Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, bottom = 16.dp)) {
        Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = full }, verticalAlignment = Alignment.CenterVertically) {
            Txt(label, Ruru.type.small, if (low) c.alarm else c.ink3, Modifier.weight(1f).padding(end = 8.dp), maxLines = 1)
            Txt("$percent%", Ruru.type.mono, ink, maxLines = 1)
        }
        Spacer(Modifier.height(6.dp))
        Box(Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)).background(c.lineSoft)) {
            Box(Modifier.fillMaxWidth(percent.coerceIn(0, 100) / 100f).height(3.dp).clip(RoundedCornerShape(2.dp)).background(if (low) c.alarm else c.ink2))
        }
        if (minutesLeft != null) Txt(hoursLeftText(minutesLeft), Ruru.type.small, c.ink3, Modifier.padding(top = 4.dp), maxLines = 1)
    }
}

/** The battery string without its figure: "Battery 72%, charging" gives "Battery, charging". Kept whole if the figure is not in it. */
internal fun batteryLabel(full: String, percent: Int): String {
    val figure = "$percent%"
    if (figure !in full) return full
    return full.replace(figure, "")
        .replace(Regex("\\s+([,\u3001\uFF0C])"), "$1")
        .replace(Regex("\\s{2,}"), " ")
        .trim()
}

/** The "ready" card: a downloaded, checked update waiting for the person to restart into it. */
@Composable
private fun ReadyCard(state: UpdateState.Ready, updates: Updates) {
    val c = Ruru.colors
    val shape = Shapes.Panel
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(c.bough)
            .border(1.dp, c.line, shape)
            .padding(14.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OwlMark(32.dp)
            Spacer(Modifier.width(10.dp))
            Column {
                Txt(stringResource(Res.string.update_ready_title, state.version), Ruru.type.section, c.ink)
                Txt(stringResource(Res.string.update_ready_detail), Ruru.type.small, c.ink3)
            }
        }
        Spacer(Modifier.height(8.dp))
        Txt(stringResource(Res.string.update_ready_note), Ruru.type.small, c.ink3)
        Spacer(Modifier.height(10.dp))
        PrimaryButton(stringResource(Res.string.update_install), updates::installAndRestart, Modifier.fillMaxWidth())
        Box(Modifier.fillMaxWidth().padding(top = 6.dp), contentAlignment = Alignment.Center) {
            LinkText(stringResource(Res.string.update_later), onClick = updates::dismiss)
        }
    }
}

/** Small text that does something when pressed: ink-3, ink on hover, a ring on keyboard focus. */
@Composable
internal fun LinkText(text: String, icon: NavIcon? = null, onHold: (() -> Unit)? = null, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val c = Ruru.colors
    val hold = rememberHold()
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val colour by animateColorAsState(if (hovered) c.ink else c.ink3, hoverSpec())
    val shape = RoundedCornerShape(4.dp)
    Row(
        modifier
            .holdGesture(hold, enabled = onHold != null) { onHold?.invoke() }
            .focusRing(interaction, shape)
            .clip(shape)
            .holdRing(hold, c.ink, 4.dp)
            .clickable(role = Role.Button, interactionSource = interaction, indication = null, onClick = onClick)
            .hoverable(interaction)
            .padding(horizontal = 2.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            NavIconView(icon, colour, 14.dp)
            Spacer(Modifier.width(5.dp))
        }
        Txt(text, Ruru.type.small, colour, maxLines = 1)
    }
}

// ---------------------------------------------------------------- navigation rows and icons

/**
 * One 32dp sidebar row: a 16dp line icon, a label and, for a page, its keyboard hint ("Ctrl 1", "\u23181" on a Mac) in mono ink-4 at the end.
 * [quiet] rows are actions rather than pages. The hint is not read out: the shortcut is the same for everyone and the label says the rest.
 */
@Composable
private fun NavRow(label: String, icon: NavIcon, selected: Boolean, quiet: Boolean = false, hint: String? = null, onClick: () -> Unit) {
    val c = Ruru.colors
    val shape = Shapes.Row
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val focused by interaction.collectIsFocusedAsState()
    val fill = animateColorAsState(
        when {
            selected -> c.bark
            hovered -> c.hover
            else -> Color.Transparent
        },
        hoverSpec(),
    )
    val ink by animateColorAsState(if (selected) c.ink else if (quiet && !hovered) c.ink3 else c.ink2, hoverSpec())
    Row(
        Modifier
            .fillMaxWidth()
            .height(32.dp)
            .pressSpring(interaction, pressed = ROW_PRESS_SCALE)
            .focusRing(interaction, shape)
            .clip(shape)
            .fillBehind(fill)
            .selectable(selected, role = if (quiet) Role.Button else Role.Tab, interactionSource = interaction, indication = null, onClick = onClick)
            .hoverable(interaction)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NavIconView(icon, ink.copy(alpha = ink.alpha * 0.8f), 16.dp)
        Spacer(Modifier.width(10.dp))
        Txt(label, if (selected) Ruru.type.bodyMedium else Ruru.type.body, ink, Modifier.weight(1f), maxLines = 1)
        // The shortcut shows only while the row is hovered or has the keyboard focus; the keys work all the time.
        if (hint != null && (hovered || focused)) {
            Spacer(Modifier.width(8.dp))
            Txt(hint, Ruru.type.monoSmall, c.ink4, Modifier.clearAndSetSemantics { }, maxLines = 1)
        }
    }
}

// ---------------------------------------------------------------- pages

@Composable
private fun AboutPage(model: AppModel, state: AppState, appVersion: String, updates: Updates, onCopyReport: () -> Unit) {
    val c = Ruru.colors
    val controller by model.controller.collectAsState()
    var copied by remember { mutableStateOf(false) }
    val update by updates.state.collectAsState()
    val busy = update is UpdateState.Checking || update is UpdateState.Downloading || update is UpdateState.Ready || update is UpdateState.Installing
    val browser = LocalUriHandler.current
    PageFrame(stringResource(Res.string.page_about_title), state, controller) {
        val headphones = state.phase == Phase.Connected && state.headset.info != null
        Panel(stringResource(Res.string.panel_app)) {
            Txt(stringResource(Res.string.footer_version, appVersion), Ruru.type.body, c.ink)
            Spacer(Modifier.height(2.dp))
            Txt(stringResource(Res.string.about_licence), Ruru.type.small, c.ink3)
            Spacer(Modifier.height(12.dp))
            ButtonRow { QuietButton(stringResource(Res.string.footer_check_updates), updates::check, enabled = !busy) }
            Spacer(Modifier.height(8.dp))
            DemoSwitch(state, model)
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Txt(stringResource(Res.string.footer_report_hint), Ruru.type.small, c.ink3, Modifier.weight(1f).padding(end = 8.dp))
                QuietButton(stringResource(if (copied) Res.string.footer_report_copied else Res.string.footer_report_copy), { onCopyReport(); copied = true })
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Txt(stringResource(Res.string.footer_support_hint), Ruru.type.small, c.ink3, Modifier.weight(1f).padding(end = 8.dp))
                QuietButton(stringResource(Res.string.footer_support), { runCatching { browser.openUri(SUPPORT_URL) } }, leading = { NavIconView(NavIcon.Coffee, it, 16.dp) })
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Txt(stringResource(Res.string.footer_feedback_hint), Ruru.type.small, c.ink3, Modifier.weight(1f).padding(end = 8.dp))
                QuietButton(stringResource(Res.string.footer_feedback), { runCatching { browser.openUri(FEEDBACK_URL) } }, leading = { NavIconView(NavIcon.Bug, it, 16.dp) })
            }
        }
        if (headphones) AboutPanel(state.headset)
        SupportTablePanel()
    }
}

/** No headphones to control (looking, not paired, Bluetooth off, an error): the owl and what to do, in the middle. */
@Composable
private fun StatusPage(state: AppState, controller: HeadsetController, model: AppModel) {
    val c = Ruru.colors
    val (title, body) = notConnectedWords(state)
    Column(Modifier.fillMaxSize().padding(horizontal = 32.dp, vertical = 22.dp)) {
        state.message?.let {
            Box(Modifier.fillMaxWidth()) { MessageBar(it.text(), controller::dismissMessage) }
        }
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Column(Modifier.widthIn(max = 440.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                DeviceOwl(96.dp, state)
                Spacer(Modifier.height(20.dp))
                // In sans like every other title now: 20sp SemiBold.
                Txt(title, Ruru.type.title.copy(fontSize = 20.sp, lineHeight = 26.sp), c.ink, Modifier.semantics { heading() }, align = TextAlign.Center)
                Spacer(Modifier.height(8.dp))
                Txt(body, Ruru.type.body, c.ink2, align = TextAlign.Center)
                if (showsFirstRunChecklist(state)) {
                    Spacer(Modifier.height(20.dp))
                    FirstRunChecklist(state)
                }
                Spacer(Modifier.height(20.dp))
                NotConnectedButtons(state, controller, model)
            }
        }
    }
}

// ---------------------------------------------------------------- equaliser curve

/**
 * The equaliser's response as a line: bass at the left, mid in the middle, treble at the right, each
 * at the height of its setting, joined by a smooth curve that leaves and arrives level. A hairline marks 0 dB.
 */
@Composable
internal fun EqCurve(eq: HeadphoneEq, range: IntRange, modifier: Modifier = Modifier) {
    val c = Ruru.colors
    val hairline = c.line
    val ink = c.ink
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val centre = h / 2f
        val reach = max(max(abs(range.first), abs(range.last)), 1).toFloat()
        val perDb = (centre - 6.dp.toPx()) / reach
        val ys = floatArrayOf(centre - eq.bass * perDb, centre - eq.mid * perDb, centre - eq.treble * perDb)
        drawLine(hairline, Offset(0f, centre), Offset(w, centre), 1.dp.toPx())
        // Slopes (per unit of t, which runs 0..1 across the width): level at both ends, and at the
        // middle the harmonic mean of the two sides, or level where the curve turns back.
        val d0 = (ys[1] - ys[0]) / 0.5f
        val d1 = (ys[2] - ys[1]) / 0.5f
        val slopes = floatArrayOf(0f, if (d0 * d1 <= 0f) 0f else 2f * d0 * d1 / (d0 + d1), 0f)
        fun yAt(t: Float): Float {
            val seg = if (t < 0.5f) 0 else 1
            val u = (t - seg * 0.5f) / 0.5f
            val u2 = u * u
            val u3 = u2 * u
            return (2 * u3 - 3 * u2 + 1) * ys[seg] + (u3 - 2 * u2 + u) * 0.5f * slopes[seg] +
                (-2 * u3 + 3 * u2) * ys[seg + 1] + (u3 - u2) * 0.5f * slopes[seg + 1]
        }
        val steps = (w / 2f).toInt().coerceAtLeast(8)
        val curve = Path()
        for (i in 0..steps) {
            val t = i / steps.toFloat()
            if (i == 0) curve.moveTo(0f, yAt(0f)) else curve.lineTo(t * w, yAt(t))
        }
        drawPath(curve, ink, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}
