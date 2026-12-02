package io.github.langkurst.ruru.app.eq

import io.github.langkurst.ruru.app.update.UpdateHttp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * The profile library over the updater's one HTTP file. It owns no connection of its own: a list is a GET and an upvote a POST
 * through [UpdateHttp], to the two addresses in [LibraryClient] and nowhere else, and only when the person presses a button.
 */
class HttpLibraryApi(private val http: UpdateHttp) : LibraryApi {
    override suspend fun list(query: LibraryQuery): LibraryPage = withContext(Dispatchers.IO) {
        val text = try {
            http.getText(LibraryClient.listUrl(query))
        } catch (e: IOException) {
            throw LibraryException("The library could not be reached", e)
        }
        LibraryClient.parsePage(text) ?: throw LibraryException("The library sent something Ruru could not read")
    }

    override suspend fun vote(id: String, install: String): Int = withContext(Dispatchers.IO) {
        val text = try {
            http.postJson(LibraryClient.VOTE_URL, LibraryClient.voteBody(id, install))
        } catch (e: IOException) {
            throw LibraryException("The vote could not be sent", e)
        }
        LibraryClient.parseVotes(text) ?: throw LibraryException("The library's answer to the vote could not be read")
    }
}
