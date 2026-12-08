package io.github.langkurst.ruru.ui.pages

import io.github.langkurst.ruru.ui.Shapes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import io.github.langkurst.ruru.app.eq.LibraryProfile
import io.github.langkurst.ruru.app.eq.ProEqModel
import io.github.langkurst.ruru.app.eq.ProEqUi
import io.github.langkurst.ruru.app.eq.ProfilePrompter
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import io.github.langkurst.ruru.ui.ButtonRow
import io.github.langkurst.ruru.ui.LocalPanelStyle
import io.github.langkurst.ruru.ui.PanelStyle
import io.github.langkurst.ruru.ui.PrimaryButton
import io.github.langkurst.ruru.ui.QuietButton
import io.github.langkurst.ruru.ui.Ruru
import io.github.langkurst.ruru.ui.Txt
import io.github.langkurst.ruru.ui.res.Res
import io.github.langkurst.ruru.ui.res.library_manage
import io.github.langkurst.ruru.ui.res.library_try
import io.github.langkurst.ruru.ui.res.preview_keep
import io.github.langkurst.ruru.ui.res.preview_trying
import io.github.langkurst.ruru.ui.res.preview_undo
import org.jetbrains.compose.resources.stringResource

/**
 * What the Library page's "Try for 30 seconds" does, or null where it cannot (the Pro EQ is missing or cannot run here), in which
 * case the page shows no such action. Trying plays the profile without saving anything; see [ProEqModel.startPreview].
 */
fun tryAction(proEq: ProEqModel?, ui: ProEqUi?): ((LibraryProfile) -> Unit)? =
    if (proEq == null || ui == null || !ui.canPreview) null else { p -> proEq.startPreview(p.code, p.title) }

/**
 * The bar shown while a profile is being tried: "Trying <title>, 24 s left", with Keep (goes through the "Add this profile?" card,
 * exactly like the library's Add) and Undo. Put it on the screen that holds the Library page. When this leaves the screen (the
 * person goes to another page), the trial ends and the sound they had comes back.
 */
@Composable
fun PreviewBar(model: ProEqModel, prompter: ProfilePrompter, modifier: Modifier = Modifier) {
    val ui by model.ui.collectAsState()
    DisposableEffect(model) { onDispose { model.stopPreview() } }
    val p = ui.preview ?: return
    val c = Ruru.colors
    val shape = Shapes.Panel
    // In a flat pane section the bar has no box: a hairline under it and the pane's own side padding.
    val flat = LocalPanelStyle.current == PanelStyle.Section
    val soft = c.lineSoft
    Row(
        modifier
            .fillMaxWidth()
            .then(
                if (flat) Modifier.drawBehind { drawRect(soft, Offset(0f, size.height - 1.dp.toPx()), Size(size.width, 1.dp.toPx())) }.padding(horizontal = 20.dp, vertical = 10.dp)
                else Modifier.clip(shape).background(c.bough).border(1.dp, c.line, shape).padding(horizontal = 14.dp, vertical = 10.dp),
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Txt(stringResource(Res.string.preview_trying, p.title, p.secondsLeft), Ruru.type.body, c.ink, Modifier.weight(1f).widthIn(min = 80.dp), maxLines = 2)
        ButtonRow {
            PrimaryButton(stringResource(Res.string.preview_keep), { model.keepPreview { code, title -> prompter.proposeText(code, source = title) } }, small = true)
            QuietButton(stringResource(Res.string.preview_undo), model::undoPreview, small = true)
        }
    }
}

/** The words of the Library row's "Try for 30 seconds" action (the page draws the button; this is its translated text). */
@Composable
fun tryLabel(): String = stringResource(Res.string.library_try)

/** The words of the Library row's action for the person's own profiles. */
@Composable
fun manageLabel(): String = stringResource(Res.string.library_manage)
