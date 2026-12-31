package io.github.langkurst.ruru.ui.pages

import io.github.langkurst.ruru.ui.Shapes
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.Canvas
import io.github.langkurst.ruru.ui.Segmented
import io.github.langkurst.ruru.ui.PaneHeader
import io.github.langkurst.ruru.ui.PanelStyle
import io.github.langkurst.ruru.ui.Panel
import io.github.langkurst.ruru.ui.CardGap
import io.github.langkurst.ruru.ui.DeskMargin
import io.github.langkurst.ruru.ui.deskCard
import io.github.langkurst.ruru.ui.sectionSide
import io.github.langkurst.ruru.ui.LocalPanelStyle
import io.github.langkurst.ruru.ui.LocalPaneWidth
import io.github.langkurst.ruru.ui.fillBehind
import androidx.compose.ui.unit.sp
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.draw.drawBehind
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.focusable
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import io.github.langkurst.ruru.app.AppState
import io.github.langkurst.ruru.app.Phase
import io.github.langkurst.ruru.app.RURU_VERSION
import io.github.langkurst.ruru.dsp.EqProfile
import io.github.langkurst.ruru.dsp.EqProfileCurve
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.Dp
import io.github.langkurst.ruru.app.HeadsetController
import io.github.langkurst.ruru.app.eq.LibraryClient
import io.github.langkurst.ruru.app.eq.LibraryModel
import io.github.langkurst.ruru.app.eq.LibraryNotice
import io.github.langkurst.ruru.app.eq.LibraryProfile
import io.github.langkurst.ruru.app.eq.measuredBy
import io.github.langkurst.ruru.app.eq.LibraryReason
import io.github.langkurst.ruru.app.eq.LibrarySort
import io.github.langkurst.ruru.app.eq.LibraryTags
import io.github.langkurst.ruru.app.eq.LibraryUi
import io.github.langkurst.ruru.app.eq.LibraryVersion
import io.github.langkurst.ruru.app.eq.ProfilePrompter
import io.github.langkurst.ruru.app.eq.VersionList
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.rememberCoroutineScope
import io.github.langkurst.ruru.app.eq.OwnProfile
import io.github.langkurst.ruru.app.eq.createLibraryManageModel
import io.github.langkurst.ruru.app.eq.OwnerIdentity
import io.github.langkurst.ruru.app.settings.createSettingsStore
import io.github.langkurst.ruru.dsp.EqProfileCodec
import io.github.langkurst.ruru.dsp.EqProfileParse
import io.github.langkurst.ruru.dsp.EqResponse
import io.github.langkurst.ruru.dsp.ProEq
import io.github.langkurst.ruru.ui.LocalDesk
import io.github.langkurst.ruru.ui.MessageBar
import io.github.langkurst.ruru.ui.PrimaryButton
import io.github.langkurst.ruru.ui.QuietButton
import io.github.langkurst.ruru.ui.drawHatch
import io.github.langkurst.ruru.ui.ROW_PRESS_SCALE
import io.github.langkurst.ruru.ui.Ruru
import io.github.langkurst.ruru.ui.LocalOwlReactions
import io.github.langkurst.ruru.ui.RuruOwl
import io.github.langkurst.ruru.ui.Toggle
import io.github.langkurst.ruru.ui.Txt
import io.github.langkurst.ruru.ui.VotePill
import io.github.langkurst.ruru.ui.focusRing
import io.github.langkurst.ruru.ui.hoverSpec
import io.github.langkurst.ruru.ui.minTouch
import io.github.langkurst.ruru.ui.pressSpring
import io.github.langkurst.ruru.ui.res.*
import io.github.langkurst.ruru.ui.text
import kotlinx.coroutines.delay
import kotlin.math.ln
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** The library, on every system that runs the app. Where a build has none, Browse opens the library page on the website. */
internal val LocalLibrary = androidx.compose.runtime.staticCompositionLocalOf<LibraryModel?> { null }

/** Takes the person to the Library page (its row in the sidebar, or the phone's Library tab); null where there is no library to show. */
internal val LocalOpenLibrary = androidx.compose.runtime.staticCompositionLocalOf<(() -> Unit)?> { null }

/**
 * Starts the headphone test for the connected headphones, where the screen has one to offer and they are not on the tested list yet;
 * null everywhere else, and then the Library shows no such button. The Library only presses it: it looks nothing up and sends nothing itself.
 */
internal val LocalTestMyHeadphones = androidx.compose.runtime.compositionLocalOf<(() -> Unit)?> { null }

/** The narrowest page with room for the booth beside the list. Under it the list has the whole width and what is playing is a bar above it. */
private val BoothMinWidth = 960.dp

/** The widest the page grows with the booth beside the list. */
private val BoothMaxWidth = 1400.dp

/** The list's share of the row it has with the booth (the booth has 1). */
private const val LIST_WEIGHT = 1.28f

private val FieldShape = Shapes.Row
private val MenuShape = Shapes.Panel
private val ChipShape = RoundedCornerShape(50)
private val SegmentShape = Shapes.Panel

/**
 * The Library page: shared equaliser profiles, most upvoted first (or Trending, New, This week), narrowed to the connected headphones until
 * "All headphones" is on, with a Saved list, eight tags and "More from <name>" for one uploader. The library is asked when the page is opened
 * (the screen does that, once, whatever the window's width does) and when a person searches, switches the filter, a tab or a tag, or presses Try
 * again, never before. Add hands the profile to [prompter], whose card shows the curve before anything is
 * applied. On a phone [onBack] is the Back button (the page is a step in from the Sound tab); on a computer it is null, the sidebar is the way out.
 *
 * Each row has one main button (Add) and a menu for the rest. [ownerTag] is this install's public owner tag: rows with that owner are "Yours".
 * [hearing] (when given) puts a play button on every row and Try on earlier versions, and [onManage] adds "Manage" (edit and delete) to your own rows.
 *
 * With [hearing] every row that can be read starts with a play button: one press plays the profile, and what is playing has Keep it and
 * Put mine back. On a wide window that is the booth, a card beside the list that draws the profile against the person's own sound; on a
 * phone or a narrow window it is a bar above the list. While the list is narrowed to the connected headphones it is drawn in groups: the
 * profiles made for them, the ones for any headphones, and a row that opens the rest. [onShareMine] is the button of the slot that
 * says no owner has shared one for these headphones yet.
 *
 * Ruru the owl sits by the title and hops once when a profile has been added (after it is confirmed); in an empty or offline state it is bigger and blinks slowly.
 */
@Composable
internal fun LibraryPage(
    model: LibraryModel,
    prompter: ProfilePrompter,
    state: AppState,
    controller: HeadsetController,
    onBack: (() -> Unit)? = null,
    ownerTag: String? = null,
    onManage: ((LibraryProfile) -> Unit)? = null,
    hearing: Hearing? = null,
    onShareMine: (() -> Unit)? = null,
    cards: @Composable () -> Unit = {},
) {
    val ui by model.ui.collectAsState()
    val c = Ruru.colors
    val desk = LocalDesk.current
    // The owl hops when a library profile has been added, not when Add is pressed (the person may still cancel).
    val owl = LocalOwlReactions.current
    val added by prompter.added.collectAsState()
    var seenAdded by remember { mutableIntStateOf(added) }
    var hops by remember { mutableIntStateOf(0) }
    LaunchedEffect(added) {
        if (added != seenAdded) {
            seenAdded = added
            hops++
            owl.hop()
        }
    }
    // A notice ("Link copied") stays a few seconds, then goes; Hidden stays a little longer so Undo can be found.
    LaunchedEffect(ui.noticeSeq) {
        val n = ui.notice ?: return@LaunchedEffect
        delay(if (n == LibraryNotice.HIDDEN) 8000 else 3500)
        model.dismissNotice(ui.noticeSeq)
    }
    if (desk) {
        DeskLibrary(model, ui, prompter, state, controller, ownerTag, onManage, hops, hearing, onShareMine, cards)
        return
    }
    // A phone: the same flat pane. A 48dp header (Back at its start, the owl at its end), the Try bar and Manage sheet, the controls over a hairline, the
    // profiles as flat rows with hairlines between them, and the notice strip at the bottom.
    Column(Modifier.fillMaxSize()) {
        PaneHeader(stringResource(Res.string.page_library), startPad = 16.dp, big = true) {
            RuruOwl(30.dp, hop = hops)
        }
        state.message?.let { Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) { MessageBar(it.text(), controller::dismissMessage) } }
        if (onBack != null) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) { QuietButton(stringResource(Res.string.library_back), onBack) }
        // What is playing and the Manage sheet go here, above the list, so they are in view whichever row opened them.
        if (hearing != null) HearingBar(hearing)
        cards()
        Box(Modifier.weight(1f).fillMaxWidth()) {
            PageBody(ui, model, ownerTag, onManage, hearing, onShareMine, booth = false, onAdd = { title, credit, code -> prompter.proposeText(code, source = credit, title = title) })
        }
        // The notice has its own strip under the list, so it never moves a row and never sits over one (the strip is there, empty, when there is no notice).
        Box(Modifier.fillMaxWidth().heightIn(min = 44.dp)) { ui.notice?.let { NoticeBar(it, onUndo = model::undoHide) } }
    }
}

/**
 * The Library page on a computer: a header with the title, then at its end the search box and the small owl, and under it the list card
 * (the filter and sort row, the Manage sheet, the profiles as flat two-line rows with hairlines between them, and the notice strip).
 * On a window wide enough ([BoothMinWidth]) the booth stands beside the list and shows what is playing; on a narrower one the list has
 * the whole width and what is playing is a bar at the top of it.
 */
@Composable
private fun DeskLibrary(
    model: LibraryModel,
    ui: LibraryUi,
    prompter: ProfilePrompter,
    state: AppState,
    controller: HeadsetController,
    ownerTag: String?,
    onManage: ((LibraryProfile) -> Unit)?,
    hops: Int,
    hearing: Hearing?,
    onShareMine: (() -> Unit)?,
    cards: @Composable () -> Unit,
) {
    val c = Ruru.colors
    val owl = LocalOwlReactions.current
    BoxWithConstraints(Modifier.fillMaxSize().background(c.night), contentAlignment = Alignment.TopCenter) {
        val booth = hearing != null && maxWidth >= BoothMinWidth
        val page = minOf(maxWidth, if (booth) BoothMaxWidth else PageMaxWidth)
        val inner = page - DeskMargin * 2
        val listWidth = if (booth) (inner - CardGap) * (LIST_WEIGHT / (LIST_WEIGHT + 1f)) else inner
        Box(Modifier.width(page).fillMaxHeight().padding(start = DeskMargin, end = DeskMargin, top = 18.dp, bottom = CardGap)) {
            CompositionLocalProvider(LocalPaneWidth provides listWidth, LocalPanelStyle provides PanelStyle.Section) {
                Column(Modifier.fillMaxSize()) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(start = 4.dp, end = 4.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Txt(stringResource(Res.string.page_library), Ruru.type.big, c.ink, Modifier.weight(1f).semantics { heading() }, maxLines = 1)
                        Box(Modifier.width(280.dp)) { SearchField(ui.search, model::setSearch, compact = true) }
                        Spacer(Modifier.width(12.dp))
                        RuruOwl(26.dp, hop = hops)
                    }
                    val list: @Composable (Modifier) -> Unit = { m ->
                        Column(m.deskCard(c)) {
                            state.message?.let {
                                Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) { MessageBar(it.text(), controller::dismissMessage) }
                            }
                            // What is playing (where there is no booth) and the Manage sheet go here, above the list, so they are in view whichever row opened them.
                            if (hearing != null && !booth) HearingBar(hearing)
                            cards()
                            Box(Modifier.weight(1f).fillMaxWidth()) {
                                PageBody(ui, model, ownerTag, onManage, hearing, onShareMine, booth, onAdd = { title, credit, code -> prompter.proposeText(code, source = credit, title = title) })
                            }
                            // The notice has its own strip under the list, so it never moves a row and never sits over one (the strip is there, empty, when there is no notice).
                            Box(Modifier.fillMaxWidth().heightIn(min = 40.dp)) { ui.notice?.let { NoticeBar(it, onUndo = model::undoHide) } }
                        }
                    }
                    if (hearing != null && booth) {
                        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(CardGap)) {
                            list(Modifier.weight(LIST_WEIGHT).fillMaxHeight())
                            val playing = hearing.now?.let { now -> ui.profiles.firstOrNull { it.code == now.code } ?: ui.general.firstOrNull { it.code == now.code } }
                            BoothCard(
                                hearing, playingTitle(controller), playing,
                                voted = playing != null && playing.id in ui.voted,
                                onVote = {
                                    if (playing != null) {
                                        if (playing.id !in ui.voted) owl.hop()
                                        model.toggleVote(playing.id)
                                    }
                                },
                                Modifier.weight(1f).fillMaxHeight(),
                            )
                        }
                    } else {
                        list(Modifier.weight(1f).fillMaxWidth())
                    }
                }
            }
        }
    }
}

/** The Library page for the sidebar layout: the library and the profile card come from the screen, the page itself is [LibraryPage]. */
@Composable
internal fun LibraryPageHost(
    state: AppState,
    controller: HeadsetController,
    onBack: (() -> Unit)? = null,
    ownerTag: String? = null,
    onManage: ((LibraryProfile) -> Unit)? = null,
) {
    val model = LocalLibrary.current ?: return
    val prompter = LocalProfilePrompter.current
    val proEq = LocalProEq.current
    val proUi = proEq?.ui?.collectAsState()?.value
    val scope = rememberCoroutineScope()
    // This install's owner key proves which uploads are its own; the server only ever sees the key when one is managed.
    val owner = remember { OwnerIdentity(createSettingsStore()) }
    val manage = remember(model) {
        createLibraryManageModel(owner, { proEq?.exportCode().orEmpty() }, scope, onChanged = { model.retry() })
    }
    val tag = ownerTag ?: remember(owner) { owner.tag() }
    // One press on a row plays it: through the full equaliser where that is ready, else through the headphones' own bass, mid and treble.
    val hearing = rememberHearing(state, controller, proEq, proUi, prompter)
    // "Share mine" opens the website's share page with the person's own sound in the address, exactly as Share on the Equaliser page does.
    val uri = LocalUriHandler.current
    val identity = if (state.phase == Phase.Connected) profileIdentity(state.headset) else null
    val ownValues = hearing.ownValues
    val shareMine: (() -> Unit)? = when {
        proEq != null -> ({
            // The person's own sound is what is shared, never one that is only playing for a moment.
            hearing.putBack()
            runCatching { uri.openUri(owner.shareUrl(proEq.exportCode())) }
            Unit
        })
        ownValues != null -> ({
            val mine = EqProfile(null, RURU_VERSION, identity?.maker, identity?.model, EqProfileCurve.Device(ownValues.bass, ownValues.mid, ownValues.treble))
            runCatching { uri.openUri(owner.shareUrl(mine.toCode())) }
            Unit
        })
        else -> null
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val cardsMax = maxHeight * 0.6f
        LibraryPage(
            model, prompter, state, controller, onBack, tag,
            onManage = onManage ?: { p -> manage.open(OwnProfile(p.id, p.title, p.note, p.name, p.tags)) },
            hearing = hearing,
            onShareMine = shareMine,
            cards = {
                // A long Manage sheet scrolls within its share of the page, so the list never shrinks to nothing on a small phone.
                Column(Modifier.fillMaxWidth().heightIn(max = cardsMax).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    LibraryManageSheet(manage)
                }
            },
        )
    }
}

/**
 * The list. While it is narrowed to the connected headphones it is drawn in groups: the profiles made for them (with a slot that says
 * so when no owner has shared one yet), the ones made for any headphones, and a row that opens the rest. Every other list (All
 * headphones, one uploader, Saved) is one flat run of rows, as before. [booth] is true when the booth stands beside the list.
 */
@Composable
private fun PageBody(
    ui: LibraryUi,
    model: LibraryModel,
    ownerTag: String?,
    onManage: ((LibraryProfile) -> Unit)?,
    hearing: Hearing?,
    onShareMine: (() -> Unit)?,
    booth: Boolean,
    onAdd: (title: String, credit: String, code: String) -> Unit,
) {
    val c = Ruru.colors
    val clipboard = LocalClipboardManager.current
    val owl = LocalOwlReactions.current
    val onTest = LocalTestMyHeadphones.current
    // No visible row yet but more to ask for: ask (one page at a time; a failed ask stops here and offers Try again).
    LaunchedEffect(ui.next, ui.loadingMore, ui.moreFailed, ui.profiles.isEmpty(), ui.loading, ui.answered, ui.loadCount) {
        if (ui.answered && !ui.loading && ui.profiles.isEmpty() && ui.next != null && !ui.loadingMore && !ui.moreFailed) model.loadMore()
    }
    val desk = LocalDesk.current
    val grouped = !ui.allHeadphones && ui.headphones != null && !ui.showSaved && ui.owner == null
    val filtered = ui.search.isNotBlank() || ui.tag != null
    // Nothing to draw at all: in a grouped list that needs both groups to be empty.
    val nothing = ui.profiles.isEmpty() && (!grouped || ui.general.isEmpty())
    // The slot is honest only when the whole group is in hand and none of it came from an owner (AutoEq's measured rows are not an owner's).
    val slot = grouped && !filtered && ui.next == null && !ui.loading && ui.loaded.none { it.source != "autoeq" } && (onShareMine != null || onTest != null)
    val row: @Composable (LibraryProfile, Boolean) -> Unit = { p, named ->
        val mine = ownerTag != null && p.owner == ownerTag
        val now = hearing?.now?.takeIf { it.code == p.code }
        ProfileRow(
            p,
            voted = p.id in ui.voted,
            voteFailed = ui.voteFailed == p.id,
            unvoteFailed = ui.unvoteFailed == p.id,
            mine = mine,
            saved = p.id in ui.saved,
            hidden = p.id in ui.hidden,
            reported = p.id in ui.reported,
            versionList = ui.versionLists[p.id],
            onAdd = onAdd,
            onVote = { if (p.id !in ui.voted) owl.hop(); model.toggleVote(p.id) },
            onUploader = if (p.owner != null && p.sharedBy != null && !mine) ({ model.setOwner(p.owner, p.sharedBy) }) else null,
            onToggleVersions = { model.toggleVersions(p.id) },
            onRetryVersions = { model.retryVersions(p.id) },
            onShare = {
                clipboard.setText(AnnotatedString(LibraryClient.profileLink(p.id)))
                model.copied(link = true)
            },
            onCopyCode = {
                clipboard.setText(AnnotatedString(p.code))
                model.copied(link = false)
            },
            onSave = { model.toggleSaved(p.id) },
            onReport = { reason -> model.report(p.id, reason) },
            onHide = { if (p.id in ui.hidden) model.unhide(p.id) else model.hide(p.id) },
            onManage = if (mine) onManage else null,
            onPlay = hearing?.takeIf { it.possible }?.play,
            playing = now != null,
            secondsLeft = now?.secondsLeft ?: 0,
            named = named,
        )
    }
    val more: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth().padding(vertical = if (desk) 14.dp else 4.dp), horizontalArrangement = Arrangement.Center) {
            if (ui.moreFailed) QuietButton(stringResource(Res.string.action_try_again), model::loadMore)
            else QuietButton(stringResource(Res.string.library_show_more), model::loadMore, enabled = !ui.loadingMore)
        }
    }
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(0.dp)) {
        item(key = "controls") { if (booth) BoothControls(ui, model) else if (desk) DeskControls(ui, model) else Controls(ui, model) }
        when {
            ui.failed && nothing -> item(key = "state") {
                EmptyState(stringResource(Res.string.library_offline), stringResource(Res.string.action_try_again), model::retry)
            }
            !ui.answered || (ui.loading && nothing) -> item(key = "state") {
                Txt(stringResource(Res.string.library_loading), Ruru.type.small, c.ink3, Modifier.padding(vertical = 8.dp, horizontal = sectionSide()).semantics { liveRegion = LiveRegionMode.Polite })
            }
            // Everything asked for so far is hidden (or filtered out here) but the library has more: ask for the next page rather than saying there is nothing.
            ui.profiles.isEmpty() && ui.next != null -> item(key = "state") {
                if (ui.moreFailed) EmptyState(stringResource(Res.string.library_offline), stringResource(Res.string.action_try_again), model::loadMore)
                else Txt(stringResource(Res.string.library_loading), Ruru.type.small, c.ink3, Modifier.padding(vertical = 8.dp, horizontal = sectionSide()).semantics { liveRegion = LiveRegionMode.Polite })
            }
            // The groups. Search words or a tag that match nothing in either group fall through to the plain "nothing found" below.
            grouped && !(nothing && filtered) -> {
                item(key = "group-yours") { GroupHeading(stringResource(Res.string.library_group_yours, ui.headphones.orEmpty()), ui.profiles.size.takeIf { ui.next == null }) }
                items(ui.profiles, key = { it.id }) { p -> row(p, !grouped) }
                if (ui.next != null || ui.moreFailed) item(key = "more") { more() }
                if (slot) item(key = "slot") { ShareSlot(ui.headphones.orEmpty(), onShareMine, onTest) }
                if (ui.general.isNotEmpty()) {
                    item(key = "group-any") { GroupHeading(stringResource(Res.string.library_group_any), ui.general.size) }
                    items(ui.general, key = { it.id }) { p -> row(p, false) }
                }
                item(key = "group-other") { OtherHeadphonesRow { model.setAllHeadphones(true) } }
            }
            ui.profiles.isEmpty() -> item(key = "state") {
                when {
                    ui.showSaved && ui.saved.isEmpty() ->
                        EmptyState(stringResource(Res.string.library_empty_saved), stringResource(Res.string.library_leave_saved)) { model.setShowSaved(false) }
                    ui.showSaved ->
                        EmptyState(stringResource(Res.string.library_empty_search), stringResource(Res.string.library_clear_search)) { model.setSearch("") }
                    ui.tag != null || ui.owner != null ->
                        EmptyState(stringResource(Res.string.library_empty_filter), stringResource(Res.string.library_clear_filters), model::clearFilters)
                    !ui.allHeadphones && ui.search.isBlank() && ui.headphones != null ->
                        EmptyState(stringResource(Res.string.library_empty_for), stringResource(Res.string.library_show_all)) { model.setAllHeadphones(true) }
                    else ->
                        EmptyState(stringResource(Res.string.library_empty_search), stringResource(Res.string.library_clear_search)) { model.setSearch("") }
                }
            }
            else -> {
                items(ui.profiles, key = { it.id }) { p -> row(p, !grouped) }
                if (ui.next != null || ui.moreFailed) item(key = "more") { more() }
            }
        }
        if (ui.hiddenCount > 0) item(key = "hidden") {
            Row(Modifier.fillMaxWidth().padding(vertical = if (desk) 14.dp else 4.dp), horizontalArrangement = Arrangement.Center) {
                QuietButton(
                    if (ui.showHidden) stringResource(Res.string.library_hide_hidden) else stringResource(Res.string.library_show_hidden, ui.hiddenCount),
                    { model.setShowHidden(!ui.showHidden) },
                )
            }
        }
    }
}

/** The name of a group in the list, with how many profiles it holds when that is known. */
@Composable
private fun GroupHeading(text: String, count: Int?) {
    val c = Ruru.colors
    val side = if (LocalDesk.current) 20.dp else 16.dp
    Row(Modifier.fillMaxWidth().padding(start = side, end = side, top = 18.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Txt(text, Ruru.type.title, c.ink, Modifier.weight(1f, fill = false).semantics { heading() }, maxLines = 2)
        if (count != null) Txt(count.toString(), Ruru.type.small, c.ink3, maxLines = 1)
    }
}

/**
 * The place where an owner's own profile for these headphones would go, while there is none: it says so, and offers to share the
 * person's own sound and (where the screen has a test to offer) to test their headphones. Hatched like the Sound page's add tile.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ShareSlot(headphones: String, onShare: (() -> Unit)?, onTest: (() -> Unit)?) {
    val c = Ruru.colors
    val side = if (LocalDesk.current) 12.dp else 16.dp
    FlowRow(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = side, vertical = 6.dp)
            .clip(Shapes.Tile)
            .drawBehind {
                drawRect(c.hover)
                drawHatch(c.line)
            }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).widthIn(min = 200.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Txt(stringResource(Res.string.library_slot_title, headphones), Ruru.type.bodyMedium, c.ink)
            Txt(stringResource(Res.string.library_slot_body), Ruru.type.small, c.ink2)
        }
        if (onTest != null) QuietButton(stringResource(Res.string.library_test_mine), onTest, small = true)
        if (onShare != null) PrimaryButton(stringResource(Res.string.library_share_mine), onShare, small = true)
    }
}

/** The last row of a grouped list: it opens the profiles made on every other headphone (the same as All headphones). */
@Composable
private fun OtherHeadphonesRow(onOpen: () -> Unit) {
    val c = Ruru.colors
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val fill = animateColorAsState(if (hovered) c.hover else Color.Transparent, hoverSpec())
    val side = if (LocalDesk.current) 20.dp else 16.dp
    val soft = c.lineSoft
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 12.dp)
            .fillBehind(fill)
            .drawBehind { drawRect(soft, Offset.Zero, Size(size.width, 1.dp.toPx())) }
            .focusRing(interaction, Shapes.Row)
            .clickable(role = Role.Button, interactionSource = interaction, indication = null, onClick = onOpen)
            .hoverable(interaction)
            .padding(horizontal = side, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Txt(stringResource(Res.string.library_group_other), Ruru.type.title, c.ink, maxLines = 2)
            Txt(stringResource(Res.string.library_group_other_hint), Ruru.type.small, c.ink3, maxLines = 2)
        }
        Canvas(Modifier.size(12.dp)) {
            val p = Path().apply {
                moveTo(size.width * 0.3f, size.height * 0.1f)
                lineTo(size.width * 0.75f, size.height / 2f)
                lineTo(size.width * 0.3f, size.height * 0.9f)
            }
            drawPath(p, c.ink2, style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

/** Search, the four sort tabs, the chips (Saved and the tags) and the All headphones switch: what narrows the list. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Controls(ui: LibraryUi, model: LibraryModel) {
    val c = Ruru.colors
    val soft = c.lineSoft
    Column(
        Modifier
            .fillMaxWidth()
            .drawBehind { drawRect(soft, Offset(0f, size.height - 1.dp.toPx()), Size(size.width, 1.dp.toPx())) }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        SearchField(ui.search, model::setSearch)
        SortTabs(ui.sort, enabled = !ui.showSaved, onSort = model::setSort)
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (ui.owner != null) {
                val text = stringResource(Res.string.library_more_from, ui.ownerName ?: stringResource(Res.string.library_credit_community_anon))
                FilterChip(text, selected = true, onClick = model::clearFilters, removable = true, hint = stringResource(Res.string.library_filter_remove))
            }
            FilterChip(stringResource(Res.string.library_chip_saved), ui.showSaved, { model.setShowSaved(!ui.showSaved) })
            for (tag in LibraryTags.SOUND) TagChip(tag, ui, model)
        }
        // The kinds of music are one row that slides, so the list still starts on the first screen of a phone.
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Txt(stringResource(Res.string.library_music), Ruru.type.small, c.ink3)
            for (tag in LibraryTags.ALL_MUSIC) TagChip(tag, ui, model)
        }
        val narrowing = !ui.showSaved && ui.owner == null
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            val label = stringResource(Res.string.library_all_headphones)
            Toggle(ui.allHeadphones || !narrowing, model::setAllHeadphones, label, enabled = ui.headphones != null && narrowing, touchTarget = !LocalDesk.current)
            Spacer(Modifier.size(10.dp))
            Column(Modifier.weight(1f)) {
                Txt(label, Ruru.type.body, c.ink)
                Txt(
                    if (narrowing && !ui.allHeadphones && ui.headphones != null) stringResource(Res.string.library_showing_for, ui.headphones) else " ",
                    Ruru.type.small, c.ink3, maxLines = 1,
                )
            }
        }
    }
}

/**
 * What narrows the list, on a computer: the sort control, the All headphones switch, the Saved chip and the tags, in one row that wraps,
 * with a hairline under it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DeskControls(ui: LibraryUi, model: LibraryModel) {
    val c = Ruru.colors
    val narrowing = !ui.showSaved && ui.owner == null
    val label = stringResource(Res.string.library_all_headphones)
    val sorts = LibrarySort.entries.map {
        it to stringResource(
            when (it) {
                LibrarySort.TOP -> Res.string.library_sort_top
                LibrarySort.TRENDING -> Res.string.library_sort_trending
                LibrarySort.NEW -> Res.string.library_sort_new
                LibrarySort.WEEK -> Res.string.library_sort_week
            },
        )
    }
    FlowRow(
        Modifier
            .fillMaxWidth()
            .drawBehind { drawRect(c.lineSoft, Offset(0f, size.height - 1.dp.toPx()), Size(size.width, 1.dp.toPx())) }
            .padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Segmented(sorts, ui.sort, model::setSort, stringResource(Res.string.library_sort_label), enabled = !ui.showSaved)
        Row(Modifier.padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Toggle(ui.allHeadphones || !narrowing, model::setAllHeadphones, label, enabled = ui.headphones != null && narrowing)
            Spacer(Modifier.width(8.dp))
            // The second line is always there once the headphones are known (drawn clear when it has nothing to say), so the group keeps its size
            // and flipping the switch never moves the chips beside it.
            val showing = ui.headphones?.let { stringResource(Res.string.library_showing_for, it) }
            val sayIt = narrowing && !ui.allHeadphones && showing != null
            Column {
                Txt(label, Ruru.type.small, c.ink2, maxLines = 1)
                Txt(showing ?: " ", Ruru.type.small, if (sayIt) c.ink3 else Color.Transparent, if (sayIt) Modifier else Modifier.clearAndSetSemantics { }, maxLines = 1)
            }
        }
        if (ui.owner != null) {
            val text = stringResource(Res.string.library_more_from, ui.ownerName ?: stringResource(Res.string.library_credit_community_anon))
            FilterChip(text, selected = true, onClick = model::clearFilters, removable = true, hint = stringResource(Res.string.library_filter_remove))
        }
        FilterChip(stringResource(Res.string.library_chip_saved), ui.showSaved, { model.setShowSaved(!ui.showSaved) })
        for (tag in LibraryTags.SOUND) TagChip(tag, ui, model)
        Txt(stringResource(Res.string.library_music), Ruru.type.small, c.ink3, Modifier.padding(start = 6.dp))
        for (tag in LibraryTags.ALL_MUSIC) TagChip(tag, ui, model)
    }
}

/**
 * The filter row of the list when the booth stands beside it: the sort tabs, then one menu for the sound tags and one for the music
 * tags (the card is too narrow for sixteen chips), and Saved. "All headphones" is a chip here only while it is on, to take off:
 * turning it on is the last row of the grouped list.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BoothControls(ui: LibraryUi, model: LibraryModel) {
    val c = Ruru.colors
    val sorts = LibrarySort.entries.map {
        it to stringResource(
            when (it) {
                LibrarySort.TOP -> Res.string.library_sort_top
                LibrarySort.TRENDING -> Res.string.library_sort_trending
                LibrarySort.NEW -> Res.string.library_sort_new
                LibrarySort.WEEK -> Res.string.library_sort_week
            },
        )
    }
    FlowRow(
        Modifier
            .fillMaxWidth()
            .drawBehind { drawRect(c.lineSoft, Offset(0f, size.height - 1.dp.toPx()), Size(size.width, 1.dp.toPx())) }
            .padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Segmented(sorts, ui.sort, model::setSort, stringResource(Res.string.library_sort_label), enabled = !ui.showSaved)
        if (ui.owner != null) {
            val text = stringResource(Res.string.library_more_from, ui.ownerName ?: stringResource(Res.string.library_credit_community_anon))
            FilterChip(text, selected = true, onClick = model::clearFilters, removable = true, hint = stringResource(Res.string.library_filter_remove))
        }
        if (ui.allHeadphones && ui.headphones != null && !ui.showSaved && ui.owner == null) {
            FilterChip(stringResource(Res.string.library_all_headphones), selected = true, onClick = { model.setAllHeadphones(false) }, removable = true, hint = stringResource(Res.string.library_filter_remove))
        }
        TagMenu(stringResource(Res.string.library_tag_sound), LibraryTags.SOUND, ui, model)
        TagMenu(stringResource(Res.string.library_music), LibraryTags.ALL_MUSIC, ui, model)
        FilterChip(stringResource(Res.string.library_chip_saved), ui.showSaved, { model.setShowSaved(!ui.showSaved) })
    }
}

/** A chip that opens a list of [tags] to choose one from. With one chosen it shows that tag's name, filled like a chosen chip. */
@Composable
private fun TagMenu(label: String, tags: Collection<String>, ui: LibraryUi, model: LibraryModel) {
    val c = Ruru.colors
    var open by remember { mutableStateOf(false) }
    val chosen = ui.tag?.takeIf { it in tags }
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val fill = animateColorAsState(if (chosen != null) c.ink else if (hovered || open) c.bark else Color.Transparent, hoverSpec())
    val ink = if (chosen != null) c.night else c.ink2
    val shown = chosen?.let { tagLabel(it) }
    Box {
        Row(
            Modifier
                .heightIn(min = 24.dp)
                .focusRing(interaction, ChipShape)
                .clip(ChipShape)
                .background(fill.value)
                .border(1.dp, if (chosen != null) c.ink else c.line, ChipShape)
                .clickable(role = Role.Button, interactionSource = interaction, indication = null) { open = !open }
                .hoverable(interaction)
                .semantics { contentDescription = if (shown != null) "$label: $shown" else label }
                .padding(horizontal = 10.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Txt(shown ?: label, Ruru.type.small, ink, maxLines = 1)
            Spacer(Modifier.width(6.dp))
            Canvas(Modifier.size(8.dp)) {
                val p = Path().apply {
                    moveTo(0f, size.height * 0.3f)
                    lineTo(size.width / 2f, size.height * 0.75f)
                    lineTo(size.width, size.height * 0.3f)
                }
                drawPath(p, ink, style = Stroke(1.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
        if (open) {
            val menuFocus = remember { FocusRequester() }
            Popup(popupPositionProvider = MenuPositionStart, onDismissRequest = { open = false }, properties = PopupProperties(focusable = true)) {
                // Escape closes the menu and nothing else, as in the row menu.
                LaunchedEffect(Unit) { runCatching { menuFocus.requestFocus() } }
                Column(
                    Modifier
                        .widthIn(min = 180.dp, max = 240.dp)
                        .clip(MenuShape)
                        .background(c.bough)
                        .border(1.dp, c.line, MenuShape)
                        .onPreviewKeyEvent { e ->
                            if (e.key == Key.Escape) {
                                if (e.type == KeyEventType.KeyDown) open = false
                                true
                            } else false
                        }
                        .focusRequester(menuFocus)
                        .focusable()
                        .padding(vertical = 6.dp),
                ) {
                    MenuItem(stringResource(Res.string.library_tag_any)) {
                        open = false
                        if (chosen != null) model.setTag(null)
                    }
                    for (t in tags) MenuItem(tagLabel(t)) {
                        open = false
                        model.setTag(if (ui.tag == t) null else t)
                    }
                }
            }
        }
    }
}

@Composable
private fun TagChip(tag: String, ui: LibraryUi, model: LibraryModel) =
    FilterChip(tagLabel(tag), ui.tag == tag, { model.setTag(if (ui.tag == tag) null else tag) })

@Composable
internal fun tagLabel(tag: String): String = when (tag) {
    "bass" -> stringResource(Res.string.library_tag_bass)
    "neutral" -> stringResource(Res.string.library_tag_neutral)
    "warm" -> stringResource(Res.string.library_tag_warm)
    "bright" -> stringResource(Res.string.library_tag_bright)
    "vocals" -> stringResource(Res.string.library_tag_vocals)
    "gaming" -> stringResource(Res.string.library_tag_gaming)
    "films" -> stringResource(Res.string.library_tag_films)
    "podcasts" -> stringResource(Res.string.library_tag_podcasts)
    LibraryTags.OTHER_MUSIC -> stringResource(Res.string.library_tag_other)
    else -> LibraryTags.MUSIC[tag] ?: tag
}

/**
 * Top, Trending, New, This week: one row of four equal segments when every label fits its segment on one line; when it does not (a narrow
 * phone, a long word in another language, large text) the same control becomes two rows of two and a label may wrap to a second line.
 * The chosen one is lifted on a lighter fill.
 */
@Composable
private fun SortTabs(sort: LibrarySort, enabled: Boolean, onSort: (LibrarySort) -> Unit) {
    val c = Ruru.colors
    val group = stringResource(Res.string.library_sort_label)
    val labels = LibrarySort.entries.map {
        when (it) {
            LibrarySort.TOP -> stringResource(Res.string.library_sort_top)
            LibrarySort.TRENDING -> stringResource(Res.string.library_sort_trending)
            LibrarySort.NEW -> stringResource(Res.string.library_sort_new)
            LibrarySort.WEEK -> stringResource(Res.string.library_sort_week)
        }
    }
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val style = Ruru.type.bodyMedium
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // Four segments share the width inside the 2 dp frame and three 2 dp gaps; each keeps 8 dp either side of its label.
        val cellPx = with(density) { ((maxWidth - 10.dp) / 4).toPx() }
        val padPx = with(density) { 16.dp.toPx() }
        val oneRow = labels.all { measurer.measure(it, style, maxLines = 1).size.width + padPx <= cellPx }
        Column(
            Modifier
                .fillMaxWidth()
                .clip(SegmentShape)
                .background(c.lineSoft)
                .border(1.dp, c.line, SegmentShape)
                .padding(2.dp)
                .alpha(if (enabled) 1f else 0.45f)
                .semantics { contentDescription = group },
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            val rows = if (oneRow) listOf(LibrarySort.entries) else LibrarySort.entries.chunked(2)
            for (row in rows) {
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    for (s in row) {
                        SortTab(labels[s.ordinal], s == sort, enabled, if (oneRow) 1 else 2, Modifier.weight(1f).fillMaxHeight()) { onSort(s) }
                    }
                }
            }
        }
    }
}

@Composable
private fun SortTab(label: String, chosen: Boolean, enabled: Boolean, maxLines: Int, modifier: Modifier, onClick: () -> Unit) {
    val c = Ruru.colors
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val fill = animateColorAsState(if (chosen) c.bark else if (hovered && enabled) c.lineSoft else Color.Transparent, hoverSpec())
    Box(
        // A phone's thumb needs 48 dp; the tabs are that tall there (and the frame around them with them).
        modifier
            .heightIn(min = if (LocalDesk.current) 32.dp else 48.dp)
            .focusRing(interaction, SegmentShape)
            .clip(Shapes.Row)
            .background(fill.value)
            .then(if (chosen) Modifier.border(1.dp, c.line, Shapes.Row) else Modifier)
            .clickable(enabled = enabled, role = Role.Tab, interactionSource = interaction, indication = null, onClick = onClick)
            .hoverable(interaction)
            .semantics { selected = chosen }
            .padding(horizontal = 8.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Txt(label, if (chosen) Ruru.type.bodyMedium else Ruru.type.body, if (chosen) c.ink else c.ink2, maxLines = maxLines, align = TextAlign.Center)
    }
}

/** A filter chip: pill, 30 dp tall. Chosen is the ink fill (like the main button); [removable] adds a small cross. */
@Composable
internal fun FilterChip(text: String, selected: Boolean, onClick: () -> Unit, removable: Boolean = false, hint: String? = null) {
    val c = Ruru.colors
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val fill = animateColorAsState(if (selected) c.ink else if (hovered) c.bark else Color.Transparent, hoverSpec())
    val ink = if (selected) c.night else c.ink2
    val touch = !LocalDesk.current
    val act = Modifier
        .clickable(role = Role.Button, interactionSource = interaction, indication = null, onClick = onClick)
        .hoverable(interaction)
        .semantics {
            this.selected = selected
            if (hint != null) contentDescription = "$text. $hint"
        }
    Row(
        // On a phone the tappable area is at least 48 dp each way; the chip is drawn as before.
        Modifier
            .then(if (touch) act.minTouch() else Modifier)
            .heightIn(min = if (touch) 30.dp else 24.dp)
            .focusRing(interaction, ChipShape)
            .clip(ChipShape)
            .background(fill.value)
            .border(1.dp, if (selected) c.ink else c.line, ChipShape)
            .then(if (touch) Modifier else act)
            .padding(horizontal = if (touch) 12.dp else 10.dp, vertical = if (touch) 5.dp else 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Txt(text, Ruru.type.small, ink, maxLines = 1)
        if (removable) {
            Spacer(Modifier.width(6.dp))
            Canvas(Modifier.size(8.dp)) {
                val p = Path().apply {
                    moveTo(0f, 0f); lineTo(size.width, size.height)
                    moveTo(size.width, 0f); lineTo(0f, size.height)
                }
                drawPath(p, ink, style = Stroke(1.4.dp.toPx(), cap = StrokeCap.Round))
            }
        }
    }
}

/** The short message above the list. Never over a row; the person's last action is the only thing it says. */
@Composable
private fun NoticeBar(notice: LibraryNotice, onUndo: () -> Unit) {
    val c = Ruru.colors
    val text = when (notice) {
        LibraryNotice.LINK_COPIED -> stringResource(Res.string.library_notice_link)
        LibraryNotice.CODE_COPIED -> stringResource(Res.string.library_notice_code)
        LibraryNotice.REPORTED -> stringResource(Res.string.library_notice_reported)
        LibraryNotice.REPORT_FAILED -> stringResource(Res.string.library_notice_report_failed)
        LibraryNotice.HIDDEN -> stringResource(Res.string.library_notice_hidden)
    }
    val desk = LocalDesk.current
    Row(
        Modifier
            .fillMaxWidth()
            // A strip along the bottom of the pane: a hairline above it and no box.
            .drawBehind { drawRect(c.lineSoft, Offset.Zero, Size(size.width, 1.dp.toPx())) }
            .padding(horizontal = sectionSide(), vertical = if (desk) 6.dp else 4.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Txt(text, Ruru.type.small, c.ink2, Modifier.weight(1f))
        if (notice == LibraryNotice.HIDDEN) {
            Spacer(Modifier.width(8.dp))
            QuietButton(stringResource(Res.string.library_undo), onUndo)
        }
    }
}

/**
 * One plain sentence and one action. On a phone Ruru is bigger than anywhere else, blinking slowly now and then; on a computer the sentence and the
 * button are centred in the pane and the small owl in the header is the only one.
 */
@Composable
private fun EmptyState(text: String, action: String, onAction: () -> Unit) {
    val c = Ruru.colors
    val desk = LocalDesk.current
    Column(
        Modifier.fillMaxWidth().then(if (desk) Modifier.heightIn(min = 280.dp) else Modifier.padding(horizontal = 16.dp, vertical = 24.dp)).semantics { liveRegion = LiveRegionMode.Polite },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = if (desk) Arrangement.spacedBy(12.dp, Alignment.CenterVertically) else Arrangement.spacedBy(12.dp),
    ) {
        if (!desk) RuruOwl(72.dp)
        Txt(text, Ruru.type.body, c.ink2, Modifier.widthIn(max = 420.dp).padding(horizontal = 20.dp), align = TextAlign.Center)
        QuietButton(action, onAction)
    }
}

/** "AutoEq, measured by oratory1990", "Shared by Sam" or, for the profiles the library started with, "Starter from the app's maker": the line under a profile's title. */
@Composable
internal fun creditText(p: LibraryProfile): String = when {
    p.id in LibraryClient.STARTERS -> stringResource(Res.string.library_credit_starter)
    p.source == "autoeq" -> p.credit?.let(::measuredBy)?.let { stringResource(Res.string.library_credit_autoeq_by, it) } ?: stringResource(Res.string.library_credit_autoeq)
    p.sharedBy != null -> stringResource(Res.string.library_credit_community, p.sharedBy!!)
    p.owner != null -> stringResource(Res.string.library_credit_someone)
    else -> stringResource(Res.string.library_credit_community_anon)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProfileRow(
    p: LibraryProfile,
    voted: Boolean,
    voteFailed: Boolean,
    unvoteFailed: Boolean,
    mine: Boolean,
    saved: Boolean,
    hidden: Boolean,
    reported: Boolean,
    versionList: VersionList?,
    onAdd: (title: String, credit: String, code: String) -> Unit,
    onVote: () -> Unit,
    onUploader: (() -> Unit)?,
    onToggleVersions: () -> Unit,
    onRetryVersions: () -> Unit,
    onShare: () -> Unit,
    onCopyCode: () -> Unit,
    onSave: () -> Unit,
    onReport: (LibraryReason) -> Unit,
    onHide: () -> Unit,
    onManage: ((LibraryProfile) -> Unit)?,
    /** Plays a profile (this row's, or an earlier version of it), or puts the person's own sound back when it is the one playing. Null where nothing here can play one. */
    onPlay: ((LibraryProfile) -> Unit)?,
    playing: Boolean,
    secondsLeft: Int,
    /** False where the group's heading already names the headphones, so each row under it needn't. */
    named: Boolean = true,
) {
    val c = Ruru.colors
    val credit = creditText(p)
    // The curve is read once per profile; a code that cannot be read just has no preview (Add will say why).
    val bands = remember(p.code) { (EqProfileCodec.parse(p.code) as? EqProfileParse.Ok)?.profile?.bands() }
    // The row look of docs/DESIGN.md: 6dp corners, a hairline, and the hover tint under the pointer.
    val rowInteraction = remember { MutableInteractionSource() }
    val rowHovered by rowInteraction.collectIsHoveredAsState()
    val rowFill = animateColorAsState(if (rowHovered || playing) c.hover else Color.Transparent, hoverSpec())
    // The play button is on every row whose curve can be read.
    val play: (() -> Unit)? = if (onPlay != null && bands != null) ({ onPlay(p) }) else null
    if (LocalDesk.current) {
        // A flat row: the play button, the title, "headphones, credit" and the tags under it and, at the end, the curve, the upvote pill, the menu
        // and Add; a hairline under it. A narrow list (the booth beside it on a small window) leaves the curve out so the title keeps its room.
        val soft = c.lineSoft
        val pane = LocalPaneWidth.current
        val roomForCurve = pane == 0.dp || pane >= 560.dp
        val tags = p.tags.map { tagLabel(it) }.joinToString(", ")
        Column(
            Modifier
                .fillMaxWidth()
                .alpha(if (hidden) 0.55f else 1f)
                .fillBehind(rowFill)
                .drawBehind { drawRect(soft, Offset(0f, size.height - 1.dp.toPx()), Size(size.width, 1.dp.toPx())) }
                .hoverable(rowInteraction)
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (play != null) {
                    PlayButton(p.title, playing, secondsLeft, play)
                    Spacer(Modifier.width(12.dp))
                }
                Column(Modifier.weight(1f)) {
                    Txt(p.title, Ruru.type.bodyMedium, c.ink, maxLines = 1)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        p.headphones?.takeIf { named }?.let { Txt("$it, ", Ruru.type.small, c.ink3, Modifier.weight(1f, fill = false), maxLines = 1) }
                        Byline(credit, onUploader, Modifier.weight(1f, fill = false))
                        if (tags.isNotEmpty()) Txt(" · $tags", Ruru.type.small, c.ink3, maxLines = 1)
                    }
                    if (voteFailed) Txt(stringResource(Res.string.library_vote_failed), Ruru.type.small, c.alarm, maxLines = 2)
                    else if (unvoteFailed) Txt(stringResource(Res.string.library_unvote_failed), Ruru.type.small, c.alarm, maxLines = 2)
                }
                if (bands != null && roomForCurve) {
                    Spacer(Modifier.width(12.dp))
                    MiniCurve(bands, p.title, Modifier.size(width = 112.dp, height = 40.dp))
                }
                Spacer(Modifier.width(12.dp))
                VotePill(p.votes, voted, onVote)
                Spacer(Modifier.width(4.dp))
                RowMenu(p, mine, saved, hidden, reported, onShare, onCopyCode, onSave, onReport, onHide, onManage)
                Spacer(Modifier.width(4.dp))
                QuietButton(stringResource(Res.string.library_add), { onAdd(p.title, credit, p.code) }, small = true)
            }
            if (mine || p.note != null || p.versions > 1) {
                // Under the title, not under the play button, so the titles and their notes share one left edge.
                Column(Modifier.padding(start = if (play != null) PlaySize + 12.dp else 0.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (mine) TagChip(stringResource(Res.string.library_yours), strong = true)
                    p.note?.let { Txt(it, Ruru.type.small, c.ink3, maxLines = 2) }
                    if (p.versions > 1) VersionsBlock(p, versionList, onToggleVersions, onRetryVersions, onAdd, onPlay)
                }
            }
        }
        return
    }
    // A phone's row is flat too: no box, a hairline under it.
    val softLine = c.lineSoft
    Column(
        Modifier
            .fillMaxWidth()
            .alpha(if (hidden) 0.55f else 1f)
            .fillBehind(rowFill)
            .drawBehind { drawRect(softLine, Offset(0f, size.height - 1.dp.toPx()), Size(size.width, 1.dp.toPx())) }
            .hoverable(rowInteraction)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Txt(p.title, Ruru.type.bodyMedium, c.ink, maxLines = 2)
                p.headphones?.takeIf { named }?.let { Txt(it, Ruru.type.small, c.ink3, maxLines = 1) }
                Byline(credit, onUploader)
            }
            if (bands != null) {
                Spacer(Modifier.size(12.dp))
                MiniCurve(bands, p.title, Modifier.size(width = 112.dp, height = 40.dp))
            }
        }
        if (p.tags.isNotEmpty() || mine) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (mine) TagChip(stringResource(Res.string.library_yours), strong = true)
                for (t in p.tags) TagChip(tagLabel(t), strong = false)
            }
        }
        p.note?.let { Txt(it, Ruru.type.small, c.ink3, maxLines = 2) }
        if (p.versions > 1) VersionsBlock(p, versionList, onToggleVersions, onRetryVersions, onAdd, onPlay)
        // One line when it fits; when the text is large and the screen narrow, the menu and Add go to a second line instead of Add being cut short.
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            // The tappable area is wider than the drawn circle: it is moved out by the difference, so the circle starts where the text above it does.
            if (play != null) PlayButton(p.title, playing, secondsLeft, play, Modifier.offset(x = (PlaySize - 48.dp) / 2))
            VotePill(p.votes, voted, onVote, touchTarget = !LocalDesk.current)
            Box(Modifier.weight(1f)) {
                if (voteFailed) Txt(stringResource(Res.string.library_vote_failed), Ruru.type.small, c.alarm, maxLines = 2)
                else if (unvoteFailed) Txt(stringResource(Res.string.library_unvote_failed), Ruru.type.small, c.alarm, maxLines = 2)
            }
            RowMenu(p, mine, saved, hidden, reported, onShare, onCopyCode, onSave, onReport, onHide, onManage)
            QuietButton(stringResource(Res.string.library_add), { onAdd(p.title, credit, p.code) }, small = true)
        }
    }
}

/** "Shared by Sam", or the AutoEq credit. With an uploader it is a button that filters to their profiles, drawn underlined. */
@Composable
private fun Byline(text: String, onClick: (() -> Unit)?, modifier: Modifier = Modifier) {
    val c = Ruru.colors
    if (onClick == null) {
        Txt(text, Ruru.type.small, c.ink3, modifier, maxLines = if (LocalDesk.current) 1 else Int.MAX_VALUE)
        return
    }
    val hint = stringResource(Res.string.library_more_from_hint, text)
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier
            .focusRing(interaction, RoundedCornerShape(4.dp))
            .clickable(role = Role.Button, interactionSource = interaction, indication = null, onClick = onClick)
            .hoverable(interaction)
            .semantics { contentDescription = hint },
    ) {
        Txt(text, Ruru.type.small.copy(textDecoration = TextDecoration.Underline), c.ink3, maxLines = if (LocalDesk.current) 1 else Int.MAX_VALUE)
    }
}

/** A tag under the title: small, quiet, not a button. "Yours" is a little stronger. */
@Composable
private fun TagChip(text: String, strong: Boolean) {
    val c = Ruru.colors
    Box(
        Modifier
            .clip(ChipShape)
            .background(if (strong) c.eye.copy(alpha = 0.18f) else c.lineSoft)
            .padding(horizontal = 8.dp, vertical = 2.dp),
    ) {
        Txt(text, Ruru.type.small, if (strong) c.ink else c.ink2, maxLines = 1)
    }
}

/** "Version 3" and a quiet "Earlier versions (2)" that opens the older ones in place: when each was added, Add, and Try when it is offered. */
@Composable
private fun VersionsBlock(
    p: LibraryProfile,
    list: VersionList?,
    onToggle: () -> Unit,
    onRetry: () -> Unit,
    onAdd: (title: String, credit: String, code: String) -> Unit,
    onTry: ((LibraryProfile) -> Unit)?,
) {
    val c = Ruru.colors
    val open = list?.open == true
    val earlierCount = (p.versions - 1).coerceAtLeast(1)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            Txt(stringResource(Res.string.library_version, p.version), Ruru.type.mono, c.ink3, maxLines = 1)
            val interaction = remember { MutableInteractionSource() }
            Row(
                Modifier
                    .focusRing(interaction, RoundedCornerShape(4.dp))
                    .clickable(role = Role.Button, interactionSource = interaction, indication = null, onClick = onToggle)
                    .hoverable(interaction)
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Txt(
                    if (open) stringResource(Res.string.library_hide_earlier) else stringResource(Res.string.library_earlier_versions, earlierCount),
                    Ruru.type.small.copy(textDecoration = TextDecoration.Underline), c.ink2, maxLines = 2, modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(Modifier.width(5.dp))
                Canvas(Modifier.size(8.dp, 5.dp)) {
                    val path = Path().apply {
                        if (open) { moveTo(0f, size.height); lineTo(size.width / 2f, 0f); lineTo(size.width, size.height) }
                        else { moveTo(0f, 0f); lineTo(size.width / 2f, size.height); lineTo(size.width, 0f) }
                    }
                    drawPath(path, c.ink2, style = Stroke(1.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            }
        }
        if (list != null && list.open) {
            val earlier = list.items.filter { it.version < p.version }
            when {
                list.loading -> Txt(stringResource(Res.string.library_versions_loading), Ruru.type.small, c.ink3, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                list.failed -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Txt(stringResource(Res.string.library_versions_failed), Ruru.type.small, c.alarm, Modifier.weight(1f, fill = false))
                    QuietButton(stringResource(Res.string.action_try_again), onRetry)
                }
                else -> Column(
                    Modifier.fillMaxWidth().clip(SegmentShape).background(c.lineSoft).padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    for (v in earlier) EarlierVersionRow(p, v, onAdd, onTry)
                }
            }
        }
    }
}

@Composable
private fun EarlierVersionRow(p: LibraryProfile, v: LibraryVersion, onAdd: (title: String, credit: String, code: String) -> Unit, onTry: ((LibraryProfile) -> Unit)?) {
    val c = Ruru.colors
    val credit = creditText(p)
    Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Txt(stringResource(Res.string.library_version, v.version), Ruru.type.body, c.ink, maxLines = 1)
        Txt(LibraryClient.dateOf(v.createdAt) ?: "", Ruru.type.mono, c.ink3, Modifier.weight(1f), maxLines = 2)
        if (onTry != null) QuietButton(stringResource(Res.string.library_try_short), { onTry(p.copy(code = v.code, version = v.version)) }, small = true)
        QuietButton(stringResource(Res.string.library_add), { onAdd(p.title, credit, v.code) }, small = true)
    }
}

/** The one menu button on a row and what it opens. */
@Composable
private fun RowMenu(
    p: LibraryProfile,
    mine: Boolean,
    saved: Boolean,
    hidden: Boolean,
    reported: Boolean,
    onShare: () -> Unit,
    onCopyCode: () -> Unit,
    onSave: () -> Unit,
    onReport: (LibraryReason) -> Unit,
    onHide: () -> Unit,
    onManage: ((LibraryProfile) -> Unit)?,
) {
    val c = Ruru.colors
    var open by remember { mutableStateOf(false) }
    var reporting by remember { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val fill = animateColorAsState(if (hovered || open) c.bark else Color.Transparent, hoverSpec())
    val label = stringResource(Res.string.library_menu)
    val touch = !LocalDesk.current
    val act = Modifier
        .clickable(role = Role.Button, interactionSource = interaction, indication = null) { reporting = false; open = !open }
        .hoverable(interaction)
        .semantics { contentDescription = label }
    Box {
        Box(
            // On a phone the tappable area is at least 48 dp each way; the button is drawn as before.
            Modifier
                .then(if (touch) act.minTouch() else Modifier)
                .pressSpring(interaction)
                .size(32.dp)
                .focusRing(interaction, Shapes.Row)
                .clip(Shapes.Row)
                .background(fill.value)
                .then(if (touch) Modifier else act),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.size(16.dp)) {
                val r = 1.6.dp.toPx()
                for (i in 0..2) drawCircle(c.ink2, r, Offset(size.width * (0.18f + 0.32f * i), size.height / 2f))
            }
        }
        if (open) {
            val menuFocus = remember { FocusRequester() }
            Popup(popupPositionProvider = MenuPosition, onDismissRequest = { open = false }, properties = PopupProperties(focusable = true)) {
                // Escape closes the menu and nothing else: the key is taken here, so the page behind it (which goes back on Escape) never sees it.
                LaunchedEffect(Unit) { runCatching { menuFocus.requestFocus() } }
                Column(
                    Modifier
                        .widthIn(min = 200.dp, max = 260.dp)
                        .clip(MenuShape)
                        .background(c.bough)
                        .border(1.dp, c.line, MenuShape)
                        .onPreviewKeyEvent { e ->
                            if (e.key == Key.Escape) {
                                if (e.type == KeyEventType.KeyDown) { open = false; reporting = false }
                                true
                            } else false
                        }
                        .focusRequester(menuFocus)
                        .focusable()
                        .padding(vertical = 6.dp),
                ) {
                    val close = { open = false }
                    if (reporting) {
                        Txt(stringResource(Res.string.library_report_title), Ruru.type.small, c.ink3, Modifier.padding(horizontal = 14.dp, vertical = 6.dp))
                        MenuItem(stringResource(Res.string.library_reason_name)) { close(); onReport(LibraryReason.NAME) }
                        MenuItem(stringResource(Res.string.library_reason_sound)) { close(); onReport(LibraryReason.SOUND) }
                        MenuItem(stringResource(Res.string.library_reason_spam)) { close(); onReport(LibraryReason.SPAM) }
                        MenuItem(stringResource(Res.string.library_back)) { reporting = false }
                    } else {
                        MenuItem(stringResource(Res.string.library_share_link)) { close(); onShare() }
                        MenuItem(stringResource(Res.string.library_copy_code)) { close(); onCopyCode() }
                        MenuItem(if (saved) stringResource(Res.string.library_unsave) else stringResource(Res.string.library_save)) { close(); onSave() }
                        if (onManage != null) MenuItem(stringResource(Res.string.library_manage)) { close(); onManage(p) }
                        if (!mine) {
                            // AutoEq rows have no uploader to report: only the community's profiles can be reported.
                            if (p.source != "autoeq") {
                                if (reported) MenuItem(stringResource(Res.string.library_reported), enabled = false) { }
                                else MenuItem(stringResource(Res.string.library_report)) { reporting = true }
                            }
                            MenuItem(if (hidden) stringResource(Res.string.library_unhide) else stringResource(Res.string.library_hide)) { close(); onHide() }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MenuItem(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    val c = Ruru.colors
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val fill = animateColorAsState(if (hovered && enabled) c.bark else Color.Transparent, hoverSpec())
    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 40.dp)
            .focusRing(interaction, RoundedCornerShape(6.dp))
            .background(fill.value)
            .clickable(enabled = enabled, role = Role.Button, interactionSource = interaction, indication = null, onClick = onClick)
            .hoverable(interaction)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Txt(text, Ruru.type.body, if (enabled) c.ink else c.ink3, maxLines = 2)
    }
}

/** Under the button, right edges together; above it when there is no room below; always inside the window. */
private object MenuPosition : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val gap = 4
        val x = (anchorBounds.right - popupContentSize.width).coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0))
        var y = anchorBounds.bottom + gap
        if (y + popupContentSize.height > windowSize.height) y = anchorBounds.top - popupContentSize.height - gap
        return IntOffset(x, y.coerceIn(0, (windowSize.height - popupContentSize.height).coerceAtLeast(0)))
    }
}

/** Under the button, left edges together (a menu opened from the filter row); above it when there is no room below; always inside the window. */
private object MenuPositionStart : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val gap = 4
        val x = anchorBounds.left.coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0))
        var y = anchorBounds.bottom + gap
        if (y + popupContentSize.height > windowSize.height) y = anchorBounds.top - popupContentSize.height - gap
        return IntOffset(x, y.coerceIn(0, (windowSize.height - popupContentSize.height).coerceAtLeast(0)))
    }
}

/** A small picture of the curve: the bands' own shape on a fixed 12 dB scale, with the 0 dB hairline. Nothing moves. */
@Composable
internal fun MiniCurve(bands: List<io.github.langkurst.ruru.dsp.ParametricBand>, name: String, modifier: Modifier = Modifier) {
    val c = Ruru.colors
    val description = stringResource(Res.string.library_curve_preview, name)
    val gains = remember(bands) {
        val r = EqResponse(bands, 0.0)
        val fs = EqResponse.logSpaced(MINI_POINTS, ProEq.MIN_FREQUENCY_HZ, ProEq.MAX_FREQUENCY_HZ)
        fs to DoubleArray(fs.size) { r.magnitudeDb(fs[it]) }
    }
    Canvas(modifier.semantics { contentDescription = description }) {
        val (freqs, gs) = gains
        val lnMin = ln(ProEq.MIN_FREQUENCY_HZ)
        val span = ln(ProEq.MAX_FREQUENCY_HZ) - lnMin
        val mid = size.height / 2f
        val reach = 9f
        drawLine(c.ink4, Offset(0f, mid), Offset(size.width, mid), 1.dp.toPx())
        val path = Path()
        for (i in freqs.indices) {
            val x = ((ln(freqs[i]) - lnMin) / span).toFloat() * size.width
            val y = (mid - (gs[i].toFloat().coerceIn(-reach, reach) / reach) * (mid - 2.dp.toPx()))
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, c.ink, style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

private const val MINI_POINTS = 64

@Composable
private fun SearchField(value: String, onChange: (String) -> Unit, compact: Boolean = false) {
    val c = Ruru.colors
    val hint = stringResource(Res.string.library_search_hint)
    BasicTextField(
        value = value,
        onValueChange = onChange,
        singleLine = true,
        textStyle = (if (compact) Ruru.type.small.copy(fontSize = 13.sp, lineHeight = 18.sp) else Ruru.type.body).copy(color = c.ink),
        cursorBrush = SolidColor(c.ink),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { }),
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = hint },
        decorationBox = { field ->
            Box(
                Modifier.fillMaxWidth().then(if (compact) Modifier.heightIn(min = 28.dp) else Modifier).clip(FieldShape).background(c.night).border(1.dp, c.line, FieldShape)
                    .padding(horizontal = if (compact) 10.dp else 12.dp, vertical = if (compact) 4.dp else 9.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (value.isEmpty()) Txt(hint, if (compact) Ruru.type.small.copy(fontSize = 13.sp, lineHeight = 18.sp) else Ruru.type.body, c.ink3, maxLines = 1)
                field()
            }
        },
    )
}

/**
 * The phone's way in: one flat row at the top of the Sound tab that opens the Library page. An icon, "Shared library", one line of what is in it
 * and a chevron; the whole row is the button. It sits in a flat section, with a hairline above it like the other sections.
 */
@Composable
internal fun LibraryLinkCard(onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val c = Ruru.colors
    val interaction = remember { MutableInteractionSource() }
    Panel(null, modifier) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .pressSpring(interaction, pressed = ROW_PRESS_SCALE)
                .focusRing(interaction, Shapes.Row)
                .clip(Shapes.Row)
                .clickable(role = Role.Button, interactionSource = interaction, indication = null, onClick = onOpen)
                .hoverable(interaction),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NavIconView(NavIcon.Library, c.ink2, 22.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Txt(stringResource(Res.string.library_link_title), Ruru.type.bodyMedium, c.ink, maxLines = 1)
                Txt(stringResource(Res.string.library_link_body), Ruru.type.small, c.ink3, maxLines = 2)
            }
            Spacer(Modifier.width(8.dp))
            val chevron = c.ink3
            Canvas(Modifier.size(12.dp)) {
                val p = Path().apply {
                    moveTo(size.width * 0.38f, size.height * 0.2f)
                    lineTo(size.width * 0.66f, size.height * 0.5f)
                    lineTo(size.width * 0.38f, size.height * 0.8f)
                }
                drawPath(p, chevron, style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
    }
}
