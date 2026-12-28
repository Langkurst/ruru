package io.github.langkurst.ruru.ui.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.langkurst.ruru.app.eq.CommunityComment
import io.github.langkurst.ruru.app.eq.CommunityFailure
import io.github.langkurst.ruru.app.eq.CommunityModel
import io.github.langkurst.ruru.app.eq.CommunityNote
import io.github.langkurst.ruru.app.eq.SignInStep
import io.github.langkurst.ruru.ui.ButtonRow
import io.github.langkurst.ruru.ui.Panel
import io.github.langkurst.ruru.ui.PrimaryButton
import io.github.langkurst.ruru.ui.QuietButton
import io.github.langkurst.ruru.ui.Ruru
import io.github.langkurst.ruru.ui.Shapes
import io.github.langkurst.ruru.ui.Txt
import io.github.langkurst.ruru.ui.res.Res
import io.github.langkurst.ruru.ui.res.community_account_note
import io.github.langkurst.ruru.ui.res.community_close
import io.github.langkurst.ruru.ui.res.community_code
import io.github.langkurst.ruru.ui.res.community_code_sent
import io.github.langkurst.ruru.ui.res.community_compose
import io.github.langkurst.ruru.ui.res.community_delete
import io.github.langkurst.ruru.ui.res.community_delete_account
import io.github.langkurst.ruru.ui.res.community_downvote
import io.github.langkurst.ruru.ui.res.community_email
import io.github.langkurst.ruru.ui.res.community_empty
import io.github.langkurst.ruru.ui.res.community_err_code
import io.github.langkurst.ruru.ui.res.community_err_many
import io.github.langkurst.ruru.ui.res.community_err_new
import io.github.langkurst.ruru.ui.res.community_err_off
import io.github.langkurst.ruru.ui.res.community_err_offline
import io.github.langkurst.ruru.ui.res.community_err_other
import io.github.langkurst.ruru.ui.res.community_err_refused
import io.github.langkurst.ruru.ui.res.community_err_sign_in
import io.github.langkurst.ruru.ui.res.community_err_taken
import io.github.langkurst.ruru.ui.res.community_intro
import io.github.langkurst.ruru.ui.res.community_name_hint
import io.github.langkurst.ruru.ui.res.community_noted_down
import io.github.langkurst.ruru.ui.res.community_noted_report
import io.github.langkurst.ruru.ui.res.community_post
import io.github.langkurst.ruru.ui.res.community_removed
import io.github.langkurst.ruru.ui.res.community_reply
import io.github.langkurst.ruru.ui.res.community_report
import io.github.langkurst.ruru.ui.res.community_save_name
import io.github.langkurst.ruru.ui.res.community_send_code
import io.github.langkurst.ruru.ui.res.community_sign_in
import io.github.langkurst.ruru.ui.res.community_sign_out
import io.github.langkurst.ruru.ui.res.community_signed_in
import io.github.langkurst.ruru.ui.res.community_title
import io.github.langkurst.ruru.ui.res.library_show_more
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

private val FieldShape = Shapes.Row

private fun failureText(f: CommunityFailure): StringResource = when (f) {
    CommunityFailure.OFFLINE -> Res.string.community_err_offline
    CommunityFailure.BAD_CODE -> Res.string.community_err_code
    CommunityFailure.REFUSED -> Res.string.community_err_refused
    CommunityFailure.SIGN_IN -> Res.string.community_err_sign_in
    CommunityFailure.NOT_YET -> Res.string.community_err_new
    CommunityFailure.TAKEN -> Res.string.community_err_taken
    CommunityFailure.TOO_MANY -> Res.string.community_err_many
    CommunityFailure.NOT_SET_UP -> Res.string.community_err_off
    CommunityFailure.OTHER -> Res.string.community_err_other
}

/**
 * The comments on one profile, in the same flat sheet the Manage card uses (above the list, below the title bar). Signed out it asks for an
 * email, then the code that was emailed, then a name; signed in it shows the comments, a box to write one, and "Not for me" for the profile.
 * Draws nothing until a profile's menu opens it.
 */
@Composable
fun CommunitySheet(model: CommunityModel, modifier: Modifier = Modifier) {
    val ui by model.ui.collectAsState()
    if (!ui.open || ui.enabled != true) return
    val c = Ruru.colors
    Panel(stringResource(Res.string.community_title, ui.profileTitle), modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            when {
                !ui.signedIn -> {
                    Txt(stringResource(Res.string.community_intro), Ruru.type.small, c.ink2)
                    CField(stringResource(Res.string.community_email), ui.email, model::setEmail, !ui.busy, KeyboardType.Email)
                    if (ui.step == SignInStep.EMAIL) {
                        PrimaryButton(stringResource(Res.string.community_send_code), model::sendCode, enabled = !ui.busy && ui.email.contains('@'))
                    } else {
                        Txt(stringResource(Res.string.community_code_sent), Ruru.type.small, c.ink2)
                        CField(stringResource(Res.string.community_code), ui.code, model::setCode, !ui.busy, KeyboardType.Ascii)
                        ButtonRow {
                            PrimaryButton(stringResource(Res.string.community_sign_in), model::verify, enabled = !ui.busy && ui.code.length >= 8)
                            QuietButton(stringResource(Res.string.community_send_code), model::sendCode, enabled = !ui.busy)
                        }
                    }
                }
                ui.step == SignInStep.NAME || ui.name == null -> {
                    CField(stringResource(Res.string.community_name_hint), ui.nameInput, model::setNameInput, !ui.busy, KeyboardType.Ascii)
                    PrimaryButton(stringResource(Res.string.community_save_name), model::saveName, enabled = !ui.busy && ui.nameInput.trim().length >= 3)
                }
                else -> {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Txt(stringResource(Res.string.community_signed_in, ui.name.orEmpty()), Ruru.type.small, c.ink2, Modifier.weight(1f))
                        QuietButton(stringResource(Res.string.community_downvote), model::downvote, enabled = !ui.busy, small = true)
                        QuietButton(stringResource(Res.string.community_sign_out), model::signOut, small = true)
                    }
                }
            }
            val replying = ui.replyTo
            if (ui.signedIn && ui.name != null) {
                CField(stringResource(Res.string.community_compose), ui.compose, model::setCompose, !ui.busy, KeyboardType.Text, singleLine = false)
                PrimaryButton(stringResource(Res.string.community_post), model::post, enabled = !ui.busy && ui.compose.isNotBlank())
                if (replying != null) QuietButton(stringResource(Res.string.community_close), { model.replyTo(null) }, small = true)
            }
            if (ui.comments.isEmpty() && !ui.loading && ui.failure == null) Txt(stringResource(Res.string.community_empty), Ruru.type.small, c.ink3)
            for (comment in ui.comments) CommentRow(comment, ui.signedIn && ui.name != null, model)
            if (ui.next != null) QuietButton(stringResource(Res.string.library_show_more), model::loadMore, enabled = !ui.loading, small = true)
            val note = when (ui.note) {
                CommunityNote.REPORTED -> stringResource(Res.string.community_noted_report)
                CommunityNote.DOWNVOTED -> stringResource(Res.string.community_noted_down)
                null -> null
            }
            Box(Modifier.heightIn(min = 20.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
                val f = ui.failure
                if (f != null) Txt(stringResource(failureText(f)), Ruru.type.small, c.alarm)
                else if (note != null) Txt(note, Ruru.type.small, c.ink2)
            }
            if (ui.signedIn) {
                Txt(stringResource(Res.string.community_account_note), Ruru.type.small, c.ink3)
                var ask by remember { mutableStateOf(false) }
                QuietButton(stringResource(Res.string.community_delete_account), { if (ask) model.deleteAccount() else ask = true }, enabled = !ui.busy, danger = ask, onHold = model::deleteAccount)
            }
            QuietButton(stringResource(Res.string.community_close), model::close)
        }
    }
}

@Composable
private fun CommentRow(comment: CommunityComment, canAct: Boolean, model: CommunityModel) {
    val c = Ruru.colors
    Column(
        Modifier.fillMaxWidth().padding(start = if (comment.parent != null) 20.dp else 0.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Txt(comment.author, Ruru.type.bodyMedium, c.ink, maxLines = 1)
            Txt(comment.score.toString(), Ruru.type.mono, c.ink3)
        }
        if (comment.removed) Txt(stringResource(Res.string.community_removed), Ruru.type.small, c.ink3)
        else Txt(comment.body, Ruru.type.body, c.ink)
        if (canAct && !comment.removed) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Arrow("▲", comment.mine == 1) { model.voteComment(comment.id, 1) }
                Arrow("▼", comment.mine == -1) { model.voteComment(comment.id, -1) }
                QuietButton(stringResource(Res.string.community_reply), { model.replyTo(comment.id) }, small = true)
                if (comment.own) QuietButton(stringResource(Res.string.community_delete), { model.delete(comment.id) }, small = true, danger = true)
                else QuietButton(stringResource(Res.string.community_report), { model.report(comment.id) }, small = true)
            }
        }
    }
}

@Composable
private fun Arrow(glyph: String, on: Boolean, onClick: () -> Unit) {
    val c = Ruru.colors
    Box(
        Modifier.heightIn(min = 26.dp).clip(FieldShape).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 8.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center,
    ) { Txt(glyph, Ruru.type.small, if (on) c.ink else c.ink3) }
}

@Composable
private fun CField(label: String, value: String, onChange: (String) -> Unit, enabled: Boolean, keyboard: KeyboardType, singleLine: Boolean = true) {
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
            keyboardOptions = KeyboardOptions(keyboardType = keyboard, imeAction = if (singleLine) ImeAction.Done else ImeAction.Default),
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
