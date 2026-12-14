package io.github.langkurst.ruru.ui.pages

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import io.github.langkurst.ruru.ui.res.Res
import io.github.langkurst.ruru.ui.res.owl_none
import io.github.langkurst.ruru.ui.res.owl_beanie
import io.github.langkurst.ruru.ui.res.owl_top_hat
import io.github.langkurst.ruru.ui.res.owl_bow
import io.github.langkurst.ruru.ui.res.owl_glasses
import io.github.langkurst.ruru.ui.res.owl_scarf
import io.github.langkurst.ruru.ui.res.owl_crown
import io.github.langkurst.ruru.ui.res.owl_flower
import io.github.langkurst.ruru.ui.res.owl_done
import io.github.langkurst.ruru.ui.res.owl_open
import io.github.langkurst.ruru.ui.res.owl_title
import io.github.langkurst.ruru.ui.res.owl_fur
import io.github.langkurst.ruru.ui.res.owl_note
import io.github.langkurst.ruru.ui.LocalOwlLook
import io.github.langkurst.ruru.ui.LocalOwlLookStore
import io.github.langkurst.ruru.ui.OwlAccessory
import io.github.langkurst.ruru.ui.OwlFur
import io.github.langkurst.ruru.ui.OwlLook
import io.github.langkurst.ruru.ui.OwlMark
import io.github.langkurst.ruru.ui.Panel
import io.github.langkurst.ruru.ui.QuietButton
import io.github.langkurst.ruru.ui.Ruru
import io.github.langkurst.ruru.ui.Txt
import io.github.langkurst.ruru.ui.Shapes
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

private fun OwlAccessory.label(): StringResource = when (this) {
    OwlAccessory.None -> Res.string.owl_none
    OwlAccessory.Beanie -> Res.string.owl_beanie
    OwlAccessory.TopHat -> Res.string.owl_top_hat
    OwlAccessory.Bow -> Res.string.owl_bow
    OwlAccessory.Glasses -> Res.string.owl_glasses
    OwlAccessory.Scarf -> Res.string.owl_scarf
    OwlAccessory.Crown -> Res.string.owl_crown
    OwlAccessory.Flower -> Res.string.owl_flower
}

/** The button that opens [OwlEditor]; it shows nothing when the app has no place to keep the look. */
@Composable
fun OwlEditorButton(open: Boolean, onToggle: () -> Unit) {
    if (LocalOwlLookStore.current == null) return
    QuietButton(stringResource(if (open) Res.string.owl_done else Res.string.owl_open), onToggle)
}

/** Pick the owl's fur and what it wears. Works with no account; the choice stays on this device. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OwlEditor(modifier: Modifier = Modifier) {
    val store = LocalOwlLookStore.current ?: return
    val look = store.look
    val c = Ruru.colors
    Panel(stringResource(Res.string.owl_title), modifier) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.Top) {
            // The preview wears the look being picked, whatever the rest of the app shows.
            CompositionLocalProvider(LocalOwlLook provides look) { OwlMark(150.dp) }
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Txt(stringResource(Res.string.owl_fur), Ruru.type.small, c.ink2)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (fur in OwlFur.entries) {
                        Box(
                            Modifier.size(32.dp).clip(CircleShape).background(fur.mid)
                                .border(if (fur == look.fur) 3.dp else 1.dp, if (fur == look.fur) c.ink else c.line, CircleShape)
                                .clickable { store.set(look.copy(fur = fur)) },
                        )
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (acc in OwlAccessory.entries) {
                        val on = acc == look.accessory
                        Box(
                            Modifier.heightIn(min = 36.dp).clip(Shapes.Row).background(if (on) c.ink else androidx.compose.ui.graphics.Color.Transparent)
                                .border(1.dp, if (on) c.ink else c.line, Shapes.Row)
                                .clickable { store.set(look.copy(accessory = acc)) }
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                            contentAlignment = Alignment.Center,
                        ) { Txt(stringResource(acc.label()), if (on) Ruru.type.bodyMedium else Ruru.type.body, if (on) c.night else c.ink2, maxLines = 1) }
                    }
                }
                Txt(stringResource(Res.string.owl_note), Ruru.type.small, c.ink3)
            }
        }
    }
}
