package io.github.langkurst.ruru.ios

import io.github.langkurst.ruru.app.eq.ProfilePrompter

/**
 * The Swift side (RuruApp.swift) calls this when iOS opens Ruru with a `.ruru-eq` file or a `ruru://eq/import?code=...` link. Both end
 * at the "Add this sound setting?" card, which shows the curve and changes nothing until Add is pressed. The link is read strictly (only that
 * address, only a code, with a size cap) and the file text is read the same way a pasted code is, so anything else is ignored.
 */
object IosIncomingProfiles {
    fun openLink(link: String) {
        ProfilePrompter.shared.proposeLink(link)
    }

    fun openFile(name: String, text: String) {
        ProfilePrompter.shared.proposeText(text, name)
    }
}
