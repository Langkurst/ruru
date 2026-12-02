package io.github.langkurst.ruru.app.eq

import io.github.langkurst.ruru.app.settings.SettingsStore
import io.github.langkurst.ruru.dsp.EqLinks
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** One shared equaliser profile in the library. */
data class LibraryProfile(
    val id: String,
    val title: String,
    val maker: String?,
    val model: String?,
    val generation: String?,
    val note: String?,
    val votes: Int,
    /** "autoeq" (measured and published by AutoEq) or "community" (shared by a person). */
    val source: String,
    val credit: String?,
    /** The `RURU-EQ1:` code, which is the profile. */
    val code: String,
    val createdAt: String?,
) {
    /** "Sony WH-1000XM5" (the maker once). */
    val headphones: String? get() = io.github.langkurst.ruru.dsp.EqProfile.madeOnText(maker, model)
}

/** One page of the library and where the next one starts (null at the end). */
data class LibraryPage(val profiles: List<LibraryProfile>, val next: String?)

/** What to ask the library for. Every field is optional. */
data class LibraryQuery(
    val maker: String? = null,
    val model: String? = null,
    val generation: String? = null,
    val text: String? = null,
    val sort: LibrarySort = LibrarySort.VOTES,
    val limit: Int = LibraryClient.PAGE_SIZE,
    val cursor: String? = null,
) {
    /** `maker=Sony&sort=votes&limit=20`: only the fields that are set, percent-encoded. */
    fun toQueryString(): String {
        val parts = ArrayList<String>()
        fun add(name: String, value: String?) {
            val v = value?.trim()?.takeIf { it.isNotEmpty() } ?: return
            parts += "$name=${LibraryClient.encode(v)}"
        }
        add("maker", maker)
        add("model", model)
        add("generation", generation)
        add("q", text)
        parts += "sort=${sort.wire}"
        parts += "limit=${limit.coerceIn(1, LibraryClient.MAX_PAGE_SIZE)}"
        add("cursor", cursor)
        return parts.joinToString("&")
    }
}

enum class LibrarySort(val wire: String) { VOTES("votes"), NEW("new") }

/** The library's address book: asks it for profiles and sends an upvote. Only a person's tap calls either. */
interface LibraryApi {
    /** A page of profiles. Throws [LibraryException] when the library cannot be reached or answers badly. */
    suspend fun list(query: LibraryQuery): LibraryPage

    /** Upvote [id] from this install; returns the profile's votes now. Throws [LibraryException] on failure. */
    suspend fun vote(id: String, install: String): Int

    /** The filter tree (makers and their models) as the library sent it. Nothing draws it yet; a library that cannot says so. */
    suspend fun makers(): String = throw LibraryException("This library has no list of makers")
}

class LibraryException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** The addresses and the reading of what comes back. Pure, so the same on every system and easy to test. */
object LibraryClient {
    const val BASE = EqLinks.SITE
    const val LIST_URL = "$BASE/api/library"
    const val MAKERS_URL = "$BASE/api/library/makers"
    const val VOTE_URL = "$BASE/api/vote"
    const val HOST = "ruru-app.pages.dev"
    const val PAGE_SIZE = 20
    const val MAX_PAGE_SIZE = 50
    const val MAX_PROFILES = 100

    /** The address that asks for [query]. */
    fun listUrl(query: LibraryQuery): String = "$LIST_URL?${query.toQueryString()}"

    /** The body of an upvote. */
    fun voteBody(id: String, install: String): String = buildJsonObject {
        put("id", id)
        put("install", install)
    }.toString()

    /** Percent-encodes [s] as a query value (UTF-8, unreserved letters, digits, - . _ ~ left as they are). */
    fun encode(s: String): String {
        val sb = StringBuilder()
        for (b in s.encodeToByteArray()) {
            val c = b.toInt() and 0xFF
            val plain = c in 'A'.code..'Z'.code || c in 'a'.code..'z'.code || c in '0'.code..'9'.code || c == '-'.code || c == '.'.code || c == '_'.code || c == '~'.code
            if (plain) sb.append(c.toChar()) else sb.append('%').append(HEX[c shr 4]).append(HEX[c and 15])
        }
        return sb.toString()
    }

    private const val HEX = "0123456789ABCDEF"

    /**
     * Reads a library page. A profile without an id, a title or a code is skipped, text is cut to a sensible length and
     * control characters are dropped, so a bad entry (or a hostile server) cannot break the list. Null when the text is not a library page at all.
     */
    fun parsePage(text: String): LibraryPage? {
        val root = runCatching { Json.parseToJsonElement(text) }.getOrNull() as? JsonObject ?: return null
        val list = root["profiles"] as? JsonArray ?: return null
        val out = ArrayList<LibraryProfile>()
        for (item in list) {
            if (out.size >= MAX_PROFILES) break
            val o = item as? JsonObject ?: continue
            val id = clean(o["id"], 80)?.takeIf { idLike.matches(it) } ?: continue
            val title = clean(o["title"], 80) ?: continue
            val code = (o["code"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim() ?: continue
            if (!code.startsWith("RURU-EQ1:", ignoreCase = true) || code.length > EqLinks.MAX_CODE_LENGTH) continue
            val source = clean(o["source"], 20)?.lowercase()?.takeIf { it == "autoeq" || it == "community" } ?: "community"
            out += LibraryProfile(
                id = id,
                title = title,
                maker = clean(o["maker"], 60),
                model = clean(o["model"], 60),
                generation = clean(o["generation"], 40),
                note = clean(o["note"], 280),
                votes = votes(o["votes"]),
                source = source,
                credit = clean(o["credit"], 80),
                code = code,
                createdAt = clean(o["createdAt"], 40),
            )
        }
        val next = clean(root["next"], 200)
        return LibraryPage(out, next)
    }

    /** The votes in an upvote answer, or null. */
    fun parseVotes(text: String): Int? {
        val root = runCatching { Json.parseToJsonElement(text) }.getOrNull() as? JsonObject ?: return null
        val v = root["votes"] as? JsonPrimitive ?: return null
        if (v.isString || v is JsonNull) return null
        return v.content.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 && it < 1e9 }?.toInt()
    }

    private val idLike = Regex("[A-Za-z0-9_.:-]{1,80}")

    private fun votes(e: JsonElement?): Int {
        val p = e as? JsonPrimitive ?: return 0
        if (p.isString || p is JsonNull) return 0
        return p.content.toDoubleOrNull()?.takeIf { it.isFinite() }?.toInt()?.coerceIn(0, 999_999_999) ?: 0
    }

    /** A string with control characters taken out and cut to [max]; null when it is not text or nothing is left. */
    private fun clean(e: JsonElement?, max: Int): String? {
        val p = e as? JsonPrimitive ?: return null
        if (!p.isString) return null
        val t = p.content.filterNot { it.isISOControl() || it in "​‎‏‪‫‬‭‮⁠﻿" }.trim().take(max).trim()
        return t.ifEmpty { null }
    }
}

/**
 * The Browse sheet's rules: which headphones to start on, and what the library is asked for. The sheet starts on the connected
 * headphones' maker and model (so "Sony WH-1000XM5" asks for maker Sony, model WH-1000XM5), and "All headphones" lifts that.
 */
object BrowseFilter {
    /** The model the library knows it by: the model with the maker's name taken off the front ("Sony WH-1000XM5" is "WH-1000XM5"). */
    fun modelFor(maker: String?, model: String?): String? {
        val mk = maker?.trim().orEmpty()
        var md = model?.trim().orEmpty()
        if (mk.isNotEmpty() && md.startsWith(mk, ignoreCase = true) && md.length > mk.length && !md[mk.length].isLetterOrDigit()) {
            md = md.substring(mk.length).trim()
        }
        return md.ifEmpty { null }
    }

    /** The request for the sheet: the headphones' maker and model unless [allHeadphones], plus the person's search words. */
    fun query(maker: String?, model: String?, allHeadphones: Boolean, text: String, cursor: String? = null): LibraryQuery {
        val narrow = !allHeadphones
        return LibraryQuery(
            maker = if (narrow) maker?.trim()?.ifEmpty { null } else null,
            model = if (narrow) modelFor(maker, model) else null,
            text = text.trim().take(80).ifEmpty { null },
            cursor = cursor,
        )
    }

    /** Whether the sheet can start narrowed: it needs at least a maker or a model. */
    fun canNarrow(maker: String?, model: String?): Boolean = !maker.isNullOrBlank() || !model.isNullOrBlank()

    /** Whether [p] is for these headphones (the same maker, and a model that is the same or contains the other). Used for stand-in libraries. */
    fun matches(p: LibraryProfile, maker: String?, model: String?): Boolean {
        val wantMaker = maker?.trim()?.ifEmpty { null }
        val wantModel = modelFor(maker, model)?.lowercase()
        if (wantMaker != null && !p.maker.equals(wantMaker, ignoreCase = true)) return false
        if (wantModel != null) {
            val have = modelFor(p.maker, p.model)?.lowercase() ?: return false
            if (!(have == wantModel || have.contains(wantModel) || wantModel.contains(have))) return false
        }
        return true
    }

    /** Most upvotes first; the same votes keep their order. */
    fun byVotes(list: List<LibraryProfile>): List<LibraryProfile> = list.sortedByDescending { it.votes }
}

/** What the Library page draws. */
data class LibraryUi(
    val open: Boolean = false,
    val loading: Boolean = false,
    /** True after a failed ask: the page shows one plain sentence and Try again. */
    val failed: Boolean = false,
    val profiles: List<LibraryProfile> = emptyList(),
    val next: String? = null,
    val loadingMore: Boolean = false,
    val search: String = "",
    val allHeadphones: Boolean = false,
    /** The headphones the sheet narrows to, as "Sony WH-1000XM5", or null when none are connected. */
    val headphones: String? = null,
    /** Whether the person has asked at all since opening (so "nothing here" is not shown before the first answer). */
    val answered: Boolean = false,
    /** What the person sees as upvoted: [confirmed] plus [pending]. */
    val voted: Set<String> = emptySet(),
    /** Upvotes the library has accepted (and the only ones that are remembered). */
    val confirmed: Set<String> = emptySet(),
    /** Upvotes sent and not answered yet: shown as done, one higher, but not remembered. */
    val pending: Set<String> = emptySet(),
    /** The rows exactly as the library sent them; [profiles] is these with the pending upvotes counted. */
    val loaded: List<LibraryProfile> = emptyList(),
    /** An upvote that could not be sent (the id), shown quietly on its row. */
    val voteFailed: String? = null,
)

/**
 * The library's state and its asks. The library is asked only when the person opens the Library page ([open]), searches, switches
 * "All headphones", presses Try again or Load more, and a vote is sent only when Upvote is pressed. Nothing here runs at start-up.
 * [install] is a random id made once and kept in the settings: it only stops one install voting twice and is never tied to a person.
 */
class LibraryModel(
    private val api: LibraryApi,
    private val settings: SettingsStore,
    private val scope: CoroutineScope,
    private val searchPauseMs: Long = SEARCH_PAUSE_MS,
) {
    private val current = MutableStateFlow(loadVoted().let { LibraryUi(voted = it, confirmed = it) })
    val ui: StateFlow<LibraryUi> = current

    /** Every change goes through here, so [LibraryUi.profiles] and [LibraryUi.voted] always follow from the loaded rows and the upvotes. */
    private fun set(change: (LibraryUi) -> LibraryUi) {
        current.update { old ->
            val u = change(old)
            u.copy(
                voted = u.confirmed + u.pending,
                profiles = if (u.pending.isEmpty()) u.loaded else u.loaded.map { if (it.id in u.pending) it.copy(votes = it.votes + 1) else it },
            )
        }
    }

    private var maker: String? = null
    private var model: String? = null
    private var job: Job? = null
    private var searchJob: Job? = null
    private var generation = 0L

    /** The connected headphones (their maker and model), which the sheet narrows to. Does nothing on its own. */
    fun setHeadphones(maker: String?, model: String?) {
        this.maker = maker
        this.model = model
        val label = io.github.langkurst.ruru.dsp.EqProfile.madeOnText(maker, model)
        set { it.copy(headphones = label) }
    }

    /** The person opened the Library page: ask the library (the only way it is ever asked). */
    fun open() {
        val narrow = BrowseFilter.canNarrow(maker, model)
        set { it.copy(open = true, search = "", allHeadphones = !narrow, loaded = emptyList(), next = null, failed = false, answered = false, voteFailed = null) }
        reload()
    }

    fun close() {
        job?.cancel()
        searchJob?.cancel()
        generation++
        set { it.copy(open = false, loading = false, loadingMore = false, voteFailed = null) }
    }

    fun setSearch(text: String) {
        val t = text.take(80)
        set { it.copy(search = t) }
        searchJob?.cancel()
        searchJob = scope.launch {
            delay(searchPauseMs)
            reload()
        }
    }

    fun setAllHeadphones(on: Boolean) {
        set { it.copy(allHeadphones = on) }
        reload()
    }

    fun retry() = reload()

    fun loadMore() {
        val ui = current.value
        val cursor = ui.next ?: return
        if (ui.loading || ui.loadingMore) return
        val gen = generation
        set { it.copy(loadingMore = true) }
        job = scope.launch {
            val asked = ui
            try {
                val page = api.list(BrowseFilter.query(maker, model, asked.allHeadphones, asked.search, cursor))
                if (gen != generation) return@launch
                set { it.copy(loadingMore = false, loaded = (it.loaded + page.profiles).distinctBy { p -> p.id }, next = page.next) }
            } catch (e: Exception) {
                if (gen != generation) return@launch
                if (e is kotlinx.coroutines.CancellationException) throw e
                set { it.copy(loadingMore = false, failed = true) }
            }
        }
    }

    private fun reload() {
        job?.cancel()
        val gen = ++generation
        val ui = current.value
        set { it.copy(loading = true, failed = false, loadingMore = false) }
        job = scope.launch {
            try {
                val page = api.list(BrowseFilter.query(maker, model, ui.allHeadphones, ui.search))
                if (gen != generation) return@launch
                set { it.copy(loading = false, failed = false, answered = true, loaded = page.profiles, next = page.next) }
            } catch (e: Exception) {
                if (gen != generation) return@launch
                if (e is kotlinx.coroutines.CancellationException) throw e
                set { it.copy(loading = false, failed = true, answered = true, loaded = emptyList(), next = null) }
            }
        }
    }

    /**
     * Upvote [id] once from this install. The row answers at once (voted, count one higher: [LibraryUi.pending]) and the request
     * follows; when the library answers, the row shows its own count and the upvote is remembered. If the request fails the row goes back
     * to the library's figure and says so ([LibraryUi.voteFailed]). Only upvotes the library accepted are written to the settings, so an
     * upvote that failed is never remembered, whatever else was in flight. Only a pressed Upvote button calls this.
     */
    fun vote(id: String) {
        if (id in current.value.voted) return
        val loadedIn = generation
        set { it.copy(voteFailed = null, pending = it.pending + id) }
        scope.launch {
            try {
                val votes = api.vote(id, install())
                var remember = emptySet<String>()
                set { ui ->
                    remember = ui.confirmed + id
                    // The library's own count replaces the guess, unless the list has been loaded again since (that load already has it).
                    ui.copy(
                        confirmed = remember,
                        pending = ui.pending - id,
                        loaded = if (loadedIn == generation) ui.loaded.map { if (it.id == id) it.copy(votes = votes) else it } else ui.loaded,
                    )
                }
                saveVoted(remember)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                set { it.copy(voteFailed = id, pending = it.pending - id) }
            }
        }
    }

    /** The random id of this install, made the first time it is needed from the system's secure random source. */
    fun install(): String {
        settings.getString(INSTALL_KEY)?.takeIf { it.length == INSTALL_LENGTH }?.let { return it }
        val made = secureRandomBytes(INSTALL_LENGTH / 2).joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }
        settings.putString(INSTALL_KEY, made)
        return made
    }

    private fun loadVoted(): Set<String> =
        settings.getString(VOTED_KEY)?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }?.toSet() ?: emptySet()

    private fun saveVoted(ids: Set<String>) = settings.putString(VOTED_KEY, ids.toList().takeLast(MAX_VOTED).joinToString(","))

    companion object {
        const val INSTALL_KEY = "library.install"
        const val VOTED_KEY = "library.voted"
        const val INSTALL_LENGTH = 32
        const val MAX_VOTED = 500
        const val SEARCH_PAUSE_MS = 350L
    }
}

/** A library that answers from a fixed list, for the demo, the screenshots and the tests. It filters and sorts the way the real one is asked to. */
class FakeLibraryApi(
    private val profiles: List<LibraryProfile>,
    private val failWith: LibraryException? = null,
    private val delayMs: Long = 0,
) : LibraryApi {
    val asked = ArrayList<LibraryQuery>()
    val votesSent = ArrayList<Pair<String, String>>()

    override suspend fun list(query: LibraryQuery): LibraryPage {
        asked += query
        if (delayMs > 0) delay(delayMs)
        failWith?.let { throw it }
        val text = query.text?.lowercase()
        val all = profiles
            .filter { BrowseFilter.matches(it, query.maker, query.model) }
            .filter { text == null || listOfNotNull(it.title, it.maker, it.model, it.note, it.credit).any { f -> f.lowercase().contains(text) } }
        val sorted = if (query.sort == LibrarySort.VOTES) BrowseFilter.byVotes(all) else all
        val from = query.cursor?.toIntOrNull() ?: 0
        val page = sorted.drop(from).take(query.limit)
        val end = from + page.size
        return LibraryPage(page, if (end < sorted.size) end.toString() else null)
    }

    override suspend fun vote(id: String, install: String): Int {
        votesSent += id to install
        failWith?.let { throw it }
        return (profiles.firstOrNull { it.id == id }?.votes ?: 0) + 1
    }
}
