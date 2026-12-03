@file:OptIn(ExperimentalLayoutApi::class)

package io.github.langkurst.ruru.ui.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import io.github.langkurst.ruru.app.eq.LibraryManageModel
import io.github.langkurst.ruru.app.eq.LibraryTags
import io.github.langkurst.ruru.app.eq.ManageMessage
import io.github.langkurst.ruru.app.eq.OwnerFailure
import io.github.langkurst.ruru.app.eq.OwnerKeys
import io.github.langkurst.ruru.ui.ButtonRow
import io.github.langkurst.ruru.ui.Panel
import io.github.langkurst.ruru.ui.PrimaryButton
import io.github.langkurst.ruru.ui.QuietButton
import io.github.langkurst.ruru.ui.Ruru
import io.github.langkurst.ruru.ui.Txt
import io.github.langkurst.ruru.ui.res.Res
import io.github.langkurst.ruru.ui.res.action_cancel
import io.github.langkurst.ruru.ui.res.mine_close
import io.github.langkurst.ruru.ui.res.mine_delete
import io.github.langkurst.ruru.ui.res.mine_delete_ask
import io.github.langkurst.ruru.ui.res.mine_delete_yes
import io.github.langkurst.ruru.ui.res.mine_err_not_found
import io.github.langkurst.ruru.ui.res.mine_err_offline
import io.github.langkurst.ruru.ui.res.mine_err_other
import io.github.langkurst.ruru.ui.res.mine_err_refused
import io.github.langkurst.ruru.ui.res.mine_err_same_curve
import io.github.langkurst.ruru.ui.res.mine_err_too_many
import io.github.langkurst.ruru.ui.res.mine_field_name
import io.github.langkurst.ruru.ui.res.mine_field_note
import io.github.langkurst.ruru.ui.res.mine_field_title
import io.github.langkurst.ruru.ui.res.mine_save
import io.github.langkurst.ruru.ui.res.mine_saved
import io.github.langkurst.ruru.ui.res.mine_tags
import io.github.langkurst.ruru.ui.res.mine_title
import io.github.langkurst.ruru.ui.res.mine_use_name
import io.github.langkurst.ruru.ui.res.mine_update_curve
import io.github.langkurst.ruru.ui.res.mine_update_hint
import io.github.langkurst.ruru.ui.res.mine_updated
import io.github.langkurst.ruru.ui.res.tag_bass
import io.github.langkurst.ruru.ui.res.tag_bright
import io.github.langkurst.ruru.ui.res.tag_films
import io.github.langkurst.ruru.ui.res.tag_gaming
import io.github.langkurst.ruru.ui.res.tag_neutral
import io.github.langkurst.ruru.ui.res.tag_podcasts
import io.github.langkurst.ruru.ui.res.tag_vocals
import io.github.langkurst.ruru.ui.res.tag_warm
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

private val FieldShape = RoundedCornerShape(7.dp)

/** The translated word for a tag slug, or the slug itself for one this version does not know. */
@Composable
internal fun tagLabel(slug: String): String = when (slug) {
    "bass" -> stringResource(Res.string.tag_bass)
    "neutral" -> stringResource(Res.string.tag_neutral)
    "warm" -> stringResource(Res.string.tag_warm)
    "bright" -> stringResource(Res.string.tag_bright)
    "vocals" -> stringResource(Res.string.tag_vocals)
    "gaming" -> stringResource(Res.string.tag_gaming)
    "films" -> stringResource(Res.string.tag_films)
    "podcasts" -> stringResource(Res.string.tag_podcasts)
    else -> slug
}

private fun failureText(f: OwnerFailure): StringResource = when (f) {
    OwnerFailure.NOT_FOUND -> Res.string.mine_err_not_found
    OwnerFailure.SAME_CURVE -> Res.string.mine_err_same_curve
    OwnerFailure.TOO_MANY -> Res.string.mine_err_too_many
    OwnerFailure.REFUSED -> Res.string.mine_err_refused
    OwnerFailure.OFFLINE -> Res.string.mine_err_offline
    OwnerFailure.OTHER -> Res.string.mine_err_other
}

/**
 * The sheet for one of the person's own library profiles: edit the title, note, name and up to three tags, send the sound in the
 * Pro EQ now as a new version, or delete the profile. Draws nothing while [model] has no profile open. The screen puts it where its
 * other cards go (above the page, below the title bar) and calls [LibraryManageModel.open] from the page's Manage action.
 */
@Composable
fun LibraryManageSheet(model: LibraryManageModel, modifier: Modifier = Modifier) {
    val ui by model.ui.collectAsState()
    if (!ui.open) return
    val c = Ruru.colors
    Panel(stringResource(Res.string.mine_title), modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            ManageField(stringResource(Res.string.mine_field_title), ui.title, model::setTitle, enabled = !ui.busy)
            ManageField(stringResource(Res.string.mine_field_note), ui.note, model::setNote, enabled = !ui.busy, singleLine = false)
            ManageField(stringResource(Res.string.mine_field_name), ui.name, model::setName, enabled = !ui.busy)
            if (ui.name.isEmpty() && ui.suggestedName.isNotEmpty()) {
                QuietButton(stringResource(Res.string.mine_use_name, ui.suggestedName), model::useSuggestedName, enabled = !ui.busy)
            }
            Txt(stringResource(Res.string.mine_tags), Ruru.type.small, c.ink3)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (slug in LibraryTags.all) {
                    val on = slug in ui.tags
                    // A fourth tag cannot be turned on until one is off, so the others are shown as unavailable.
                    val free = on || ui.tags.size < OwnerKeys.MAX_TAGS
                    DayChip(tagLabel(slug), on, enabled = free && !ui.busy, Modifier) { model.toggleTag(slug) }
                }
            }
            ButtonRow {
                PrimaryButton(stringResource(Res.string.mine_save), model::save, enabled = ui.canSave)
                QuietButton(stringResource(Res.string.mine_close), model::close)
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                QuietButton(stringResource(Res.string.mine_update_curve), model::updateToCurrent, enabled = !ui.busy)
                Txt(stringResource(Res.string.mine_update_hint), Ruru.type.small, c.ink3)
            }
            if (ui.askDelete) {
                Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Txt(stringResource(Res.string.mine_delete_ask), Ruru.type.body, c.ink)
                    ButtonRow {
                        QuietButton(stringResource(Res.string.mine_delete_yes), model::confirmDelete, danger = true)
                        QuietButton(stringResource(Res.string.action_cancel), model::cancelDelete)
                    }
                }
            } else {
                QuietButton(stringResource(Res.string.mine_delete), model::askDelete, enabled = !ui.busy, danger = true)
            }
            val text = when (val m = ui.message) {
                ManageMessage.Saved -> stringResource(Res.string.mine_saved)
                ManageMessage.Updated -> stringResource(Res.string.mine_updated)
                is ManageMessage.Failed -> stringResource(failureText(m.failure))
                null -> null
            }
            // One reserved line, so nothing below it jumps when the answer arrives.
            Box(Modifier.heightIn(min = 20.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
                if (text != null) Txt(text, Ruru.type.small, if (ui.message is ManageMessage.Failed) c.alarm else c.ink2)
            }
        }
    }
}

@Composable
private fun ManageField(label: String, value: String, onChange: (String) -> Unit, enabled: Boolean, singleLine: Boolean = true) {
    val c = Ruru.colors
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Txt(label, Ruru.type.small, c.ink3)
        BasicTextField(
            value = value,
            onValueChange = onChange,
            enabled = enabled,
            singleLine = singleLine,
            textStyle = Ruru.type.body.copy(color = if (enabled) c.ink else c.ink3),
            cursorBrush = SolidColor(c.ink),
            keyboardOptions = KeyboardOptions(imeAction = if (singleLine) ImeAction.Done else ImeAction.Default),
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
            decorationBox = { field ->
                Box(
                    Modifier.fillMaxWidth().heightIn(min = 36.dp).clip(FieldShape).background(c.night).border(1.dp, c.line, FieldShape)
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                ) { field() }
            },
        )
    }
}
