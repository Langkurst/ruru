package io.github.langkurst.ruru.app.eq

import io.github.langkurst.ruru.app.RURU_VERSION
import io.github.langkurst.ruru.app.update.JdkUpdateHttp
import io.github.langkurst.ruru.app.update.UpdateHttp
import java.io.IOException

/** Computers: through the updater's one HTTP file, with redirects refused (the library's answers never move). */
actual fun systemLibraryTransport(): LibraryTransport = UpdateHttpTransport(JdkUpdateHttp("Ruru/$RURU_VERSION", followRedirects = false))

/** [LibraryTransport] over an [UpdateHttp] (also what the tests stand in for). */
class UpdateHttpTransport(private val http: UpdateHttp) : LibraryTransport {
    override fun get(url: String, maxBytes: Int): String = capped(url, maxBytes) { http.getText(url) }

    override fun post(url: String, json: String, maxBytes: Int): String = capped(url, maxBytes) { http.postJson(url, json) }

    private fun capped(url: String, max: Int, call: () -> String): String {
        if (!url.startsWith(LibraryClient.BASE + "/")) throw LibraryException("Only the library's own https address is used")
        val text = try {
            call()
        } catch (e: IOException) {
            throw LibraryException("The library could not be reached", e)
        }
        if (text.length > max) throw LibraryException("The library's answer is too large")
        return text
    }
}
