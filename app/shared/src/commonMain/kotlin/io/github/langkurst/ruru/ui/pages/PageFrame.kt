package io.github.langkurst.ruru.ui.pages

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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import io.github.langkurst.ruru.ui.PaneHeader
import io.github.langkurst.ruru.ui.cardMaxWidth
import io.github.langkurst.ruru.ui.PanelStyle
import io.github.langkurst.ruru.ui.Ruru
import io.github.langkurst.ruru.ui.Txt
import io.github.langkurst.ruru.ui.streamIn
import io.github.langkurst.ruru.ui.text
import io.github.langkurst.ruru.ui.res.*
import org.jetbrains.compose.resources.stringResource

/**
 * A page. On a computer it is one flat pane like the Sound page's: a 42dp [PaneHeader] with the page's title (and [headerEnd] at its end), then a scrolling body
 * in which every [Panel] is a flat section with a hairline above it (the [PanelStyle.Section] look). There is no page title in the body and no lead sentence.
 * On a phone it is the title, its sentence and the stack of panels inside the tab's own scrolling column, unchanged.
 */
@Composable
internal fun PageFrame(
    title: String,
    lead: String,
    state: AppState,
    controller: HeadsetController,
    headerEnd: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = Ruru.colors
    if (LocalDesk.current) {
        BoxWithConstraints(Modifier.fillMaxSize().background(c.night)) {
          CompositionLocalProvider(LocalPaneWidth provides maxWidth) {
            Column(Modifier.fillMaxSize()) {
            PaneHeader(title, startPad = 20.dp, end = headerEnd ?: {})
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
                val message = state.message
                if (message != null) {
                    Box(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 16.dp)) { MessageBar(message.text(), controller::dismissMessage) }
                }
                CompositionLocalProvider(LocalPanelStyle provides PanelStyle.Section) {
                    // Each section draws a hairline above itself; the first one is moved up under the header's own hairline so the two are one line.
                    // The sections rise in together when the page opens (the content is one block here, so it streams as index 0).
                    Column(Modifier.fillMaxWidth().offset(y = if (message == null) (-1).dp else 0.dp).streamIn(0)) { content() }
                }
            }
            }
          }
        }
    } else {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            state.message?.let { MessageBar(it.text(), controller::dismissMessage) }
            Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp)) {
                Txt(title, Ruru.type.pagePhone, c.ink, Modifier.semantics { heading() })
                Txt(lead, Ruru.type.body, c.ink3, Modifier.padding(top = 4.dp))
            }
            Column(Modifier.fillMaxWidth().streamIn(0), verticalArrangement = Arrangement.spacedBy(12.dp)) { content() }
        }
    }
}

/**
 * The body of a page whose feature is not built yet: its title, one sentence of what will be there, and
 * a plain note. Such a page is not in the navigation (see [PageAvailability]); this is only what a
 * feature replaces when it gets its content.
 */
@Composable
internal fun PlaceholderPage(title: String, lead: String, state: AppState, controller: HeadsetController) {
    PageFrame(title, lead, state, controller) {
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
        DeskPage.Night -> Res.string.page_night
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
