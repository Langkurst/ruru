package io.github.langkurst.ruru.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.langkurst.ruru.app.CallNotice
import io.github.langkurst.ruru.ui.res.Res
import io.github.langkurst.ruru.ui.res.call_notice_back
import io.github.langkurst.ruru.ui.res.call_notice_in
import io.github.langkurst.ruru.ui.res.call_notice_now
import io.github.langkurst.ruru.ui.res.call_notice_on
import io.github.langkurst.ruru.ui.res.call_notice_over
import io.github.langkurst.ruru.ui.res.call_notice_until
import org.jetbrains.compose.resources.stringResource

/** As wide as the mini player, which has the same corner. */
val CallNoticeWidth = MiniPlayerWidth

/** What the corner of the screen says when a call changed the headphones: which program, which mode, and a button that undoes it. */
@Composable
fun CallNoticeCard(notice: CallNotice, onBack: () -> Unit) {
    val c = Ruru.colors
    val title = when (notice) {
        is CallNotice.Started -> notice.app?.let { stringResource(Res.string.call_notice_in, it) } ?: stringResource(Res.string.call_notice_on)
        is CallNotice.Over -> stringResource(Res.string.call_notice_over)
    }
    val line = when (notice) {
        is CallNotice.Started -> stringResource(Res.string.call_notice_until, modeName(notice.now))
        is CallNotice.Over -> stringResource(Res.string.call_notice_now, modeName(notice.now))
    }
    CompositionLocalProvider(LocalDesk provides true) {
        Row(
            Modifier.width(CallNoticeWidth).clip(Shapes.Panel).background(c.bough).border(1.dp, c.line, Shapes.Panel).padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Txt(title, Ruru.type.section, c.ink, maxLines = 1)
                Txt(line, Ruru.type.small, c.ink2, maxLines = 2)
            }
            if (notice is CallNotice.Started) QuietButton(stringResource(Res.string.call_notice_back, modeName(notice.before)), onBack, Modifier.widthIn(max = 190.dp))
        }
    }
}
