package io.github.langkurst.ruru.ui.pages

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.langkurst.ruru.app.AppState
import io.github.langkurst.ruru.app.HeadsetController
import io.github.langkurst.ruru.app.eq.LibraryModel
import io.github.langkurst.ruru.app.eq.LibraryProfile
import io.github.langkurst.ruru.app.eq.LibraryUi
import io.github.langkurst.ruru.app.eq.ProfilePrompter
import io.github.langkurst.ruru.dsp.EqProfileCodec
import io.github.langkurst.ruru.dsp.EqProfileParse
import io.github.langkurst.ruru.dsp.EqResponse
import io.github.langkurst.ruru.dsp.ProEq
import io.github.langkurst.ruru.ui.LocalDesk
import io.github.langkurst.ruru.ui.LocalReduceMotion
import io.github.langkurst.ruru.ui.MessageBar
import io.github.langkurst.ruru.ui.PrimaryButton
import io.github.langkurst.ruru.ui.QuietButton
import io.github.langkurst.ruru.ui.ROW_PRESS_SCALE
import io.github.langkurst.ruru.ui.Ruru
import io.github.langkurst.ruru.ui.RuruOwl
import io.github.langkurst.ruru.ui.Toggle
import io.github.langkurst.ruru.ui.Txt
import io.github.langkurst.ruru.ui.focusRing
import io.github.langkurst.ruru.ui.pressSpring
import io.github.langkurst.ruru.ui.res.*
import io.github.langkurst.ruru.ui.text
import kotlin.math.ln
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** The library, on every system that runs the app. Where a build has none, Browse opens the library page on the website. */
internal val LocalLibrary = androidx.compose.runtime.staticCompositionLocalOf<LibraryModel?> { null }

/** Takes the person to the Library page (its row in the sidebar, or the phone's Library tab); null where there is no library to show. */
internal val LocalOpenLibrary = androidx.compose.runtime.staticCompositionLocalOf<(() -> Unit)?> { null }

private val FieldShape = RoundedCornerShape(7.dp)
private val RowCardShape = RoundedCornerShape(11.dp)
private val ButtonShape = RoundedCornerShape(7.dp)

/**
 * The Library page: shared equaliser profiles, most upvoted first, narrowed to the connected headphones until "All headphones"
 * is on. The library is asked when the page is opened (the screen does that, once, whatever the window's width does) and when a person
 * searches, switches the filter or presses Try again, never before. Add hands the profile to [prompter], whose card shows the curve before anything is
 * applied. On a phone [onBack] is the Back button (the page is a step in from the Sound tab); on a computer it is null, the sidebar is the way out.
 *
 * Ruru the owl sits by the title and hops once when a profile has been added (after it is confirmed); in an empty or offline state it is bigger and blinks slowly.
 */
@Composable
internal fun LibraryPage(model: LibraryModel, prompter: ProfilePrompter, state: AppState, controller: HeadsetController, onBack: (() -> Unit)? = null) {
    val ui by model.ui.collectAsState()
    val c = Ruru.colors
    val desk = LocalDesk.current
    // The owl hops when a library profile has been added, not when Add is pressed (the person may still cancel).
    val added by prompter.added.collectAsState()
    var seenAdded by remember { mutableIntStateOf(added) }
    var hops by remember { mutableIntStateOf(0) }
    LaunchedEffect(added) {
        if (added != seenAdded) {
            seenAdded = added
            hops++
        }
    }
    Column(
        Modifier
            .fillMaxSize()
            .then(if (desk) Modifier.padding(horizontal = 32.dp, vertical = 28.dp) else Modifier),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        state.message?.let { MessageBar(it.text(), controller::dismissMessage) }
        if (onBack != null) Row { QuietButton(stringResource(Res.string.library_back), onBack) }
        Row(Modifier.fillMaxWidth().padding(bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Txt(stringResource(Res.string.page_library), Ruru.type.page, c.ink, Modifier.semantics { heading() })
                Txt(stringResource(Res.string.page_library_lead), Ruru.type.body, c.ink3, Modifier.padding(top = 4.dp).widthIn(max = 520.dp))
            }
            Spacer(Modifier.width(12.dp))
            RuruOwl(40.dp, hop = hops)
        }
        SearchField(ui.search, model::setSearch)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            val label = stringResource(Res.string.library_all_headphones)
            Toggle(ui.allHeadphones, model::setAllHeadphones, label, enabled = ui.headphones != null)
            Spacer(Modifier.size(10.dp))
            Column(Modifier.weight(1f)) {
                Txt(label, Ruru.type.body, c.ink)
                Txt(
                    if (!ui.allHeadphones && ui.headphones != null) stringResource(Res.string.library_showing_for, ui.headphones!!) else " ",
                    Ruru.type.small, c.ink3, maxLines = 1,
                )
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            PageBody(ui, model, onAdd = { credit, p ->
                prompter.proposeText(p.code, source = credit)
            })
        }
    }
}

/** The Library page for the sidebar layout: the library and the profile card come from the screen, the page itself is [LibraryPage]. */
@Composable
internal fun LibraryPageHost(state: AppState, controller: HeadsetController, onBack: (() -> Unit)? = null) {
    val model = LocalLibrary.current ?: return
    LibraryPage(model, LocalProfilePrompter.current, state, controller, onBack)
}

@Composable
private fun PageBody(ui: LibraryUi, model: LibraryModel, onAdd: (credit: String, profile: LibraryProfile) -> Unit) {
    val c = Ruru.colors
    when {
        ui.failed && ui.profiles.isEmpty() ->
            EmptyState(stringResource(Res.string.library_offline), stringResource(Res.string.action_try_again), model::retry)
        !ui.answered || (ui.loading && ui.profiles.isEmpty()) ->
            Txt(stringResource(Res.string.library_loading), Ruru.type.small, c.ink3, Modifier.padding(vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite })
        ui.profiles.isEmpty() -> {
            if (!ui.allHeadphones && ui.search.isBlank() && ui.headphones != null) {
                EmptyState(stringResource(Res.string.library_empty_for), stringResource(Res.string.library_show_all)) { model.setAllHeadphones(true) }
            } else {
                EmptyState(stringResource(Res.string.library_empty_search), stringResource(Res.string.library_clear_search)) { model.setSearch("") }
            }
        }
        else -> LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(ui.profiles, key = { it.id }) { p ->
                ProfileRow(p, voted = p.id in ui.voted, voteFailed = ui.voteFailed == p.id, onAdd = { credit -> onAdd(credit, p) }, onVote = { model.vote(p.id) })
            }
            if (ui.next != null || ui.failed) item {
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.Center) {
                    if (ui.failed) QuietButton(stringResource(Res.string.action_try_again), model::loadMore)
                    else QuietButton(stringResource(Res.string.library_show_more), model::loadMore, enabled = !ui.loadingMore)
                }
            }
        }
    }
}

/** One plain sentence, one action, and Ruru bigger than anywhere else, blinking slowly now and then. */
@Composable
private fun EmptyState(text: String, action: String, onAction: () -> Unit) {
    val c = Ruru.colors
    Column(
        Modifier.fillMaxWidth().padding(vertical = 16.dp).semantics { liveRegion = LiveRegionMode.Polite },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        RuruOwl(72.dp, idle = true)
        Txt(text, Ruru.type.body, c.ink2, Modifier.widthIn(max = 420.dp), align = TextAlign.Center)
        QuietButton(action, onAction)
    }
}

/** "AutoEq, measured by oratory1990" or "Shared by Sam": the line under a profile's title. */
@Composable
internal fun creditText(p: LibraryProfile): String = when {
    p.source == "autoeq" && p.credit != null -> stringResource(Res.string.library_credit_autoeq_by, p.credit)
    p.source == "autoeq" -> stringResource(Res.string.library_credit_autoeq)
    p.credit != null -> stringResource(Res.string.library_credit_community, p.credit)
    else -> stringResource(Res.string.library_credit_community_anon)
}

@Composable
private fun ProfileRow(p: LibraryProfile, voted: Boolean, voteFailed: Boolean, onAdd: (credit: String) -> Unit, onVote: () -> Unit) {
    val c = Ruru.colors
    val credit = creditText(p)
    // The curve is read once per profile; a code that cannot be read just has no preview (Add will say why).
    val bands = remember(p.code) { (EqProfileCodec.parse(p.code) as? EqProfileParse.Ok)?.profile?.bands() }
    Column(
        Modifier.fillMaxWidth().clip(RowCardShape).border(1.dp, c.line, RowCardShape).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Txt(p.title, Ruru.type.bodyMedium, c.ink, maxLines = 2)
                p.headphones?.let { Txt(it, Ruru.type.small, c.ink2, maxLines = 1) }
                Txt(credit, Ruru.type.small, c.ink3, maxLines = 1)
            }
            if (bands != null) {
                Spacer(Modifier.size(12.dp))
                MiniCurve(bands, p.title, Modifier.size(width = 112.dp, height = 40.dp))
            }
        }
        p.note?.let { Txt(it, Ruru.type.small, c.ink3, maxLines = 2) }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                VoteCount(p.votes)
                // A small owl by the count once this install has upvoted the profile; it blinks as the upvote goes in.
                Spacer(Modifier.width(6.dp))
                val seen = animateFloatAsState(if (voted) 1f else 0f, tween(if (LocalReduceMotion.current) 0 else 160), label = "voted owl")
                RuruOwl(18.dp, Modifier.graphicsLayer { alpha = seen.value }, blink = if (voted) 1 else 0)
            }
            if (voteFailed) Txt(stringResource(Res.string.library_vote_failed), Ruru.type.small, c.alarm, maxLines = 2, modifier = Modifier.weight(2f))
            UpvoteButton(voted, onVote)
            PrimaryButton(stringResource(Res.string.library_add), { onAdd(credit) })
        }
    }
}

/** "12 upvotes". When the number changes (a vote lands) the old one slides up and out and the new one rises in; reduced motion just swaps it. */
@Composable
private fun VoteCount(votes: Int) {
    val c = Ruru.colors
    val reduce = LocalReduceMotion.current
    AnimatedContent(
        targetState = votes,
        transitionSpec = {
            if (reduce) ContentTransform(EnterTransition.None, ExitTransition.None)
            else (slideInVertically(tween(180)) { it / 2 } + fadeIn(tween(180))) togetherWith (slideOutVertically(tween(140)) { -it / 2 } + fadeOut(tween(100)))
        },
        label = "votes",
    ) { v ->
        Txt(pluralStringResource(Res.plurals.library_votes, v, v), Ruru.type.small, c.ink2, maxLines = 1)
    }
}

/**
 * Upvote: an outlined button with an up arrow until this install has upvoted, then a filled one that says "Upvoted" (and does nothing
 * more). On the press the arrow pops (a short spring, drawn in a graphics layer), and the button dips like every other one.
 */
@Composable
private fun UpvoteButton(voted: Boolean, onClick: () -> Unit) {
    val c = Ruru.colors
    val reduce = LocalReduceMotion.current
    val interaction = remember { MutableInteractionSource() }
    val pop = remember { Animatable(1f) }
    val first = remember { voted }
    LaunchedEffect(voted) {
        if (voted != first && !reduce) {
            pop.animateTo(1.45f, tween(80))
            pop.animateTo(1f, spring(dampingRatio = 0.35f, stiffness = 500f))
        }
    }
    val fill = if (voted) c.ink else Color.Transparent
    val ink = if (voted) c.night else c.ink
    Row(
        Modifier
            .pressSpring(interaction, !voted)
            .heightIn(min = 32.dp)
            .focusRing(interaction, ButtonShape)
            .clip(ButtonShape)
            .background(fill)
            .border(1.dp, if (voted) c.ink else c.line, ButtonShape)
            .clickable(enabled = !voted, role = Role.Button, interactionSource = interaction, indication = null, onClick = onClick)
            .hoverable(interaction)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Canvas(Modifier.size(12.dp).graphicsLayer { scaleX = pop.value; scaleY = pop.value }) {
            val s = size.width
            val arrow = Path().apply {
                moveTo(s * 0.5f, s * 0.08f)
                lineTo(s * 0.94f, s * 0.86f)
                lineTo(s * 0.06f, s * 0.86f)
                close()
            }
            if (voted) drawPath(arrow, ink) else drawPath(arrow, ink, style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        Spacer(Modifier.width(6.dp))
        Txt(stringResource(if (voted) Res.string.library_upvoted else Res.string.library_upvote), Ruru.type.bodyMedium, ink, maxLines = 1)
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
private fun SearchField(value: String, onChange: (String) -> Unit) {
    val c = Ruru.colors
    val hint = stringResource(Res.string.library_search_hint)
    BasicTextField(
        value = value,
        onValueChange = onChange,
        singleLine = true,
        textStyle = Ruru.type.body.copy(color = c.ink),
        cursorBrush = SolidColor(c.ink),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { }),
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = hint },
        decorationBox = { field ->
            Box(Modifier.fillMaxWidth().clip(FieldShape).background(c.night).border(1.dp, c.line, FieldShape).padding(horizontal = 12.dp, vertical = 9.dp)) {
                if (value.isEmpty()) Txt(hint, Ruru.type.body, c.ink3, maxLines = 1)
                field()
            }
        },
    )
}

/**
 * The phone's way in: a card at the top of the Sound tab that opens the Library page. An icon, "Shared library", one line of what is in it
 * and a chevron; the whole card is the button.
 */
@Composable
internal fun LibraryLinkCard(onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val c = Ruru.colors
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier
            .fillMaxWidth()
            .pressSpring(interaction, pressed = ROW_PRESS_SCALE)
            .focusRing(interaction, RowCardShape)
            .clip(RowCardShape)
            .background(c.bough)
            .border(1.dp, c.line, RowCardShape)
            .clickable(role = Role.Button, interactionSource = interaction, indication = null, onClick = onOpen)
            .hoverable(interaction)
            .padding(horizontal = 14.dp, vertical = 12.dp),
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
