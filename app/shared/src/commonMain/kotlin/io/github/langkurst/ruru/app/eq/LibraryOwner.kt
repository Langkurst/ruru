@file:OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)

package io.github.langkurst.ruru.app.eq

import io.github.langkurst.ruru.app.settings.SettingsStore
import io.github.langkurst.ruru.dsp.EqLinks
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlin.io.encoding.Base64

/**
 * Which uploads are this install's own. The owner key is 32 random bytes made once (base64url, 43 characters), kept in the
 * settings and in Backup, and sent only with a first upload (inside the share link's # part) and with the three "mine" requests.
 * The library stores only [tag], the first 32 hex characters of SHA-256("ruru-owner-v1:" + key), and shows it to nobody: the list (a
 * public, cached answer) has a mark on each profile instead, which this install works out for itself ([OwnerKeys.markFor]).
 */
class OwnerIdentity(private val settings: SettingsStore) {
    /** The owner key, made from the system's secure random source the first time it is needed. */
    fun key(): String {
        settings.getString(KEY)?.takeIf { OwnerKeys.isKey(it) }?.let { return it }
        val made = OwnerKeys.newKey()
        settings.putString(KEY, made)
        return made
    }

    /** The tag of [key]: what the library stores, and what this install works its marks out from. */
    fun tag(): String = OwnerKeys.tagFor(key())

    /** The nickname last used on an upload, to fill the field next time ("" when none). */
    var nickname: String
        get() = settings.getString(NICKNAME_KEY)?.take(OwnerKeys.MAX_NAME).orEmpty()
        set(value) = settings.putString(NICKNAME_KEY, value.trim().take(OwnerKeys.MAX_NAME))

    /** The share page address for [code], carrying this install's key so the first upload becomes this install's own. */
    fun shareUrl(code: String): String = EqLinks.shareUrl(code, key())

    companion object {
        const val KEY = "library.ownerKey"
        const val NICKNAME_KEY = "library.nickname"
    }
}

object OwnerKeys {
    const val PREFIX = "ruru-owner-v1:"
    const val MARK_PREFIX = "ruru-mark-v1:"
    const val MAX_NAME = 32
    const val MAX_TAGS = 3

    private val keyLike = Regex("[A-Za-z0-9_-]{43}")

    fun isKey(s: String): Boolean = keyLike.matches(s)

    /** 32 secure random bytes as base64url without padding. */
    fun newKey(random: (Int) -> ByteArray = ::secureRandomBytes): String =
        Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT).encode(random(32))

    /** The first 32 lower-case hex characters of SHA-256 of "ruru-owner-v1:" + [key]. */
    fun tagFor(key: String): String = Sha256.hex(PREFIX + key).take(32)

    /**
     * The mark the library puts on the profile [id] when the install with [tag] shared it: the first 32 hex characters of SHA-256 of
     * "ruru-mark-v1:" + tag + ":" + id. It takes the tag to work one out, so nobody else can tell that two profiles have one owner.
     */
    fun markFor(tag: String, id: String): String = Sha256.hex("$MARK_PREFIX$tag:$id").take(32)
}

/** What the person changed on one of their profiles. A null field is left as it is. */
data class OwnerEdit(val title: String? = null, val note: String? = null, val name: String? = null, val tags: List<String>? = null)

/** Why an owner request did not work, in terms the sheet turns into one plain sentence. */
enum class OwnerFailure { NOT_FOUND, SAME_CURVE, TOO_MANY, REFUSED, OFFLINE, OTHER }

class OwnerException(val failure: OwnerFailure, cause: Throwable? = null) : Exception("Owner request failed: $failure", cause)

/** The three requests only the owner can make. Each is sent after a button press and nothing else. */
interface LibraryOwnerApi {
    suspend fun edit(id: String, edit: OwnerEdit)

    /** Adds [code] as a new version of [id]; returns the version number. */
    suspend fun newVersion(id: String, code: String): Int
    suspend fun delete(id: String)
}

/** [LibraryOwnerApi] over a [LibraryTransport], at the project's own https address. */
class TransportLibraryOwnerApi(private val transport: LibraryTransport, private val ownerKey: () -> String) : LibraryOwnerApi {
    override suspend fun edit(id: String, edit: OwnerEdit) {
        send(EDIT_URL, editBody(id, ownerKey(), edit))
    }

    override suspend fun newVersion(id: String, code: String): Int {
        val text = send(VERSION_URL, versionBody(id, ownerKey(), code))
        val root = runCatching { Json.parseToJsonElement(text) }.getOrNull() as? JsonObject
        val v = (root?.get("version") as? JsonPrimitive)?.takeIf { !it.isString }?.content?.toIntOrNull()
        return v?.takeIf { it in 1..100_000 } ?: throw OwnerException(OwnerFailure.OTHER)
    }

    override suspend fun delete(id: String) {
        send(DELETE_URL, deleteBody(id, ownerKey()))
    }

    private suspend fun send(url: String, body: String): String = withContext(Dispatchers.Default) {
        try {
            transport.post(url, body, MAX_BYTES)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw OwnerException(failureOf(e), e)
        }
    }

    companion object {
        const val EDIT_URL = "${LibraryClient.BASE}/api/mine/edit"
        const val VERSION_URL = "${LibraryClient.BASE}/api/mine/version"
        const val DELETE_URL = "${LibraryClient.BASE}/api/mine/delete"
        const val MAX_BYTES = 64 * 1024

        private val status = Regex("""HTTP (\d{3})""")

        /** The body of mine/edit: only the fields that were given. */
        fun editBody(id: String, ownerKey: String, edit: OwnerEdit): String = buildJsonObject {
            put("id", id)
            put("ownerKey", ownerKey)
            edit.title?.let { put("title", it) }
            edit.note?.let { put("note", it) }
            edit.name?.let { put("name", it) }
            edit.tags?.let { tags -> putJsonArray("tags") { tags.forEach { add(JsonPrimitive(it)) } } }
        }.toString()

        fun versionBody(id: String, ownerKey: String, code: String): String = buildJsonObject {
            put("id", id)
            put("ownerKey", ownerKey)
            put("code", code)
        }.toString()

        fun deleteBody(id: String, ownerKey: String): String = buildJsonObject {
            put("id", id)
            put("ownerKey", ownerKey)
        }.toString()

        /** Reads the HTTP status the transports put in their message ("HTTP 409 ...", on this error or a cause); no status means the library was not reached. */
        fun failureOf(e: Throwable): OwnerFailure {
            var t: Throwable? = e
            var depth = 0
            while (t != null && depth++ < 6) {
                val code = status.find(t.message.orEmpty())?.groupValues?.get(1)?.toIntOrNull()
                if (code != null) {
                    return when (code) {
                        404 -> OwnerFailure.NOT_FOUND
                        409 -> OwnerFailure.SAME_CURVE
                        429 -> OwnerFailure.TOO_MANY
                        400, 413, 422 -> OwnerFailure.REFUSED
                        else -> OwnerFailure.OTHER
                    }
                }
                t = t.cause
            }
            return OwnerFailure.OFFLINE
        }
    }
}

/** A stand-in for the owner requests, for the demo and tests: it records what it was asked and can be told to fail. */
class FakeLibraryOwnerApi(var failWith: OwnerFailure? = null, var gate: kotlinx.coroutines.CompletableDeferred<Unit>? = null) : LibraryOwnerApi {
    val edits = ArrayList<Pair<String, OwnerEdit>>()
    val versions = ArrayList<Pair<String, String>>()
    val deleted = ArrayList<String>()

    /** How many new-version requests began (including ones still waiting on [gate]). */
    var started = 0

    override suspend fun edit(id: String, edit: OwnerEdit) {
        gate?.await()
        failWith?.let { throw OwnerException(it) }
        edits += id to edit
    }

    override suspend fun newVersion(id: String, code: String): Int {
        started++
        gate?.await()
        failWith?.let { throw OwnerException(it) }
        versions += id to code
        return versions.count { it.first == id } + 1
    }

    override suspend fun delete(id: String) {
        failWith?.let { throw OwnerException(it) }
        deleted += id
    }
}
