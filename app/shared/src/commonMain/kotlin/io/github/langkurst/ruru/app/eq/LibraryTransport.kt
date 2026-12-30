package io.github.langkurst.ruru.app.eq

import io.github.langkurst.ruru.app.HeadsetController
import io.github.langkurst.ruru.app.settings.createSettingsStore
import io.github.langkurst.ruru.app.tools.HeadphoneTest
import io.github.langkurst.ruru.app.tools.TransportTestSender
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The one way the profile library reaches the internet, the same on every system. Each system writes it once, in one file
 * (computers through the updater's own HTTP file, Android and iPhone through the system's own secure web library), and nothing else on
 * that system opens a connection. It only ever gets the requests [TransportLibraryApi], [TransportLibraryOwnerApi] and [TransportTestSender] make, after a button press.
 * Both calls block, so they are made off the main thread. They throw [LibraryException] on any failure, including a status
 * other than 200, a redirect, an address that is not https, or an answer bigger than the cap given.
 */
interface LibraryTransport {
    fun get(url: String, maxBytes: Int): String
    fun post(url: String, json: String, maxBytes: Int): String
}

/** This system's [LibraryTransport]. Making it opens no connection. */
expect fun systemLibraryTransport(): LibraryTransport

/**
 * The library over a [LibraryTransport]: GET /api/library, /api/library/makers and /api/versions, and POST /api/vote, /api/unvote and /api/report, at the project's own https
 * address and nowhere else (each system's transport also refuses any other address).
 */
class TransportLibraryApi(private val transport: LibraryTransport) : LibraryApi {
    override suspend fun list(query: LibraryQuery): LibraryPage {
        val text = ask { transport.get(LibraryClient.listUrl(query), LIST_MAX_BYTES) }
        return LibraryClient.parsePage(text) ?: throw LibraryException("The library sent something Wubwob could not read")
    }

    override suspend fun makers(): String = ask { transport.get(LibraryClient.MAKERS_URL, LIST_MAX_BYTES) }

    override suspend fun vote(id: String, install: String): Int {
        val text = ask { transport.post(LibraryClient.VOTE_URL, LibraryClient.voteBody(id, install), VOTE_MAX_BYTES) }
        return LibraryClient.parseVotes(text) ?: throw LibraryException("The library's answer to the vote could not be read")
    }

    override suspend fun unvote(id: String, install: String): Int {
        val text = ask { transport.post(LibraryClient.UNVOTE_URL, LibraryClient.voteBody(id, install), VOTE_MAX_BYTES) }
        return LibraryClient.parseVotes(text) ?: throw LibraryException("The library's answer to taking the vote back could not be read")
    }

    override suspend fun report(id: String, install: String, reason: LibraryReason) {
        val text = ask { transport.post(LibraryClient.REPORT_URL, LibraryClient.reportBody(id, install, reason), VOTE_MAX_BYTES) }
        if (!LibraryClient.parseOk(text)) throw LibraryException("The library's answer to the report could not be read")
    }

    override suspend fun versions(id: String): List<LibraryVersion> {
        val text = ask { transport.get(LibraryClient.versionsUrl(id), LIST_MAX_BYTES) }
        return LibraryClient.parseVersions(text) ?: throw LibraryException("The library sent something Wubwob could not read")
    }

    private suspend fun ask(call: () -> String): String = withContext(Dispatchers.Default) {
        try {
            call()
        } catch (e: LibraryException) {
            throw e
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            throw LibraryException("The library could not be reached", e)
        }
    }

    companion object {
        const val LIST_MAX_BYTES = 2 * 1024 * 1024
        const val VOTE_MAX_BYTES = 64 * 1024
    }
}

/** The library model for this system, which asks nothing until Browse is pressed. Only the apps' entry points make it. */
fun createLibraryModel(scope: CoroutineScope): LibraryModel = LibraryModel(TransportLibraryApi(systemLibraryTransport()), createSettingsStore(), scope)

/** The Manage sheet's model for this install's own uploads, on the same transport. It sends nothing until a button in the sheet is pressed. */
fun createLibraryManageModel(identity: OwnerIdentity, currentCode: () -> String, scope: CoroutineScope, onChanged: () -> Unit): LibraryManageModel =
    LibraryManageModel(TransportLibraryOwnerApi(systemLibraryTransport()) { identity.key() }, identity, currentCode, scope, onChanged)

/** "Test my headphones" on the same transport. It reads nothing, changes nothing and sends nothing until its own buttons are pressed. */
fun createHeadphoneTest(controller: HeadsetController, appVersion: String): HeadphoneTest =
    HeadphoneTest(controller, createSettingsStore(), TransportTestSender(systemLibraryTransport()), appVersion)
