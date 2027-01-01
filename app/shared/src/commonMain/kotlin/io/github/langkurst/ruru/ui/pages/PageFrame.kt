package io.github.langkurst.ruru.ui.pages

import androidx.compose.foundation.layout.width
import io.github.langkurst.ruru.ui.RoundIconButton
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.langkurst.ruru.app.AppState
import io.github.langkurst.ruru.app.DeskPage
import io.github.langkurst.ruru.app.HeadsetController
import io.github.langkurst.ruru.ui.LocalDesk
import io.github.langkurst.ruru.ui.LocalPaneWidth
import io.github.langkurst.ruru.ui.LocalPanelStyle
import io.github.langkurst.ruru.ui.MessageBar
import io.github.langkurst.ruru.ui.Panel
import io.github.langkurst.ruru.ui.CardGap
import io.github.langkurst.ruru.ui.DeskMargin
import io.github.langkurst.ruru.ui.PaneHeader
import io.github.langkurst.ruru.ui.cardMaxWidth
import io.github.langkurst.ruru.ui.PanelStyle
import io.github.langkurst.ruru.ui.Ruru
import io.github.langkurst.ruru.ui.Txt
import io.github.langkurst.ruru.ui.streamIn
import io.github.langkurst.ruru.ui.text
import io.github.langkurst.ruru.ui.res.*
import org.jetbrains.compose.resources.stringResource

/** The widest the cards of a computer page get. */
internal val PageMaxWidth = 940.dp

/**
 * A page. On a computer: its title in big letters (and [headerEnd] at its end), then every [Panel] as a card, all scrolling together. On a phone: one flat
 * pane, a 48dp [PaneHeader] with a 17sp title and every [Panel] a flat section with a hairline above it (the [PanelStyle.Section] look); the tab's own
 * column scrolls it. There is no lead sentence.
 */
@Composable
internal fun PageFrame(
    title: String,
    state: AppState,
    controller: HeadsetController,
    headerEnd: (@Composable RowScope.() -> Unit)? = null,
    /** A computer page that is a step in from another one: an arrow before the title goes back to it. */
    onBack: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = Ruru.colors
    if (LocalDesk.current) {
        // The page's name in big letters, then its panels as cards. On a wide window they keep a width that reads well, in the middle.
        Column(Modifier.fillMaxSize().background(c.night).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
            BoxWithConstraints(Modifier.widthIn(max = PageMaxWidth).fillMaxWidth().padding(horizontal = DeskMargin)) {
                CompositionLocalProvider(LocalPaneWidth provides maxWidth) {
                    Column(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = DeskMargin)) {
                        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(start = 4.dp, end = 4.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (onBack != null) {
                                RoundIconButton(NavIcon.Back, stringResource(Res.string.tools_lab_back), onClick = onBack)
                                Spacer(Modifier.width(12.dp))
                            }
                            Txt(title, Ruru.type.big, c.ink, Modifier.weight(1f).semantics { heading() }, maxLines = 1)
                            headerEnd?.invoke(this)
                        }
                        state.message?.let { Box(Modifier.fillMaxWidth().padding(bottom = CardGap)) { MessageBar(it.text(), controller::dismissMessage) } }
                        // The cards rise in together when the page opens (the content is one block here, so it streams as index 0).
                        Column(Modifier.fillMaxWidth().streamIn(0), verticalArrangement = Arrangement.spacedBy(CardGap)) { content() }
                    }
                }
            }
        }
    } else {
        // A phone: the same flat pane. The tab's column (see RuruScreen) scrolls and provides the section style and the pane's width.
        Column(Modifier.fillMaxWidth()) {
            PaneHeader(title, startPad = 16.dp, big = true, end = headerEnd ?: {})
            val message = state.message
            if (message != null) {
                Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) { MessageBar(message.text(), controller::dismissMessage) }
            }
            Column(Modifier.fillMaxWidth().offset(y = if (message == null) (-1).dp else 0.dp).streamIn(0)) { content() }
        }
    }
}

/**
 * The body of a page whose feature is not built yet: its title and a plain note. Such a page is not in the navigation (see [PageAvailability]);
 * this is only what a feature replaces when it gets its content.
 */
@Composable
internal fun PlaceholderPage(title: String, state: AppState, controller: HeadsetController) {
    PageFrame(title, state, controller) {
        Panel(null, Modifier.cardMaxWidth(460.dp)) {
            Txt(stringResource(Res.string.page_placeholder_note), Ruru.type.body, Ruru.colors.ink3)
        }
    }
}

/** What a page is called in the sidebar, the bottom bar and its own title. */
@Composable
internal fun pageTitle(page: DeskPage): String = stringResource(
    when (page) {
        DeskPage.Sound -> Res.string.page_sound
        DeskPage.Equaliser -> Res.string.panel_equaliser
        DeskPage.Library -> Res.string.page_library
        DeskPage.Night -> Res.string.night_panel_title
        DeskPage.Devices -> Res.string.page_devices
        DeskPage.Settings -> Res.string.panel_settings
        DeskPage.Tools -> Res.string.page_tools
        DeskPage.Sleep -> Res.string.page_sleep
        DeskPage.More -> Res.string.page_more
        DeskPage.About -> Res.string.page_about_title
        DeskPage.Status -> Res.string.page_sound
    },
)

internal fun pageIcon(page: DeskPage): NavIcon = when (page) {
    DeskPage.Sound -> NavIcon.Headphones
    DeskPage.Equaliser -> NavIcon.Sliders
    DeskPage.Library -> NavIcon.Library
    DeskPage.Night, DeskPage.Sleep -> NavIcon.Moon
    DeskPage.Devices -> NavIcon.Devices
    DeskPage.Tools -> NavIcon.Tools
    DeskPage.More -> NavIcon.More
    DeskPage.Settings, DeskPage.About, DeskPage.Status -> NavIcon.Gear
}

/**
 * Panels side by side in equal columns, all as tall as the tallest, with a 16dp gap. A panel on its
 * own keeps the width of one column rather than stretching across the page.
 */
@Composable
internal fun Columns(items: Int, content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        content()
        if (items < 2) Spacer(Modifier.weight(1f))
    }
}

/** One column of [Columns]: half the width, as tall as the row. */
internal fun RowScope.column(): Modifier = Modifier.weight(1f).fillMaxHeight()
