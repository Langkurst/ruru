package io.github.langkurst.ruru.app.eq

import io.github.langkurst.ruru.app.settings.SettingsStore
import io.github.langkurst.ruru.dsp.EqLinks
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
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
    /** The `RURU-EQ1:` code, which is the profile (the latest version's). */
    val code: String,
    val createdAt: String?,
    /** The uploader's nickname, null when there is none (and for AutoEq rows). */
    val name: String? = null,
    /** Up to three tag slugs from [LibraryTags.ALL]. */
    val tags: List<String> = emptyList(),
    /** The latest version, and how many there are. */
    val version: Int = 1,
    val versions: Int = 1,
    /** When the latest version was added (ISO 8601). */
    val updatedAt: String? = null,
    /**
     * The library's mark for who shared it (32 hex characters), null for AutoEq rows. It is different on every profile, even two from one
     * person, so it links nothing; the app that holds the owner key can work out its own ([OwnerKeys.markFor]).
     */
    val mark: String? = null,
) {
    /** "Sony WH-1000XM5" (the maker once). */
    val headphones: String? get() = io.github.langkurst.ruru.dsp.EqProfile.madeOnText(maker, model)

    /** Who shared it, for a community row: the nickname, or the older credit text. Null for AutoEq and for no name at all. */
    val sharedBy: String? get() = if (source == "autoeq") null else name ?: credit
}

/** One version of a profile, from GET /api/versions. */
data class LibraryVersion(val version: Int, val code: String, val createdAt: String?)

/** The fixed tags (slugs). The app translates them; the library never sends free text. */
object LibraryTags {
    val SOUND = listOf("bass", "neutral", "warm", "bright", "vocals", "gaming", "films", "podcasts")

    /** The kinds of music a sound setting can be tagged with, by the ids the library keeps. Their names are the same in every language. */
    val MUSIC = linkedMapOf(
        "disco" to "Disco", "hardstyle" to "Hardstyle", "pop" to "Pop", "metal" to "Metal",
        "hiphop" to "Hip hop", "house" to "House", "lofi" to "Lo-fi", "dnb" to "Drum and bass",
    )

    /** Music that is none of the eight. */
    const val OTHER_MUSIC = "other"
    val ALL_MUSIC = MUSIC.keys + OTHER_MUSIC
    val ALL = SOUND + ALL_MUSIC
    const val MAX_PER_PROFILE = 3
}

/** The three reasons for a report; [wire] is what the library is sent. */
enum class LibraryReason(val wire: String) { NAME("name"), SOUND("sound"), SPAM("spam") }

/** One page of the library and where the next one starts (null at the end). */
data class LibraryPage(val profiles: List<LibraryProfile>, val next: String?)

/** What to ask the library for. Every field is optional. */
data class LibraryQuery(
    val maker: String? = null,
    val model: String? = null,
    val generation: String? = null,
    val text: String? = null,
    val sort: LibrarySort = LibrarySort.TOP,
    val limit: Int = LibraryClient.PAGE_SIZE,
    val cursor: String? = null,
    /** One tag slug. */
    val tag: String? = null,
    /** A profile's id, for what the same person shared under the same nickname ("More from ..."). */
    val from: String? = null,
    /** Exactly these profiles (the Saved list). When set, nothing else is sent: the library ignores the other filters. */
    val ids: List<String> = emptyList(),
) {
    /** `maker=Sony&sort=top&limit=20`: only the fields that are set, percent-encoded. */
    fun toQueryString(): String {
        val parts = ArrayList<String>()
        fun add(name: String, value: String?) {
            val v = value?.trim()?.takeIf { it.isNotEmpty() } ?: return
            parts += "$name=${LibraryClient.encode(v)}"
        }
        val wanted = ids.filter { LibraryClient.idLike.matches(it) }.distinct().take(LibraryClient.MAX_IDS)
        if (wanted.isNotEmpty()) {
            add("ids", wanted.joinToString(","))
            parts += "limit=${wanted.size.coerceIn(1, LibraryClient.MAX_PAGE_SIZE)}"
            return parts.joinToString("&")
        }
        add("maker", maker)
        add("model", model)
        add("generation", generation)
        add("q", text)
        add("tag", tag?.takeIf { it in LibraryTags.ALL })
        add("from", from?.takeIf { LibraryClient.idLike.matches(it) })
        parts += "sort=${sort.wire}"
        parts += "limit=${limit.coerceIn(1, LibraryClient.MAX_PAGE_SIZE)}"
        add("cursor", cursor)
        return parts.joinToString("&")
    }
}

/** The orders the library can sort by. [wire] is what it is sent (the old apps' `votes` is the same as `top`). */
enum class LibrarySort(val wire: String) {
    TOP("top"), TRENDING("trending"), NEW("new"), WEEK("week");

    companion object {
        /** The tabs the page shows. Trending and This week need more settings and votes than the library has, so they wait here until it does. */
        val SHOWN = listOf(TOP, NEW)
    }
}

/** The library's address book: asks it for profiles and sends votes and reports. Only a person's tap calls any of them. */
interface LibraryApi {
    /** A page of profiles. Throws [LibraryException] when the library cannot be reached or answers badly. */
    suspend fun list(query: LibraryQuery): LibraryPage

    /** Upvote [id] from this install; returns the profile's votes now. Throws [LibraryException] on failure. */
    suspend fun vote(id: String, install: String): Int

    /** Takes this install's upvote back; returns the profile's votes now. Throws [LibraryException] on failure. */
    suspend fun unvote(id: String, install: String): Int = throw LibraryException("This library cannot take an upvote back")

    /** Reports [id] for [reason]. The library always says "ok" (it never reveals counts); throws [LibraryException] when it cannot be reached. */
    suspend fun report(id: String, install: String, reason: LibraryReason): Unit = throw LibraryException("This library cannot take a report")

    /** Every version of [id], newest first. */
    suspend fun versions(id: String): List<LibraryVersion> = throw LibraryException("This library has no list of versions")

    /** The filter tree (makers and their models) as the library sent it. Nothing draws it yet; a library that cannot says so. */
    suspend fun makers(): String = throw LibraryException("This library has no list of makers")
}

/** A credit such as "AutoEq by Someone (https://...)" without its web addresses, which filled half a card. The website shows them as links. */
internal fun withoutAddresses(credit: String): String = credit.replace(Regex(""" \(https://\S+?\)(?=[,\s]|$)"""), "")

/**
 * Who measured the headphones for an AutoEq profile, from its credit ("AutoEq by Someone, measurement by Kuulokenurkka" gives
 * "Kuulokenurkka"; a credit that is only a name is that name). Null when the credit names nobody but AutoEq.
 */
fun measuredBy(credit: String): String? {
    val plain = withoutAddresses(credit).trim()
    Regex("""measure(?:ment|d) by (.+)$""", RegexOption.IGNORE_CASE).find(plain)?.let { return it.groupValues[1].trim().takeIf { n -> n.isNotEmpty() } }
    return plain.takeIf { it.isNotEmpty() && !it.startsWith("AutoEq", ignoreCase = true) }
}

class LibraryException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** The addresses and the reading of what comes back. Pure, so the same on every system and easy to test. */
object LibraryClient {
    const val BASE = EqLinks.SITE
    const val LIST_URL = "$BASE/api/library"
    const val MAKERS_URL = "$BASE/api/library/makers"
    const val VOTE_URL = "$BASE/api/vote"
    const val UNVOTE_URL = "$BASE/api/unvote"
    const val REPORT_URL = "$BASE/api/report"
    const val VERSIONS_URL = "$BASE/api/versions"
    const val HOST = "ruru-app.pages.dev"
    const val PAGE_SIZE = 20
    const val MAX_PAGE_SIZE = 50
    const val MAX_IDS = 50
    const val MAX_PROFILES = 100
    const val MAX_VERSIONS = 100

    /** The address that asks for [query]. */
    /**
     * The five general profiles the library started with, put there by the app's maker. They are known by their ids (which only the
     * library gives out) so that nobody's upload can be mistaken for one, and the page credits them as starters, not as an owner's share.
     */
    val STARTERS = setOf("ced05099598c", "c899c9f34186", "92028be7aff7", "59fd078f6c2e", "3b37e14e9504")

    fun listUrl(query: LibraryQuery): String = "$LIST_URL?${query.toQueryString()}"

    /** The address that asks for every version of [id]. */
    fun versionsUrl(id: String): String = "$VERSIONS_URL?id=${encode(id)}"

    /** The page on the website that shows one profile; what Share link copies. */
    fun profileLink(id: String): String = "$BASE/eq/#p=${encode(id)}"

    /** The body of an upvote, and of taking it back. */
    fun voteBody(id: String, install: String): String = buildJsonObject {
        put("id", id)
        put("install", install)
    }.toString()

    /** The body of a report. */
    fun reportBody(id: String, install: String, reason: LibraryReason): String = buildJsonObject {
        put("id", id)
        put("install", install)
        put("reason", reason.wire)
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
            val code = codeOf(o["code"]) ?: continue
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
                // The web addresses go before the cut: cut first, half an address was left in the credit ("AutoEq by Someone (h…").
                credit = clean(o["credit"], 600)?.let(::withoutAddresses)?.take(80)?.trim()?.takeIf { it.isNotEmpty() },
                code = code,
                createdAt = clean(o["createdAt"], 40),
                name = clean(o["name"], 32),
                tags = tags(o["tags"]),
                version = count(o["version"]),
                versions = count(o["versions"]),
                updatedAt = clean(o["updatedAt"], 40),
                mark = clean(o["mark"], 64)?.lowercase()?.takeIf { markLike.matches(it) },
            )
        }
        val next = clean(root["next"], 200)
        return LibraryPage(out, next)
    }

    /** Reads GET /api/versions. A version without a number or a readable code is skipped; null when it is not a versions answer. */
    fun parseVersions(text: String): List<LibraryVersion>? {
        val root = runCatching { Json.parseToJsonElement(text) }.getOrNull() as? JsonObject ?: return null
        val list = root["versions"] as? JsonArray ?: return null
        val out = ArrayList<LibraryVersion>()
        for (item in list) {
            if (out.size >= MAX_VERSIONS) break
            val o = item as? JsonObject ?: continue
            val number = whole(o["version"]) ?: continue
            val code = codeOf(o["code"]) ?: continue
            out += LibraryVersion(number, code, clean(o["createdAt"], 40))
        }
        return out
    }

    /** The votes in an upvote (or unvote) answer, or null. */
    fun parseVotes(text: String): Int? {
        val root = runCatching { Json.parseToJsonElement(text) }.getOrNull() as? JsonObject ?: return null
        val v = root["votes"] as? JsonPrimitive ?: return null
        if (v.isString || v is JsonNull) return null
        return v.content.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 && it < 1e9 }?.toInt()
    }

    /** Whether a report answer says `"ok": true`. */
    fun parseOk(text: String): Boolean {
        val root = runCatching { Json.parseToJsonElement(text) }.getOrNull() as? JsonObject ?: return false
        val v = root["ok"] as? JsonPrimitive ?: return false
        return !v.isString && v.content == "true"
    }

    /** "2026-11-30" from an ISO date or date-time, or null. Shown as it is: the same in every language. */
    fun dateOf(iso: String?): String? = iso?.take(10)?.takeIf { dateLike.matches(it) }

    internal val idLike = Regex("[A-Za-z0-9_.:-]{1,80}")
    internal val markLike = Regex("[0-9a-f]{32}")
    private val dateLike = Regex("\\d{4}-\\d{2}-\\d{2}")

    private fun codeOf(e: JsonElement?): String? {
        val code = (e as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim() ?: return null
        if (!code.startsWith("RURU-EQ1:", ignoreCase = true) || code.length > EqLinks.MAX_CODE_LENGTH) return null
        return code
    }

    private fun votes(e: JsonElement?): Int {
        val p = e as? JsonPrimitive ?: return 0
        if (p.isString || p is JsonNull) return 0
        return p.content.toDoubleOrNull()?.takeIf { it.isFinite() }?.toInt()?.coerceIn(0, 999_999_999) ?: 0
    }

    /** A whole number from 1 to 9999 (a version count), 1 when it is anything else. */
    private fun count(e: JsonElement?): Int = whole(e)?.coerceIn(1, 9999) ?: 1

    private fun whole(e: JsonElement?): Int? {
        val p = e as? JsonPrimitive ?: return null
        if (p.isString || p is JsonNull) return null
        return p.content.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 && it < 1e6 }?.toInt()
    }

    /** Only tags the app knows (a free-text tag would have no translation), at most three, each once. */
    private fun tags(e: JsonElement?): List<String> {
        val list = e as? JsonArray ?: return emptyList()
        return list.mapNotNull { clean(it, 16)?.lowercase()?.takeIf { t -> t in LibraryTags.ALL } }.distinct().take(LibraryTags.MAX_PER_PROFILE)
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

    /**
     * The request for the sheet: the headphones' maker and model unless [allHeadphones], plus the person's search words, the [sort] and
     * one [tag]. When [from] is set (a profile's id) the sheet shows what its uploader shared for every headphone, so the narrowing is lifted.
     */
    fun query(
        maker: String?,
        model: String?,
        allHeadphones: Boolean,
        text: String,
        cursor: String? = null,
        sort: LibrarySort = LibrarySort.TOP,
        tag: String? = null,
        from: String? = null,
    ): LibraryQuery {
        val narrow = !allHeadphones && from == null
        return LibraryQuery(
            maker = if (narrow) maker?.trim()?.ifEmpty { null } else null,
            model = if (narrow) modelFor(maker, model) else null,
            text = text.trim().take(80).ifEmpty { null },
            sort = sort,
            cursor = cursor,
            tag = tag,
            from = from,
        )
    }

    /** How the library files a profile made for no headphones in particular (the starters). */
    const val ANY_MAKER = "Any"
    const val ANY_MODEL = "All headphones"

    /**
     * The second ask of a list narrowed to the connected headphones: the profiles made for any headphones, with the same search words,
     * [sort] and [tag], so the page can show them under the headphones' own. Null when the list is not narrowed (All headphones, one
     * uploader, or no headphones to narrow to), because those lists already hold them.
     */
    fun generalQuery(maker: String?, model: String?, allHeadphones: Boolean, text: String, sort: LibrarySort = LibrarySort.TOP, tag: String? = null, from: String? = null): LibraryQuery? {
        if (allHeadphones || from != null || !canNarrow(maker, model)) return null
        if (maker?.trim().equals(ANY_MAKER, ignoreCase = true)) return null
        return LibraryQuery(maker = ANY_MAKER, model = ANY_MODEL, text = text.trim().take(80).ifEmpty { null }, sort = sort, tag = tag)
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

/** The short messages the page shows now and then, then lets go of. */
enum class LibraryNotice { LINK_COPIED, CODE_COPIED, REPORTED, REPORT_FAILED, HIDDEN }

/** The earlier versions of one profile as the page shows them. */
data class VersionList(
    val open: Boolean = false,
    val loading: Boolean = false,
    val failed: Boolean = false,
    val items: List<LibraryVersion> = emptyList(),
)

/** What the Library page draws. */
data class LibraryUi(
    val open: Boolean = false,
    val loading: Boolean = false,
    /** True after a failed ask: the page shows one plain sentence and Try again. */
    val failed: Boolean = false,
    /** The rows to draw: [loaded] with the pending upvotes counted, the hidden ones left out and (in the Saved list) the search applied. */
    val profiles: List<LibraryProfile> = emptyList(),
    val next: String? = null,
    val loadingMore: Boolean = false,
    /** Asking for the next page failed: the page offers Try again in place of Show more, and the rows already there stay. */
    val moreFailed: Boolean = false,
    val search: String = "",
    val allHeadphones: Boolean = false,
    /** The headphones the sheet narrows to, as "Sony WH-1000XM5", or null when none are connected. */
    val headphones: String? = null,
    /** Whether the person has asked at all since opening (so "nothing here" is not shown before the first answer). */
    val answered: Boolean = false,
    /** What the person sees as upvoted: [confirmed] plus [pending], less [removing]. */
    val voted: Set<String> = emptySet(),
    /** Upvotes the library has accepted (and the only ones that are remembered). */
    val confirmed: Set<String> = emptySet(),
    /** Upvotes sent and not answered yet: shown as done, one higher, but not remembered. */
    val pending: Set<String> = emptySet(),
    /** Upvotes being taken back and not answered yet: shown as taken back, one lower. */
    val removing: Set<String> = emptySet(),
    /** The rows exactly as the library sent them; [profiles] is these with the pending upvotes counted. */
    val loaded: List<LibraryProfile> = emptyList(),
    /**
     * The profiles made for any headphones, drawn as their own group under the connected headphones' rows: [loadedGeneral] with the pending
     * upvotes counted and the hidden ones left out. Empty unless the list is narrowed to the connected headphones.
     */
    val general: List<LibraryProfile> = emptyList(),
    /** [general] exactly as the library sent it. */
    val loadedGeneral: List<LibraryProfile> = emptyList(),
    /** An upvote that could not be sent (the id), shown quietly on its row. */
    val voteFailed: String? = null,
    /** An upvote that could not be taken back (the id). */
    val unvoteFailed: String? = null,
    val sort: LibrarySort = LibrarySort.TOP,
    val tag: String? = null,
    /** The profile whose uploader the list is narrowed to ("More from ..."), with the nickname to show. */
    val from: String? = null,
    val fromName: String? = null,
    /** The tags to offer: the ones on the settings in this list before a tag or search words narrowed it, or all of them when the list has more to load. */
    val tagsHere: Set<String> = emptySet(),
    /** True while the Saved list is shown instead of the library. */
    val showSaved: Boolean = false,
    /** Saved profile ids, newest first. */
    val saved: List<String> = emptyList(),
    /** Profile ids the person hid for themselves, and whether they are being shown again. */
    val hidden: Set<String> = emptySet(),
    val showHidden: Boolean = false,
    /** How many of the loaded rows are hidden. */
    val hiddenCount: Int = 0,
    /** Profile ids already reported from this install (remembered), and the ones being sent. */
    val reported: Set<String> = emptySet(),
    val reporting: Set<String> = emptySet(),
    val notice: LibraryNotice? = null,
    /** The profile a [LibraryNotice.HIDDEN] notice can undo. */
    val noticeId: String? = null,
    /** Goes up with every notice, so the page can time each one on its own. */
    val noticeSeq: Int = 0,
    val versionLists: Map<String, VersionList> = emptyMap(),
    /** The saved ids as they were when the Saved list was loaded: the chunks and the cursor ([next]) count places in this, so they never shift. */
    val savedPlan: List<String> = emptyList(),
    /** Goes up with every answer (or failure) to a list ask, so the page's auto-load can tell "the same cursor again" from "nothing happened". */
    val loadCount: Int = 0,
)

/** One chunk of the Saved list: the ids to ask for (still saved, never empty) and the place in the plan where the chunk ends. */
private class SavedChunk(val asked: List<String>, val end: Int)

/**
 * The next chunk of the plan from [start] on: at most [LibraryClient.MAX_IDS] places, leaving out the ids no longer saved, and skipping a
 * chunk that has none left (so an empty ids list is never asked, which the library would treat as a plain browse).
 */
private fun savedChunk(plan: List<String>, saved: List<String>, start: Int): SavedChunk? {
    val keep = saved.toHashSet()
    var from = start
    while (from < plan.size) {
        val end = minOf(from + LibraryClient.MAX_IDS, plan.size)
        val asked = plan.subList(from, end).filter { it in keep }
        if (asked.isNotEmpty()) return SavedChunk(asked, end)
        from = end
    }
    return null
}

/**
 * The library's state and its asks. The library is asked only when the person opens the Library page ([open]), searches, switches
 * "All headphones", a tab or a tag, presses Try again or Load more, and a vote or report is sent only when its button is pressed.
 * While the list is narrowed to the connected headphones each of those asks is two requests: the headphones' own profiles and the ones
 * made for any headphones ([BrowseFilter.generalQuery]). Nothing here runs at start-up.
 * [install] is a random id made once and kept in the settings: it only stops one install voting twice and is never tied to a person.
 * Votes, saved and hidden profiles and reports are kept in the settings (ids only).
 */
class LibraryModel(
    private val api: LibraryApi,
    private val settings: SettingsStore,
    private val scope: CoroutineScope,
    private val searchPauseMs: Long = SEARCH_PAUSE_MS,
) {
    private val current = MutableStateFlow(
        derive(
            LibraryUi(
                confirmed = loadList(VOTED_KEY).toSet(),
                saved = loadList(SAVED_KEY),
                hidden = loadList(HIDDEN_KEY).toSet(),
                reported = loadList(REPORTED_KEY).toSet(),
            ),
        ),
    )
    val ui: StateFlow<LibraryUi> = current

    /** Every change goes through here, so what is drawn always follows from the loaded rows, the votes, the hidden and the saved. */
    private fun set(change: (LibraryUi) -> LibraryUi) {
        current.update { derive(change(it)) }
    }

    private fun derive(u: LibraryUi): LibraryUi {
        fun counted(rows: List<LibraryProfile>) = if (u.pending.isEmpty() && u.removing.isEmpty()) rows else rows.map {
            val delta = (if (it.id in u.pending) 1 else 0) - (if (it.id in u.removing) 1 else 0)
            if (delta == 0) it else it.copy(votes = (it.votes + delta).coerceAtLeast(0))
        }
        val counted = counted(u.loaded)
        // The Saved list has one group only.
        val any = if (u.showSaved) emptyList() else counted(u.loadedGeneral)
        val hiddenCount = counted.count { it.id in u.hidden } + any.count { it.id in u.hidden }
        var rows = if (u.showHidden) counted else counted.filter { it.id !in u.hidden }
        val general = if (u.showHidden) any else any.filter { it.id !in u.hidden }
        if (u.showSaved) {
            // The Saved list: only what is still saved, in the order it was saved, and the search words applied here (the library ignores them for ids).
            val words = u.search.trim().lowercase()
            rows = rows.filter { it.id in u.saved }.sortedBy { u.saved.indexOf(it.id) }
                .filter { words.isEmpty() || listOfNotNull(it.title, it.headphones, it.sharedBy, it.note).any { f -> f.lowercase().contains(words) } }
        }
        return u.copy(voted = (u.confirmed + u.pending) - u.removing, profiles = rows, general = general, hiddenCount = hiddenCount)
    }

    private var maker: String? = null
    private var model: String? = null
    private var job: Job? = null
    private var searchJob: Job? = null
    private var generation = 0L
    /** Goes up when the page is opened again (versions asked for before that are no longer wanted); a reload of the list does not change it. */
    private var versionsEpoch = 0L
    /** Counts every vote answer; [answered] holds, per profile, when the library last gave its upvote count (and the figure), so an older list answer cannot put an old count back. */
    private var clock = 0L
    private val answered = HashMap<String, Pair<Long, Int>>()

    /** The connected headphones (their maker and model), which the sheet narrows to. Does nothing on its own. */
    fun setHeadphones(maker: String?, model: String?) {
        this.maker = maker
        this.model = model
        val label = io.github.langkurst.ruru.dsp.EqProfile.madeOnText(maker, model)
        set { it.copy(headphones = label) }
    }

    /** The person opened the Library page: ask the library (the only way it is ever asked). */
    fun open() {
        versionsEpoch++
        tagsFrom = null
        val narrow = BrowseFilter.canNarrow(maker, model)
        set {
            it.copy(
                open = true, search = "", allHeadphones = !narrow, loaded = emptyList(), loadedGeneral = emptyList(), next = null, failed = false, answered = false,
                voteFailed = null, unvoteFailed = null, sort = LibrarySort.TOP, tag = null, from = null, fromName = null, tagsHere = emptySet(), showSaved = false,
                showHidden = false, notice = null, noticeId = null, versionLists = emptyMap(),
            )
        }
        reload()
    }

    fun close() {
        job?.cancel()
        searchJob?.cancel()
        generation++
        set { it.copy(open = false, loading = false, loadingMore = false, voteFailed = null, unvoteFailed = null, notice = null, noticeId = null) }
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

    fun setSort(sort: LibrarySort) {
        if (sort == current.value.sort) return
        set { it.copy(sort = sort) }
        reload()
    }

    /** One tag, or null for none. Choosing a tag leaves the Saved list. */
    fun setTag(tag: String?) {
        val t = tag?.takeIf { it in LibraryTags.ALL }
        set { it.copy(tag = t, showSaved = if (t != null) false else it.showSaved) }
        reload()
    }

    /** "More from <name>": what the person who shared the profile [id] shared under that nickname. */
    fun setFrom(id: String?, name: String? = null) {
        val f = id?.takeIf { LibraryClient.idLike.matches(it) }
        set { it.copy(from = f, fromName = if (f != null) name else null, showSaved = if (f != null) false else it.showSaved) }
        reload()
    }

    /** Lifts the tag and the uploader (one ask). */
    fun clearFilters() {
        set { it.copy(tag = null, from = null, fromName = null) }
        reload()
    }

    /** Shows the Saved list (the saved ids, asked for with `ids=`) or goes back to the library. */
    fun setShowSaved(on: Boolean) {
        set { it.copy(showSaved = on, tag = if (on) null else it.tag, from = if (on) null else it.from, fromName = if (on) null else it.fromName) }
        reload()
    }

    fun retry() = reload()

    fun loadMore() {
        val ui = current.value
        val cursor = ui.next ?: return
        if (ui.loading || ui.loadingMore) return
        val gen = generation
        val sent = clock
        // The Saved list: the next chunk of the plan, as the saved list stands now. Nothing left to ask for ends the list without a request.
        val chunk = if (ui.showSaved) savedChunk(ui.savedPlan, ui.saved, cursor.toIntOrNull() ?: 0) else null
        if (ui.showSaved && chunk == null) {
            set { it.copy(next = null, loadCount = it.loadCount + 1) }
            return
        }
        set { it.copy(loadingMore = true, moreFailed = false) }
        job = scope.launch {
            try {
                val page = api.list(if (chunk != null) LibraryQuery(ids = chunk.asked) else queryFor(ui, cursor))
                if (gen != generation) return@launch
                set { cur ->
                    val rows = freshVotes(page.profiles, sent)
                    val more = cur.copy(loadingMore = false, moreFailed = false, loadCount = cur.loadCount + 1, loaded = (cur.loaded + rows).distinctBy { p -> p.id })
                    // A server that answers with the cursor it was given would be asked again for ever: that is the end of the list.
                    val next = page.next?.takeIf { it != cursor }
                    if (chunk != null) pruneSaved(more, chunk, rows) else withTags(more.copy(next = next), next != null)
                }
                if (chunk != null) saveList(SAVED_KEY, current.value.saved, MAX_REMEMBERED)
            } catch (e: Exception) {
                if (gen != generation) return@launch
                if (e is kotlinx.coroutines.CancellationException) throw e
                set { it.copy(loadingMore = false, moreFailed = true, loadCount = it.loadCount + 1) }
            }
        }
    }

    /** What is asked for in the library (the Saved list is asked for in chunks of the plan instead, see [savedChunk]). */
    private fun queryFor(ui: LibraryUi, cursor: String? = null): LibraryQuery =
        BrowseFilter.query(maker, model, ui.allHeadphones, ui.search, cursor, ui.sort, ui.tag, ui.from)

    /**
     * The library answered for [chunk]: every id that was asked for and did not come back (deleted, or hidden by the library) is dropped from the
     * Saved list so it stops taking a place. Only the ids of this ask are judged (one saved while it was on its way was never asked for, so it stays),
     * and [LibraryUi.next] points at the next chunk of the plan that still has something saved in it, or is null at the end.
     */
    private fun pruneSaved(ui: LibraryUi, chunk: SavedChunk, got: List<LibraryProfile>): LibraryUi {
        val back = got.map { it.id }.toHashSet()
        val gone = chunk.asked.filter { it !in back }.toHashSet()
        val saved = ui.saved.filter { it !in gone }
        val more = savedChunk(ui.savedPlan, saved, chunk.end) != null
        return ui.copy(saved = saved, next = if (more) chunk.end.toString() else null)
    }

    /** Which list [LibraryUi.tagsHere] was read from: the connected headphones' own, or every pair's. */
    private var tagsFrom: String? = null

    /**
     * [ui] with the tags its list holds. Only a list nothing else narrows can say that, and only once all of it is loaded ([more] is false);
     * until then, and for a list that was first asked for with a tag or search words on, every tag is offered, so none that exists is left out.
     */
    private fun withTags(ui: LibraryUi, more: Boolean): LibraryUi {
        if (ui.showSaved || ui.from != null) return ui
        val list = if (ui.allHeadphones) "" else "$maker|$model"
        val plain = ui.tag == null && ui.search.isBlank()
        if (!plain && list == tagsFrom) return ui
        tagsFrom = list.takeIf { plain }
        return ui.copy(tagsHere = if (!plain || more) LibraryTags.ALL.toSet() else (ui.loaded + ui.loadedGeneral).flatMapTo(HashSet()) { it.tags })
    }

    /** The newest figure the library gave for an upvote or its removal beats a list answer that was asked for before that vote answer came. */
    private fun freshVotes(rows: List<LibraryProfile>, sentAt: Long): List<LibraryProfile> =
        if (answered.isEmpty()) rows else rows.map { p ->
            val known = answered[p.id]
            if (known != null && known.first > sentAt) p.copy(votes = known.second) else p
        }

    private fun reload() {
        job?.cancel()
        val gen = ++generation
        val ui = current.value
        val sent = clock
        if (ui.showSaved && ui.saved.isEmpty()) {
            // Nothing saved: there is nothing to ask for.
            set { it.copy(loading = false, failed = false, loadingMore = false, answered = true, loaded = emptyList(), loadedGeneral = emptyList(), next = null, savedPlan = emptyList(), loadCount = it.loadCount + 1) }
            return
        }
        val chunk = if (ui.showSaved) savedChunk(ui.saved, ui.saved, 0) else null
        // A list narrowed to the connected headphones also asks for the profiles made for any headphones, which the page draws as a second group.
        val generalQuery = if (ui.showSaved) null else BrowseFilter.generalQuery(maker, model, ui.allHeadphones, ui.search, ui.sort, ui.tag, ui.from)
        set { it.copy(loading = true, failed = false, loadingMore = false, moreFailed = false, savedPlan = if (ui.showSaved) ui.saved else emptyList()) }
        job = scope.launch {
            try {
                val (page, general) = coroutineScope {
                    // The second group is extra: if its ask fails, the headphones' own rows still show. It is sent first and at once, so the
                    // headphones' own ask is always the last one made.
                    val second = generalQuery?.let { q ->
                        async(start = CoroutineStart.UNDISPATCHED) {
                            try {
                                api.list(q)
                            } catch (e: kotlinx.coroutines.CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                null
                            }
                        }
                    }
                    api.list(if (chunk != null) LibraryQuery(ids = chunk.asked) else queryFor(ui)) to second?.await()
                }
                if (gen != generation) return@launch
                set { cur ->
                    val rows = freshVotes(page.profiles, sent)
                    // A profile is drawn once: one the headphones' own list already holds is left out of the second group.
                    val own = rows.mapTo(HashSet()) { it.id }
                    val loaded = cur.copy(
                        loading = false, failed = false, answered = true, loadCount = cur.loadCount + 1, loaded = rows, next = null,
                        loadedGeneral = freshVotes(general?.profiles ?: emptyList(), sent).filter { it.id !in own },
                    )
                    // A second group that did not load, or has more of its own, leaves tags this list may hold unread.
                    val more = page.next != null || (generalQuery != null && (general == null || general.next != null))
                    if (chunk != null) pruneSaved(loaded, chunk, rows) else withTags(loaded.copy(next = page.next), more)
                }
                if (chunk != null) saveList(SAVED_KEY, current.value.saved, MAX_REMEMBERED)
            } catch (e: Exception) {
                if (gen != generation) return@launch
                if (e is kotlinx.coroutines.CancellationException) throw e
                set { it.copy(loading = false, failed = true, answered = true, loadCount = it.loadCount + 1, loaded = emptyList(), loadedGeneral = emptyList(), next = null) }
            }
        }
    }

    /** The vote button: takes the upvote back when this install has upvoted, otherwise upvotes. Does nothing while the last press is still on its way. */
    fun toggleVote(id: String) {
        val ui = current.value
        if (id in ui.pending || id in ui.removing) return
        if (id in ui.voted) unvote(id) else vote(id)
    }

    /**
     * Upvote [id] once from this install. The row answers at once (voted, count one higher: [LibraryUi.pending]) and the request
     * follows; when the library answers, the row shows its own count and the upvote is remembered. If the request fails the row goes back
     * to the library's figure and says so ([LibraryUi.voteFailed]). Only upvotes the library accepted are written to the settings, so an
     * upvote that failed is never remembered, whatever else was in flight. Only a pressed vote button calls this.
     */
    fun vote(id: String) {
        val now = current.value
        if (id in now.voted || id in now.removing) return
        set { it.copy(voteFailed = null, unvoteFailed = null, pending = it.pending + id) }
        scope.launch {
            try {
                val votes = api.vote(id, install())
                answered[id] = ++clock to votes
                var remember = emptySet<String>()
                set { ui ->
                    remember = ui.confirmed + id
                    // The library's own count replaces the guess, in the rows now showing too (a reload that began before this answer may carry an older figure).
                    ui.copy(
                        confirmed = remember,
                        pending = ui.pending - id,
                        loaded = ui.loaded.map { if (it.id == id) it.copy(votes = votes) else it },
                        loadedGeneral = ui.loadedGeneral.map { if (it.id == id) it.copy(votes = votes) else it },
                    )
                }
                saveList(VOTED_KEY, remember.toList(), MAX_VOTED)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                set { it.copy(voteFailed = id, pending = it.pending - id) }
            }
        }
    }

    /**
     * Takes this install's upvote on [id] back, the same careful way: the row answers at once (not voted, count one lower:
     * [LibraryUi.removing]) and the request follows. When the library answers the row shows its figure and the upvote is forgotten;
     * if the request fails the row goes back to voted and says so ([LibraryUi.unvoteFailed]), and what is remembered is not touched.
     */
    fun unvote(id: String) {
        val now = current.value
        if (id !in now.voted || id in now.pending || id in now.removing) return
        set { it.copy(voteFailed = null, unvoteFailed = null, removing = it.removing + id) }
        scope.launch {
            try {
                val votes = api.unvote(id, install())
                answered[id] = ++clock to votes
                var remember = emptySet<String>()
                set { ui ->
                    remember = ui.confirmed - id
                    ui.copy(
                        confirmed = remember,
                        removing = ui.removing - id,
                        loaded = ui.loaded.map { if (it.id == id) it.copy(votes = votes) else it },
                        loadedGeneral = ui.loadedGeneral.map { if (it.id == id) it.copy(votes = votes) else it },
                    )
                }
                saveList(VOTED_KEY, remember.toList(), MAX_VOTED)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                set { it.copy(unvoteFailed = id, removing = it.removing - id) }
            }
        }
    }

    /**
     * Reports [id] for [reason], once per profile: a profile already reported from this install (or being reported) sends nothing.
     * It is remembered only when the library took it, so a report that did not go through can be tried again.
     */
    fun report(id: String, reason: LibraryReason) {
        val now = current.value
        if (id in now.reported || id in now.reporting) return
        // AutoEq profiles have no uploader: nothing to report.
        if (now.loaded.firstOrNull { it.id == id }?.source == "autoeq") return
        set { it.copy(reporting = it.reporting + id) }
        scope.launch {
            try {
                api.report(id, install(), reason)
                var remember = emptySet<String>()
                set { ui ->
                    remember = ui.reported + id
                    ui.copy(reported = remember, reporting = ui.reporting - id).withNotice(LibraryNotice.REPORTED)
                }
                saveList(REPORTED_KEY, remember.toList(), MAX_REMEMBERED)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                set { it.copy(reporting = it.reporting - id).withNotice(LibraryNotice.REPORT_FAILED) }
            }
        }
    }

    /** Saves [id] to the Saved list (at the front), or takes it off. Kept in the settings. */
    fun toggleSaved(id: String) {
        var saved = emptyList<String>()
        set { ui ->
            saved = if (id in ui.saved) ui.saved - id else (listOf(id) + ui.saved).take(MAX_REMEMBERED)
            ui.copy(saved = saved)
        }
        saveList(SAVED_KEY, saved, MAX_REMEMBERED)
    }

    /** Hides [id] for this person only, and offers Undo. Kept in the settings. */
    fun hide(id: String) {
        var hidden = emptySet<String>()
        set { ui ->
            hidden = ui.hidden + id
            ui.copy(hidden = hidden).withNotice(LibraryNotice.HIDDEN, id)
        }
        saveList(HIDDEN_KEY, hidden.toList(), MAX_REMEMBERED)
    }

    /** Shows [id] again (also what Undo does). */
    fun unhide(id: String) {
        var hidden = emptySet<String>()
        set { ui ->
            hidden = ui.hidden - id
            ui.copy(hidden = hidden, notice = if (ui.notice == LibraryNotice.HIDDEN && ui.noticeId == id) null else ui.notice, noticeId = if (ui.noticeId == id) null else ui.noticeId)
        }
        saveList(HIDDEN_KEY, hidden.toList(), MAX_REMEMBERED)
    }

    /** Undo on the "Hidden" notice. */
    fun undoHide() {
        current.value.noticeId?.takeIf { current.value.notice == LibraryNotice.HIDDEN }?.let(::unhide)
    }

    fun setShowHidden(on: Boolean) = set { it.copy(showHidden = on) }

    /** The page copied something (a link or a code) and says so. */
    fun copied(link: Boolean) = set { it.withNotice(if (link) LibraryNotice.LINK_COPIED else LibraryNotice.CODE_COPIED) }

    /** The notice with this number has been shown long enough; a newer one stays. */
    fun dismissNotice(seq: Int) = set { if (it.noticeSeq == seq) it.copy(notice = null, noticeId = null) else it }

    private fun LibraryUi.withNotice(n: LibraryNotice, id: String? = null) = copy(notice = n, noticeId = id, noticeSeq = noticeSeq + 1)

    /** Opens or closes the earlier versions of [id]; the first time (or after a failure) they are fetched. */
    fun toggleVersions(id: String) {
        val had = current.value.versionLists[id] ?: VersionList()
        if (had.open) {
            set { it.copy(versionLists = it.versionLists + (id to had.copy(open = false))) }
            return
        }
        if (had.items.isNotEmpty()) {
            set { it.copy(versionLists = it.versionLists + (id to had.copy(open = true))) }
            return
        }
        loadVersions(id)
    }

    /** Asks again for the versions of [id] after a failure. */
    fun retryVersions(id: String) = loadVersions(id)

    private fun loadVersions(id: String) {
        val gen = versionsEpoch
        set { it.copy(versionLists = it.versionLists + (id to VersionList(open = true, loading = true))) }
        scope.launch {
            try {
                val items = api.versions(id)
                if (gen != versionsEpoch) return@launch
                set { it.copy(versionLists = it.versionLists + (id to VersionList(open = true, items = items))) }
            } catch (e: Exception) {
                if (gen != versionsEpoch) return@launch
                if (e is kotlinx.coroutines.CancellationException) throw e
                set { it.copy(versionLists = it.versionLists + (id to VersionList(open = true, failed = true))) }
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

    private fun loadList(key: String): List<String> =
        settings.getString(key)?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() && LibraryClient.idLike.matches(it) }?.distinct() ?: emptyList()

    private fun saveList(key: String, ids: List<String>, max: Int) = settings.putString(key, ids.takeLast(max).joinToString(","))

    companion object {
        const val INSTALL_KEY = "library.install"
        const val VOTED_KEY = "library.voted"
        const val SAVED_KEY = "library.saved"
        const val HIDDEN_KEY = "library.hidden"
        const val REPORTED_KEY = "library.reported"
        const val INSTALL_LENGTH = 32
        const val MAX_VOTED = 500
        const val MAX_REMEMBERED = 500
        const val SEARCH_PAUSE_MS = 350L
    }
}

/**
 * A library that answers from a fixed list, for the demo, the screenshots and the tests. It filters and sorts the way the real one is asked to,
 * and keeps its own votes (one per install), so an upvote and taking it back give the figures the real library would.
 * [weekFrom] is the first day (yyyy-mm-dd) counted as "this week"; [versionsOf] holds the earlier versions of a profile.
 */
class FakeLibraryApi(
    private val profiles: List<LibraryProfile>,
    private val failWith: LibraryException? = null,
    private val delayMs: Long = 0,
    private val weekFrom: String = "0000-00-00",
    private val versionsOf: Map<String, List<LibraryVersion>> = emptyMap(),
) : LibraryApi {
    val asked = ArrayList<LibraryQuery>()
    val votesSent = ArrayList<Pair<String, String>>()
    val unvotesSent = ArrayList<Pair<String, String>>()
    val reportsSent = ArrayList<Triple<String, String, LibraryReason>>()
    val versionsAsked = ArrayList<String>()
    private val voters = HashMap<String, MutableSet<String>>()

    private fun shown(p: LibraryProfile) = p.copy(votes = p.votes + (voters[p.id]?.size ?: 0))

    override suspend fun list(query: LibraryQuery): LibraryPage {
        asked += query
        if (delayMs > 0) delay(delayMs)
        failWith?.let { throw it }
        if (query.ids.isNotEmpty()) {
            val wanted = query.ids.take(LibraryClient.MAX_IDS).toSet()
            return LibraryPage(profiles.filter { it.id in wanted }.map(::shown), null)
        }
        val text = query.text?.lowercase()
        // The real library knows who shared what. Here one nickname is one person.
        val asker = query.from?.let { id -> profiles.firstOrNull { it.id == id && it.mark != null }?.name }
        val all = profiles
            .filter { BrowseFilter.matches(it, query.maker, query.model) }
            .filter { query.tag == null || query.tag in it.tags }
            .filter { query.from == null || (asker != null && it.mark != null && it.name == asker) }
            .filter { query.sort != LibrarySort.WEEK || (it.createdAt ?: "") >= weekFrom }
            .filter { text == null || listOfNotNull(it.title, it.maker, it.model, it.note, it.credit, it.name).any { f -> f.lowercase().contains(text) } }
            .map(::shown)
        val sorted = when (query.sort) {
            LibrarySort.TOP, LibrarySort.WEEK -> BrowseFilter.byVotes(all)
            LibrarySort.TRENDING -> all.sortedWith(compareByDescending<LibraryProfile> { it.votes }.thenByDescending { it.updatedAt ?: it.createdAt ?: "" })
            LibrarySort.NEW -> all.sortedByDescending { it.updatedAt ?: it.createdAt ?: "" }
        }
        val from = query.cursor?.toIntOrNull() ?: 0
        val page = sorted.drop(from).take(query.limit)
        val end = from + page.size
        return LibraryPage(page, if (end < sorted.size) end.toString() else null)
    }

    override suspend fun vote(id: String, install: String): Int {
        votesSent += id to install
        failWith?.let { throw it }
        voters.getOrPut(id) { HashSet() } += install
        return profiles.firstOrNull { it.id == id }?.let { shown(it).votes } ?: 0
    }

    override suspend fun unvote(id: String, install: String): Int {
        unvotesSent += id to install
        failWith?.let { throw it }
        voters[id]?.remove(install)
        return profiles.firstOrNull { it.id == id }?.let { shown(it).votes } ?: 0
    }

    override suspend fun report(id: String, install: String, reason: LibraryReason) {
        reportsSent += Triple(id, install, reason)
        failWith?.let { throw it }
    }

    override suspend fun versions(id: String): List<LibraryVersion> {
        versionsAsked += id
        if (delayMs > 0) delay(delayMs)
        failWith?.let { throw it }
        val latest = profiles.firstOrNull { it.id == id } ?: return emptyList()
        return listOf(LibraryVersion(latest.version, latest.code, latest.updatedAt ?: latest.createdAt)) + (versionsOf[id] ?: emptyList())
    }
}
