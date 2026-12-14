package io.github.langkurst.ruru.ui

import io.github.langkurst.ruru.app.HeadsetController
import io.github.langkurst.ruru.media.MediaAction
import io.github.langkurst.ruru.media.NowPlayingHub

/** A transport press from outside the window (the taskbar thumbnail's buttons): the same path as the player bar's buttons. */
fun pressTransport(action: MediaAction, controller: HeadsetController) {
    pressCardButton(action, if (controller.demo) NowPlayingHub.demoSource else NowPlayingHub.source, controller)
}
