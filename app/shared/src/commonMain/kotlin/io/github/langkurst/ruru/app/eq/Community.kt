package io.github.langkurst.ruru.app.eq

import io.github.langkurst.ruru.app.settings.SettingsStore
import io.github.langkurst.ruru.app.settings.createSettingsStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * The optional community side of the library: signing in with an emailed code, comments, votes on comments and a downvote on a profile.
 * Browsing and using profiles never needs it. It asks the library whether it is switched on ([CommunityApi.enabled]) when the Library page
 * opens, and shows nothing of it when the answer is no. The app's one network file can send a body but not a header, so the session
 * goes in the body as "session" (library/src/community.mjs reads it there).
 */
enum class CommunityFailure { OFFLINE, BAD_CODE, REFUSED, SIGN_IN, NOT_YET, TAKEN, TOO_MANY, NOT_SET_UP, OTHER }

class CommunityException(val failure: CommunityFailure, cause: Throwable? = null) : Exception("Community request failed: $failure", cause)

data class CommunityComment(
    val id: String,
    val parent: String?,
    val author: String,
    val avatar: String,
    val body: String,
    val removed: Boolean,
    val score: Int,
    val mine: Int,
    val own: Boolean,
)

data class CommentPage(val comments: List<CommunityComment>, val next: String?)

interface CommunityApi {
    /** Whether the library has the community side switched on. */
    suspend fun enabled(): Boolean
    suspend fun start(email: String)

    /** Returns the session and the name, or a null name when the person has not picked one yet. */
    suspend fun verify(email: String, code: String): Pair<String, String?>
    suspend fun setName(session: String, name: String): String
    suspend fun signOut(session: String)
    suspend fun deleteAccount(session: String)
    suspend fun comments(session: String?, profile: String, cursor: String?): CommentPage
    suspend fun post(session: String, profile: String, body: String, parent: String?)
    suspend fun voteComment(session: String, id: String, value: Int): Int
    suspend fun reportComment(session: String, id: String)
    suspend fun deleteComment(session: String, id: String)

    /** Up (1), down (-1) or taken back (0); returns the profile's score. */
    suspend fun voteProfile(session: String, id: String, value: Int): Int
}

class TransportCommunityApi(private val transport: LibraryTransport) : CommunityApi {
    override suspend fun enabled(): Boolean {
        val root = parse(get("${LibraryClient.BASE}/api/config"))
        return (root["community"] as? JsonPrimitive)?.content == "true"
    }

    override suspend fun start(email: String) {
        post("/api/auth/start", buildJsonObject { put("email", email) })
    }

    override suspend fun verify(email: String, code: String): Pair<String, String?> {
        val root = try {
            parse(post("/api/auth/verify", buildJsonObject { put("email", email); put("code", code) }))
        } catch (e: CommunityException) {
            // The library answers 400 for a wrong, used or expired code.
            if (e.failure == CommunityFailure.REFUSED) throw CommunityException(CommunityFailure.BAD_CODE, e)
            throw e
        }
        val session = text(root["session"], 43)?.takeIf { sessionLike.matches(it) } ?: throw CommunityException(CommunityFailure.OTHER)
        return session to text(root["name"], 20)
    }

    override suspend fun setName(session: String, name: String): String {
        val root = parse(post("/api/me", buildJsonObject { put("session", session); put("name", name) }))
        return text(root["name"], 20) ?: throw CommunityException(CommunityFailure.OTHER)
    }

    override suspend fun signOut(session: String) {
        post("/api/auth/signout", buildJsonObject { put("session", session) })
    }

    override suspend fun deleteAccount(session: String) {
        post("/api/me/delete", buildJsonObject { put("session", session) })
    }

    override suspend fun comments(session: String?, profile: String, cursor: String?): CommentPage {
        val root = parse(
            post(
                "/api/comments/list",
                buildJsonObject {
                    put("profile", profile)
                    put("sort", "best")
                    put("limit", "20")
                    cursor?.let { put("cursor", it) }
                    session?.let { put("session", it) }
                },
            ),
        )
        val list = root["comments"] as? JsonArray ?: throw CommunityException(CommunityFailure.OTHER)
        val out = ArrayList<CommunityComment>()
        for (item in list) {
            if (out.size >= MAX_COMMENTS) break
            val o = item as? JsonObject ?: continue
            val id = text(o["id"], 12)?.takeIf { idLike.matches(it) } ?: continue
            val author = o["author"] as? JsonObject
            out += CommunityComment(
                id = id,
                parent = text(o["parent"], 12)?.takeIf { idLike.matches(it) },
                author = text(author?.get("name"), 20) ?: "?",
                avatar = text(author?.get("avatar"), 80).orEmpty(),
                body = text(o["body"], 600).orEmpty(),
                removed = (o["removed"] as? JsonPrimitive)?.content == "true",
                score = whole(o["score"]) ?: 0,
                mine = (whole(o["mine"]) ?: 0).coerceIn(-1, 1),
                own = (o["own"] as? JsonPrimitive)?.content == "true",
            )
        }
        return CommentPage(out, text(root["next"], 200))
    }

    override suspend fun post(session: String, profile: String, body: String, parent: String?) {
        post("/api/comments", buildJsonObject {
            put("session", session)
            put("profile", profile)
            put("body", body)
            parent?.let { put("parent", it) }
        })
    }

    override suspend fun voteComment(session: String, id: String, value: Int): Int {
        val root = parse(post("/api/comments/vote", buildJsonObject { put("session", session); put("id", id); put("value", value) }))
        return whole(root["score"]) ?: throw CommunityException(CommunityFailure.OTHER)
    }

    override suspend fun reportComment(session: String, id: String) {
        post("/api/comments/report", buildJsonObject { put("session", session); put("id", id); put("reason", "abuse") })
    }

    override suspend fun deleteComment(session: String, id: String) {
        post("/api/comments/delete", buildJsonObject { put("session", session); put("id", id) })
    }

    override suspend fun voteProfile(session: String, id: String, value: Int): Int {
        val root = parse(post("/api/account/vote", buildJsonObject { put("session", session); put("id", id); put("value", value) }))
        return whole(root["votes"]) ?: throw CommunityException(CommunityFailure.OTHER)
    }

    private suspend fun get(url: String): String = send { transport.get(url, MAX_BYTES) }

    private suspend fun post(path: String, body: JsonObject): String = send { transport.post(LibraryClient.BASE + path, body.toString(), MAX_BYTES) }

    private suspend fun send(call: () -> String): String = withContext(Dispatchers.Default) {
        try {
            call()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw CommunityException(failureOf(e), e)
        }
    }

    private fun parse(text: String): JsonObject = runCatching { Json.parseToJsonElement(text) }.getOrNull() as? JsonObject ?: throw CommunityException(CommunityFailure.OTHER)

    private fun text(e: JsonElement?, max: Int): String? {
        val p = e as? JsonPrimitive ?: return null
        if (!p.isString) return null
        return p.content.filterNot { it.isISOControl() }.trim().take(max).ifEmpty { null }
    }

    private fun whole(e: JsonElement?): Int? {
        val p = e as? JsonPrimitive ?: return null
        if (p.isString || p is JsonNull) return null
        return p.content.toDoubleOrNull()?.takeIf { it.isFinite() && it > -1e9 && it < 1e9 }?.toInt()
    }

    companion object {
        const val MAX_BYTES = 256 * 1024
        const val MAX_COMMENTS = 500
        private val status = Regex("""HTTP (\d{3})""")
        private val sessionLike = Regex("[A-Za-z0-9_-]{43}")
        private val idLike = Regex("[0-9a-f]{12}")

        /** Reads the HTTP status the transports put in their message; no status means the library was not reached. */
        fun failureOf(e: Throwable): CommunityFailure {
            var t: Throwable? = e
            var depth = 0
            while (t != null && depth++ < 6) {
                val code = status.find(t.message.orEmpty())?.groupValues?.get(1)?.toIntOrNull()
                if (code != null) {
                    return when (code) {
                        400, 413 -> CommunityFailure.REFUSED
                        401 -> CommunityFailure.SIGN_IN
                        403 -> CommunityFailure.NOT_YET
                        409 -> CommunityFailure.TAKEN
                        429 -> CommunityFailure.TOO_MANY
                        503 -> CommunityFailure.NOT_SET_UP
                        else -> CommunityFailure.OTHER
                    }
                }
                t = t.cause
            }
            return CommunityFailure.OFFLINE
        }
    }
}

enum class SignInStep { EMAIL, CODE, NAME, DONE }

data class CommunityUi(
    /** Whether the library has the community side on. Null until asked, false hides all of it. */
    val enabled: Boolean? = null,
    val open: Boolean = false,
    val profileId: String = "",
    val profileTitle: String = "",
    val signedIn: Boolean = false,
    val name: String? = null,
    val step: SignInStep = SignInStep.EMAIL,
    val email: String = "",
    val code: String = "",
    val nameInput: String = "",
    val codeSent: Boolean = false,
    val comments: List<CommunityComment> = emptyList(),
    val next: String? = null,
    val loading: Boolean = false,
    val compose: String = "",
    val replyTo: String? = null,
    val busy: Boolean = false,
    val failure: CommunityFailure? = null,
    val note: CommunityNote? = null,
)

enum class CommunityNote { REPORTED, DOWNVOTED }

/** The signed-in state and the comments of the profile the sheet is open on. Sends nothing until a button in the sheet is pressed (except the one "is it on" check). */
class CommunityModel(
    private val api: CommunityApi,
    private val settings: SettingsStore,
    private val scope: CoroutineScope,
    private val onScoreChanged: () -> Unit = {},
) {
    private val current = MutableStateFlow(
        CommunityUi(
            signedIn = settings.getString(SESSION_KEY) != null,
            name = settings.getString(NAME_KEY),
            step = if (settings.getString(SESSION_KEY) != null) SignInStep.DONE else SignInStep.EMAIL,
        ),
    )
    val ui: StateFlow<CommunityUi> = current
    private var epoch = 0
    private var checked = false

    private val session: String? get() = settings.getString(SESSION_KEY)

    /** Called when the Library page opens: asks once whether the community side is on. */
    fun check() {
        if (checked) return
        checked = true
        scope.launch { current.update { it.copy(enabled = runCatching { api.enabled() }.getOrDefault(false)) } }
    }

    fun open(profileId: String, title: String) {
        epoch++
        current.update { it.copy(open = true, profileId = profileId, profileTitle = title, comments = emptyList(), next = null, compose = "", replyTo = null, failure = null, note = null, codeSent = false) }
        load(reset = true)
    }

    fun close() {
        epoch++
        current.update { it.copy(open = false, comments = emptyList(), failure = null, note = null, busy = false, loading = false) }
    }

    fun setEmail(v: String) = current.update { it.copy(email = v.take(254), failure = null) }
    fun setCode(v: String) = current.update { it.copy(code = v.take(12), failure = null) }
    fun setNameInput(v: String) = current.update { it.copy(nameInput = v.take(20), failure = null) }
    fun setCompose(v: String) = current.update { it.copy(compose = v.take(600), failure = null) }
    fun replyTo(id: String?) = current.update { it.copy(replyTo = id) }

    fun sendCode() = act { ui ->
        api.start(ui.email.trim())
        current.update { it.copy(step = SignInStep.CODE, codeSent = true) }
    }

    fun verify() = act { ui ->
        val (token, name) = api.verify(ui.email.trim(), ui.code.trim())
        settings.putString(SESSION_KEY, token)
        if (name != null) settings.putString(NAME_KEY, name)
        current.update { it.copy(signedIn = true, name = name, step = if (name == null) SignInStep.NAME else SignInStep.DONE, code = "") }
        if (name != null) reload()
    }

    fun saveName() = act { ui ->
        val s = session ?: throw CommunityException(CommunityFailure.SIGN_IN)
        val name = api.setName(s, ui.nameInput.trim())
        settings.putString(NAME_KEY, name)
        current.update { it.copy(name = name, step = SignInStep.DONE) }
        reload()
    }

    fun signOut() {
        val s = session
        settings.remove(SESSION_KEY)
        settings.remove(NAME_KEY)
        current.update { it.copy(signedIn = false, name = null, step = SignInStep.EMAIL, email = "", code = "", codeSent = false) }
        if (s != null) scope.launch { runCatching { api.signOut(s) } }
        reload()
    }

    /** Removes the account at the library (its votes and comments go with it), then forgets the session here. */
    fun deleteAccount() = act { _ ->
        val s = session ?: return@act
        api.deleteAccount(s)
        settings.remove(SESSION_KEY)
        settings.remove(NAME_KEY)
        current.update { it.copy(signedIn = false, name = null, step = SignInStep.EMAIL, email = "", code = "", codeSent = false) }
        onScoreChanged()
        reload()
    }

    fun loadMore() = load(reset = false)

    private fun reload() = load(reset = true)

    private fun load(reset: Boolean) {
        val ui = current.value
        if (!ui.open || ui.loading) return
        val mine = epoch
        current.update { it.copy(loading = true, failure = null) }
        scope.launch {
            try {
                val page = api.comments(session, ui.profileId, if (reset) null else ui.next)
                if (mine == epoch) current.update { it.copy(comments = if (reset) page.comments else it.comments + page.comments, next = page.next, loading = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (mine == epoch) current.update { it.copy(loading = false, failure = (e as? CommunityException)?.failure ?: CommunityFailure.OTHER) }
            }
        }
    }

    fun post() = act { ui ->
        val s = session ?: throw CommunityException(CommunityFailure.SIGN_IN)
        val text = ui.compose.trim()
        if (text.isEmpty()) return@act
        api.post(s, ui.profileId, text, ui.replyTo)
        current.update { it.copy(compose = "", replyTo = null) }
        reload()
    }

    fun voteComment(id: String, value: Int) = act { _ ->
        val s = session ?: throw CommunityException(CommunityFailure.SIGN_IN)
        val old = current.value.comments.firstOrNull { it.id == id }?.mine ?: 0
        val send = if (old == value) 0 else value
        val score = api.voteComment(s, id, send)
        current.update { u -> u.copy(comments = u.comments.map { if (it.id == id) it.copy(score = score, mine = send) else it }) }
    }

    fun report(id: String) = act { _ ->
        val s = session ?: throw CommunityException(CommunityFailure.SIGN_IN)
        api.reportComment(s, id)
        current.update { it.copy(note = CommunityNote.REPORTED) }
    }

    fun delete(id: String) = act { _ ->
        val s = session ?: throw CommunityException(CommunityFailure.SIGN_IN)
        api.deleteComment(s, id)
        reload()
    }

    /** "Not for me" on the profile the sheet is open on. Only the order changes: downvotes never hide a profile. */
    fun downvote() = act { ui ->
        val s = session ?: throw CommunityException(CommunityFailure.SIGN_IN)
        api.voteProfile(s, ui.profileId, -1)
        current.update { it.copy(note = CommunityNote.DOWNVOTED) }
        onScoreChanged()
    }

    private fun act(block: suspend (CommunityUi) -> Unit) {
        val ui = current.value
        if (ui.busy) return
        val mine = epoch
        current.update { it.copy(busy = true, failure = null, note = null) }
        scope.launch {
            try {
                block(ui)
                if (mine == epoch) current.update { it.copy(busy = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val f = (e as? CommunityException)?.failure ?: CommunityFailure.OTHER
                if (f == CommunityFailure.SIGN_IN) {
                    settings.remove(SESSION_KEY)
                    current.update { it.copy(signedIn = false, step = SignInStep.EMAIL) }
                }
                if (mine == epoch) current.update { it.copy(busy = false, failure = f) }
            }
        }
    }

    companion object {
        const val SESSION_KEY = "community.session"
        const val NAME_KEY = "community.name"
    }
}

/** The community model for this system. Making it opens no connection. */
fun createCommunityModel(scope: CoroutineScope, onScoreChanged: () -> Unit): CommunityModel =
    CommunityModel(TransportCommunityApi(systemLibraryTransport()), createSettingsStore(), scope, onScoreChanged)
