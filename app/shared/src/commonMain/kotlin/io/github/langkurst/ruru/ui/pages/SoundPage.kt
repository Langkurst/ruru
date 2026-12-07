package io.github.langkurst.ruru.ui.pages

import androidx.compose.runtime.Composable
import io.github.langkurst.ruru.app.AppState
import io.github.langkurst.ruru.app.HeadsetController
import io.github.langkurst.ruru.ui.SoundPanes

/**
 * Sound, on a computer: the listening modes in a list pane and, beside it, what the headphones are doing now (the song, the volume,
 * the noise settings, the equaliser). See [SoundPanes]. [onOpenEqualiser] is null where the Equaliser page is not listed.
 */
@Composable
internal fun SoundPage(state: AppState, controller: HeadsetController, onOpenEqualiser: (() -> Unit)? = null) {
    SoundPanes(state, controller, onOpenEqualiser)
}
