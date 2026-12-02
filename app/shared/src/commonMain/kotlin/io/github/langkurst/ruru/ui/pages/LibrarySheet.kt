package io.github.langkurst.ruru.ui.pages

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import io.github.langkurst.ruru.app.eq.LibraryModel
import io.github.langkurst.ruru.app.eq.LibraryProfile
import io.github.langkurst.ruru.app.eq.LibraryUi
import io.github.langkurst.ruru.app.eq.ProfilePrompter
import io.github.langkurst.ruru.dsp.EqProfileCodec
import io.github.langkurst.ruru.dsp.EqProfileParse
import io.github.langkurst.ruru.dsp.EqResponse
import io.github.langkurst.ruru.dsp.ProEq
import io.github.langkurst.ruru.ui.PrimaryButton
import io.github.langkurst.ruru.ui.QuietButton
import io.github.langkurst.ruru.ui.Ruru
import io.github.langkurst.ruru.ui.Toggle
import io.github.langkurst.ruru.ui.Txt
import io.github.langkurst.ruru.ui.moveSpec
import io.github.langkurst.ruru.ui.res.*
import kotlin.math.ln
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** The library, when this system can fetch it (a computer). Where there is none (a phone, which has no internet permission) Browse opens the website. */
internal val LocalLibrary = androidx.compose.runtime.staticCompositionLocalOf<LibraryModel?> { null }

private val SheetShape = RoundedCornerShape(14.dp)
private val SheetShapeBottom = RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp)
private val FieldShape = RoundedCornerShape(7.dp)
private val RowCardShape = RoundedCornerShape(11.dp)

/**
 * The Browse sheet: shared equaliser profiles, most upvoted first, narrowed to the connected headphones until "All headphones" is on.
 * Drawn over the window like the pairing question: a centred card on a computer, a sheet from the bottom on a phone. It fades and
 * rises (opacity and a few dp of travel, nothing that changes layout). Add hands the profile to [prompter], whose card shows the curve
 * before anything is applied. [wide] is a computer window (a centred card) as against a phone or a narrow window (a sheet from the bottom).
 */
@Composable
internal fun LibrarySheet(model: LibraryModel, prompter: ProfilePrompter, wide: Boolean, modifier: Modifier = Modifier) {
    val ui by model.ui.collectAsState()
    if (!ui.open) return
    val desk = wide
    var appeared by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { appeared = true }
    val shown by animateFloatAsState(if (appeared) 1f else 0f, moveSpec())
    Box(
        modifier
            .fillMaxSize()
            .graphicsLayer { alpha = shown }
            .background(Color.Black.copy(alpha = 0.5f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = model::close)
            .onPreviewKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown && e.key == Key.Escape) { model.close(); true } else false
            },
        contentAlignment = if (desk) Alignment.Center else Alignment.BottomCenter,
    ) {
        val c = Ruru.colors
        val shape = if (desk) SheetShape else SheetShapeBottom
        Column(
            Modifier
                .graphicsLayer { translationY = (1f - shown) * 16.dp.toPx() }
                .then(if (desk) Modifier.padding(24.dp).widthIn(max = 600.dp).fillMaxHeight(0.86f) else Modifier.fillMaxHeight(0.92f))
                .fillMaxWidth()
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {})
                .background(c.bough, shape)
                .border(1.dp, c.line, shape)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Txt(stringResource(Res.string.library_sheet_title), Ruru.type.title, c.ink, Modifier.weight(1f).semantics { heading() })
                QuietButton(stringResource(Res.string.library_close), model::close)
            }
            SearchField(ui.search, model::setSearch)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                val label = stringResource(Res.string.library_all_headphones)
                Toggle(ui.allHeadphones, model::setAllHeadphones, label, enabled = ui.headphones != null)
                Spacer(Modifier.size(10.dp))
                Column(Modifier.weight(1f)) {
                    Txt(label, Ruru.type.body, c.ink)
                    Txt(
                        if (!ui.allHeadphones && ui.headphones != null) stringResource(Res.string.library_showing_for, ui.headphones!!) else "\u00A0",
                        Ruru.type.small, c.ink3, maxLines = 1,
                    )
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                SheetBody(ui, model, prompter)
            }
        }
    }
}

@Composable
private fun SheetBody(ui: LibraryUi, model: LibraryModel, prompter: ProfilePrompter) {
    val c = Ruru.colors
    when {
        ui.failed && ui.profiles.isEmpty() -> Column(Modifier.fillMaxWidth().padding(vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Txt(stringResource(Res.string.library_offline), Ruru.type.body, c.ink2)
            Row { QuietButton(stringResource(Res.string.action_try_again), model::retry) }
        }
        !ui.answered || (ui.loading && ui.profiles.isEmpty()) ->
            Txt(stringResource(Res.string.library_loading), Ruru.type.small, c.ink3, Modifier.padding(vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite })
        ui.profiles.isEmpty() ->
            Txt(
                stringResource(if (!ui.allHeadphones && ui.search.isBlank()) Res.string.library_empty_for else Res.string.library_empty_search),
                Ruru.type.body, c.ink2, Modifier.padding(vertical = 8.dp).widthIn(max = 460.dp),
            )
        else -> LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(ui.profiles, key = { it.id }) { p ->
                ProfileRow(p, voted = p.id in ui.voted, voteFailed = ui.voteFailed == p.id, onAdd = { credit ->
                    prompter.proposeText(p.code, source = credit)
                    model.close()
                }, onVote = { model.vote(p.id) })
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
            Txt(pluralStringResource(Res.plurals.library_votes, p.votes, p.votes), Ruru.type.small, c.ink2, Modifier.weight(1f), maxLines = 1)
            if (voteFailed) Txt(stringResource(Res.string.library_vote_failed), Ruru.type.small, c.alarm, maxLines = 2, modifier = Modifier.weight(2f))
            QuietButton(stringResource(if (voted) Res.string.library_upvoted else Res.string.library_upvote), onVote, enabled = !voted)
            PrimaryButton(stringResource(Res.string.library_add), { onAdd(credit) })
        }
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
