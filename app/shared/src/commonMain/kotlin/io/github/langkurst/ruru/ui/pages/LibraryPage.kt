package io.github.langkurst.ruru.ui.pages

import io.github.langkurst.ruru.ui.Shapes
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.Canvas
import io.github.langkurst.ruru.ui.Segmented
import io.github.langkurst.ruru.ui.PaneHeader
import io.github.langkurst.ruru.ui.PanelStyle
import io.github.langkurst.ruru.ui.Panel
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
import androidx.compose.runtime.saveable.rememberSaveable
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
import io.github.langkurst.ruru.app.HeadsetController
import io.github.langkurst.ruru.app.eq.LibraryClient
import io.github.langkurst.ruru.app.eq.LibraryModel
import io.github.langkurst.ruru.app.eq.LibraryNotice
import io.github.langkurst.ruru.app.eq.LibraryProfile
import io.github.langkurst.ruru.app.eq.createCommunityModel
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
import io.github.langkurst.ruru.ui.QuietButton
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
 * [onTry] (when given) adds "Try for 30 seconds" to the menu and to earlier versions, and [onManage] adds "Manage" (edit and delete) to your own rows.
 *
 * Ruru the owl sits by the title and hops once when a profile has been added (after it is confirmed); in an empty or offline state it is bigger and blinks slowly.
 */
/** Stands in for the real community model (the picture tool and tests give it a fake one). Null in the app. */
val LocalCommunityOverride = androidx.compose.runtime.staticCompositionLocalOf<io.github.langkurst.ruru.app.eq.CommunityModel?> { null }

/** The community model while the Library page is up; the row menu reads it to offer Comments. Null elsewhere. */
internal val LocalCommunity = androidx.compose.runtime.staticCompositionLocalOf<io.github.langkurst.ruru.app.eq.CommunityModel?> { null }

@Composable
internal fun LibraryPage(
    model: LibraryModel,
    prompter: ProfilePrompter,
    state: AppState,
    controller: HeadsetController,
    onBack: (() -> Unit)? = null,
    ownerTag: String? = null,
    onTry: ((LibraryProfile) -> Unit)? = null,
    onManage: ((LibraryProfile) -> Unit)? = null,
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
        DeskLibrary(model, ui, prompter, state, controller, ownerTag, onTry, onManage, hops, cards)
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
        // The Try bar and the Manage sheet go here, above the list, so they are in view whichever row opened them.
        cards()
        Box(Modifier.weight(1f).fillMaxWidth()) {
            PageBody(ui, model, ownerTag, onTry, onManage, onAdd = { credit, code -> prompter.proposeText(code, source = credit) })
        }
        // The notice has its own strip under the list, so it never moves a row and never sits over one (the strip is there, empty, when there is no notice).
        Box(Modifier.fillMaxWidth().heightIn(min = 44.dp)) { ui.notice?.let { NoticeBar(it, onUndo = model::undoHide) } }
    }
}

/**
 * The Library page on a computer, as one flat pane: a 42dp header with the title, then at its end the search box and the small owl; under it the
 * filter and sort row, the Try bar and Manage sheet, the profiles as flat two-line rows with hairlines between them, and the notice strip at the bottom.
 */
@Composable
private fun DeskLibrary(
    model: LibraryModel,
    ui: LibraryUi,
    prompter: ProfilePrompter,
    state: AppState,
    controller: HeadsetController,
    ownerTag: String?,
    onTry: ((LibraryProfile) -> Unit)?,
    onManage: ((LibraryProfile) -> Unit)?,
    hops: Int,
    cards: @Composable () -> Unit,
) {
    val c = Ruru.colors
    BoxWithConstraints(Modifier.fillMaxSize().background(c.night)) {
        CompositionLocalProvider(LocalPaneWidth provides maxWidth, LocalPanelStyle provides PanelStyle.Section) {
            Column(Modifier.fillMaxSize()) {
                PaneHeader(stringResource(Res.string.page_library), startPad = 20.dp) {
                    Box(Modifier.widthIn(max = 280.dp).weight(1f, fill = false)) { SearchField(ui.search, model::setSearch, compact = true) }
                    Spacer(Modifier.width(12.dp))
                    RuruOwl(26.dp, hop = hops)
                }
                state.message?.let {
                    Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) { MessageBar(it.text(), controller::dismissMessage) }
                }
                // The Try bar and the Manage sheet go here, above the list, so they are in view whichever row opened them.
                cards()
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    PageBody(ui, model, ownerTag, onTry, onManage, onAdd = { credit, code -> prompter.proposeText(code, source = credit) })
                }
                // The notice has its own strip under the list, so it never moves a row and never sits over one (the strip is there, empty, when there is no notice).
                Box(Modifier.fillMaxWidth().heightIn(min = 40.dp)) { ui.notice?.let { NoticeBar(it, onUndo = model::undoHide) } }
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
    onTry: ((LibraryProfile) -> Unit)? = null,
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
    val override = LocalCommunityOverride.current
    val community = remember(model, override) { override ?: createCommunityModel(scope) { model.retry() } }
    LaunchedEffect(community) { community.probe() }
    CompositionLocalProvider(LocalCommunity provides community) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val cardsMax = maxHeight * 0.6f
        LibraryPage(
            model, prompter, state, controller, onBack, tag,
            onTry = onTry ?: tryAction(proEq, proUi),
            onManage = onManage ?: { p -> manage.open(OwnProfile(p.id, p.title, p.note, p.name, p.tags)) },
            cards = {
                // A long Manage sheet scrolls within its share of the page, so the list never shrinks to nothing on a small phone.
                Column(Modifier.fillMaxWidth().heightIn(max = cardsMax).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (proEq != null) PreviewBar(proEq, prompter)
                    LibraryManageSheet(manage)
                    CommunitySheet(community)
                    var dressing by rememberSaveable { mutableStateOf(false) }
                    OwlEditorButton(dressing) { dressing = !dressing }
                    if (dressing) OwlEditor()
                }
            },
        )
    }
    }
}

@Composable
private fun PageBody(
    ui: LibraryUi,
    model: LibraryModel,
    ownerTag: String?,
    onTry: ((LibraryProfile) -> Unit)?,
    onManage: ((LibraryProfile) -> Unit)?,
    onAdd: (credit: String, code: String) -> Unit,
) {
    val c = Ruru.colors
    val clipboard = LocalClipboardManager.current
    val owl = LocalOwlReactions.current
    // No visible row yet but more to ask for: ask (one page at a time; a failed ask stops here and offers Try again).
    LaunchedEffect(ui.next, ui.loadingMore, ui.moreFailed, ui.profiles.isEmpty(), ui.loading, ui.answered, ui.loadCount) {
        if (ui.answered && !ui.loading && ui.profiles.isEmpty() && ui.next != null && !ui.loadingMore && !ui.moreFailed) model.loadMore()
    }
    val desk = LocalDesk.current
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(0.dp)) {
        item(key = "intro") {
            Txt(stringResource(Res.string.library_intro), Ruru.type.small, c.ink2, Modifier.padding(horizontal = if (desk) 20.dp else 16.dp, vertical = 10.dp))
        }
        item(key = "controls") { if (desk) DeskControls(ui, model) else Controls(ui, model) }
        when {
            ui.failed && ui.profiles.isEmpty() -> item(key = "state") {
                EmptyState(stringResource(Res.string.library_offline), stringResource(Res.string.action_try_again), model::retry)
            }
            !ui.answered || (ui.loading && ui.profiles.isEmpty()) -> item(key = "state") {
                Txt(stringResource(Res.string.library_loading), Ruru.type.small, c.ink3, Modifier.padding(vertical = 8.dp, horizontal = sectionSide()).semantics { liveRegion = LiveRegionMode.Polite })
            }
            // Everything asked for so far is hidden (or filtered out here) but the library has more: ask for the next page rather than saying there is nothing.
            ui.profiles.isEmpty() && ui.next != null -> item(key = "state") {
                if (ui.moreFailed) EmptyState(stringResource(Res.string.library_offline), stringResource(Res.string.action_try_again), model::loadMore)
                else Txt(stringResource(Res.string.library_loading), Ruru.type.small, c.ink3, Modifier.padding(vertical = 8.dp, horizontal = sectionSide()).semantics { liveRegion = LiveRegionMode.Polite })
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
                items(ui.profiles, key = { it.id }) { p ->
                    val mine = ownerTag != null && p.owner == ownerTag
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
                        onTry = onTry,
                        onManage = if (mine) onManage else null,
                    )
                }
                if (ui.next != null || ui.moreFailed) item(key = "more") {
                    Row(Modifier.fillMaxWidth().padding(vertical = if (desk) 14.dp else 4.dp), horizontalArrangement = Arrangement.Center) {
                        if (ui.moreFailed) QuietButton(stringResource(Res.string.action_try_again), model::loadMore)
                        else QuietButton(stringResource(Res.string.library_show_more), model::loadMore, enabled = !ui.loadingMore)
                    }
                }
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
            for (tag in LibraryTags.ALL) {
                FilterChip(tagLabel(tag), ui.tag == tag, { model.setTag(if (ui.tag == tag) null else tag) })
            }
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
        for (tag in LibraryTags.ALL) {
            FilterChip(tagLabel(tag), ui.tag == tag, { model.setTag(if (ui.tag == tag) null else tag) })
        }
    }
}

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
    else -> tag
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
private fun FilterChip(text: String, selected: Boolean, onClick: () -> Unit, removable: Boolean = false, hint: String? = null) {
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

/** "AutoEq, measured by oratory1990" or "Shared by Sam": the line under a profile's title. */
@Composable
internal fun creditText(p: LibraryProfile): String = when {
    p.source == "autoeq" && p.credit != null -> stringResource(Res.string.library_credit_autoeq_by, p.credit)
    p.source == "autoeq" -> stringResource(Res.string.library_credit_autoeq)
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
    onAdd: (credit: String, code: String) -> Unit,
    onVote: () -> Unit,
    onUploader: (() -> Unit)?,
    onToggleVersions: () -> Unit,
    onRetryVersions: () -> Unit,
    onShare: () -> Unit,
    onCopyCode: () -> Unit,
    onSave: () -> Unit,
    onReport: (LibraryReason) -> Unit,
    onHide: () -> Unit,
    onTry: ((LibraryProfile) -> Unit)?,
    onManage: ((LibraryProfile) -> Unit)?,
) {
    val c = Ruru.colors
    val credit = creditText(p)
    // The curve is read once per profile; a code that cannot be read just has no preview (Add will say why).
    val bands = remember(p.code) { (EqProfileCodec.parse(p.code) as? EqProfileParse.Ok)?.profile?.bands() }
    // The row look of docs/DESIGN.md: 6dp corners, a hairline, and the hover tint under the pointer.
    val rowInteraction = remember { MutableInteractionSource() }
    val rowHovered by rowInteraction.collectIsHoveredAsState()
    val rowFill = animateColorAsState(if (rowHovered) c.hover else Color.Transparent, hoverSpec())
    if (LocalDesk.current) {
        // A flat row: the title, "headphones, credit" under it and, at the end, the curve, the upvote pill, the menu and Add; a hairline under it.
        val soft = c.lineSoft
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
                Column(Modifier.weight(1f)) {
                    Txt(p.title, Ruru.type.bodyMedium, c.ink, maxLines = 1)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        (if (p.forAll) stringResource(Res.string.library_for_all) else p.headphones)?.let { Txt("$it, ", Ruru.type.small, c.ink3, Modifier.weight(1f, fill = false), maxLines = 1) }
                        Byline(credit, onUploader, Modifier.weight(1f, fill = false))
                    }
                    if (voteFailed) Txt(stringResource(Res.string.library_vote_failed), Ruru.type.small, c.alarm, maxLines = 2)
                    else if (unvoteFailed) Txt(stringResource(Res.string.library_unvote_failed), Ruru.type.small, c.alarm, maxLines = 2)
                }
                if (bands != null) {
                    Spacer(Modifier.width(12.dp))
                    MiniCurve(bands, p.title, Modifier.size(width = 112.dp, height = 40.dp))
                }
                Spacer(Modifier.width(12.dp))
                VotePill(p.votes, voted, onVote)
                Spacer(Modifier.width(4.dp))
                RowMenu(p, mine, saved, hidden, reported, onShare, onCopyCode, onSave, onReport, onHide, onTry, onManage)
                Spacer(Modifier.width(4.dp))
                QuietButton(stringResource(Res.string.library_add), { onAdd(credit, p.code) }, small = true)
            }
            if (p.tags.isNotEmpty() || mine) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (mine) TagChip(stringResource(Res.string.library_yours), strong = true)
                    for (t in p.tags) TagChip(tagLabel(t), strong = false)
                }
            }
            p.note?.let { Txt(it, Ruru.type.small, c.ink3, maxLines = 2) }
            if (p.versions > 1) VersionsBlock(p, versionList, onToggleVersions, onRetryVersions, onAdd, onTry)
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
                (if (p.forAll) stringResource(Res.string.library_for_all) else p.headphones)?.let { Txt(it, Ruru.type.small, c.ink3, maxLines = 1) }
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
        if (p.versions > 1) VersionsBlock(p, versionList, onToggleVersions, onRetryVersions, onAdd, onTry)
        // One line when it fits; when the text is large and the screen narrow, the menu and Add go to a second line instead of Add being cut short.
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            VotePill(p.votes, voted, onVote, touchTarget = !LocalDesk.current)
            Box(Modifier.weight(1f)) {
                if (voteFailed) Txt(stringResource(Res.string.library_vote_failed), Ruru.type.small, c.alarm, maxLines = 2)
                else if (unvoteFailed) Txt(stringResource(Res.string.library_unvote_failed), Ruru.type.small, c.alarm, maxLines = 2)
            }
            RowMenu(p, mine, saved, hidden, reported, onShare, onCopyCode, onSave, onReport, onHide, onTry, onManage)
            QuietButton(stringResource(Res.string.library_add), { onAdd(credit, p.code) }, small = true)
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
    onAdd: (credit: String, code: String) -> Unit,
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
private fun EarlierVersionRow(p: LibraryProfile, v: LibraryVersion, onAdd: (credit: String, code: String) -> Unit, onTry: ((LibraryProfile) -> Unit)?) {
    val c = Ruru.colors
    val credit = creditText(p)
    Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Txt(stringResource(Res.string.library_version, v.version), Ruru.type.body, c.ink, maxLines = 1)
        Txt(LibraryClient.dateOf(v.createdAt) ?: "", Ruru.type.mono, c.ink3, Modifier.weight(1f), maxLines = 2)
        if (onTry != null) QuietButton(stringResource(Res.string.library_try_short), { onTry(p.copy(code = v.code, version = v.version)) }, small = true)
        QuietButton(stringResource(Res.string.library_add), { onAdd(credit, v.code) }, small = true)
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
    onTry: ((LibraryProfile) -> Unit)?,
    onManage: ((LibraryProfile) -> Unit)?,
) {
    val c = Ruru.colors
    val community = LocalCommunity.current
    val communityOn = community?.ui?.collectAsState()?.value?.enabled == true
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
                        if (onTry != null) MenuItem(stringResource(Res.string.library_try)) { close(); onTry(p) }
                        MenuItem(stringResource(Res.string.library_share_link)) { close(); onShare() }
                        MenuItem(stringResource(Res.string.library_copy_code)) { close(); onCopyCode() }
                        MenuItem(if (saved) stringResource(Res.string.library_unsave) else stringResource(Res.string.library_save)) { close(); onSave() }
                        if (onManage != null) MenuItem(stringResource(Res.string.library_manage)) { close(); onManage(p) }
                        if (communityOn) MenuItem(stringResource(Res.string.community_menu)) { close(); community?.open(p.id, p.title) }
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
