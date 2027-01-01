package io.github.langkurst.ruru.app.eq

import io.github.langkurst.ruru.app.settings.MemorySettingsStore
import io.github.langkurst.ruru.dsp.EqLinks
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** The owner key and tag, the share link that carries the key, the three owner requests and the manage sheet's model. */
class LibraryOwnerTest {
    // ---- SHA-256 (values from NIST and from the .NET SHA256 class)

    @Test
    fun `sha256 matches the known values, including across block edges`() {
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", Sha256.hex(""))
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", Sha256.hex("abc"))
        assertEquals("248d6a61d20638b8e5c026930c3e6039a33ce45964ff2167f6ecedd419db06c1", Sha256.hex("abcdbcdecdefdefgefghfghighijhijkijkljklmklmnlmnomnopnopq"))
        val edges = mapOf(
            55 to "9f4390f8d30c2dd92ec9f095b65e2b9ae9b0a925a5258e241c9f1e910f734318",
            56 to "b35439a4ac6f0948b6d6f9e3c6af0f5f590ce20f1bde7090ef7970686ec6738a",
            63 to "7d3e74a05d7db15bce4ad9ec0658ea98e3f06eeecf16b4c6fff2da457ddc2f34",
            64 to "ffe054fe7ae0cb6dc65c3af9b61d5209f439851db43d0ba5997337df154668eb",
            65 to "635361c48bb9eab14198e76ea8ab7f1a41685d6ad62aa9146d301d4f17eb0ae0",
            200 to "c2a908d98f5df987ade41b5fce213067efbcc21ef2240212a41e54b5e7c28ae5",
        )
        for ((n, hex) in edges) assertEquals(hex, Sha256.hex("a".repeat(n)), "$n bytes")
    }

    // ---- owner key and tag

    @Test
    fun `the owner tag of the shared test key is the value the server computes`() {
        // The same pair is in the server's test: key of 43 A characters, tag from SHA-256 of "ruru-owner-v1:" + key (checked with .NET SHA256).
        val key = "A".repeat(43)
        assertEquals("6312a15e4c9a121713378c308e766213", OwnerKeys.tagFor(key))
    }

    @Test
    fun `the mark of a setting is the value the server computes, and no two are alike`() {
        // The same values are in the server's test (library/tests/community.test.mjs).
        val tag = "6312a15e4c9a121713378c308e766213"
        assertEquals("84a5ad93c82de2386d71072c7558d2fa", OwnerKeys.markFor(tag, "0123456789ab"))
        assertEquals("0506d6f0a68ced01e8bb3420995300c1", OwnerKeys.markFor(tag, "ba9876543210"))
        assertNotEquals(OwnerKeys.markFor(tag, "0123456789ab"), OwnerKeys.markFor(tag.reversed(), "0123456789ab"), "another person's mark is another one")
    }

    @Test
    fun `a new key is 32 random bytes as 43 characters of base64url with no padding`() {
        val key = OwnerKeys.newKey { ByteArray(it) { 0xFF.toByte() } }
        assertEquals("_".repeat(42) + "8", key)
        assertEquals(43, key.length)
        assertFalse('=' in key || '+' in key || '/' in key)
        assertTrue(OwnerKeys.isKey(key))
        val real = OwnerKeys.newKey()
        assertTrue(OwnerKeys.isKey(real))
        assertNotEquals(real, OwnerKeys.newKey())
    }

    @Test
    fun `the key is made once, kept, and a damaged stored key is replaced`() {
        val store = MemorySettingsStore()
        val first = OwnerIdentity(store).key()
        assertEquals(first, OwnerIdentity(store).key())
        assertEquals(OwnerKeys.tagFor(first), OwnerIdentity(store).tag())
        store.putString(OwnerIdentity.KEY, "short")
        val replaced = OwnerIdentity(store).key()
        assertTrue(OwnerKeys.isKey(replaced))
        assertNotEquals("short", replaced)
    }

    @Test
    fun `the nickname is remembered and cut to 32 characters`() {
        val store = MemorySettingsStore()
        OwnerIdentity(store).nickname = "  Kiwi  "
        assertEquals("Kiwi", OwnerIdentity(store).nickname)
        OwnerIdentity(store).nickname = "x".repeat(50)
        assertEquals(32, OwnerIdentity(store).nickname.length)
    }

    // ---- the share link

    @Test
    fun `the share link carries the key after the code, inside the hash, and the code can still be found`() {
        val store = MemorySettingsStore()
        val id = OwnerIdentity(store)
        val code = "RURU-EQ1:abcDEF123_-"
        val url = id.shareUrl(code)
        assertEquals("https://ruru-app.pages.dev/eq/share#$code&k=${id.key()}", url)
        assertFalse('?' in url, "nothing may go in the query, which is what reaches a server")
        assertEquals(code, EqLinks.extractCode(url))
    }

    @Test
    fun `a key that is not the key shape never reaches an address`() {
        assertEquals("https://ruru-app.pages.dev/eq/share#RURU-EQ1:abc", EqLinks.shareUrl("RURU-EQ1:abc", "bad key&x=1"))
        assertEquals("https://ruru-app.pages.dev/eq/share#RURU-EQ1:abc", EqLinks.shareUrl("RURU-EQ1:abc"))
    }

    // ---- the owner requests

    private class Recording(val answer: (String) -> String = { """{"ok":true}""" }) : LibraryTransport {
        val posts = ArrayList<Triple<String, String, Int>>()
        override fun get(url: String, maxBytes: Int): String = error("the owner requests never GET")
        override fun post(url: String, json: String, maxBytes: Int): String { posts += Triple(url, json, maxBytes); return answer(url) }
    }

    @Test
    fun `an edit sends only the fields given, with the key, to the edit address`() = runBlocking {
        val t = Recording()
        TransportLibraryOwnerApi(t) { "K".repeat(43) }.edit("abc123", OwnerEdit(title = "Warm", tags = listOf("bass", "warm")))
        val (url, body, cap) = t.posts.single()
        assertEquals("https://ruru-app.pages.dev/api/mine/edit", url)
        assertEquals("""{"id":"abc123","ownerKey":"${"K".repeat(43)}","title":"Warm","tags":["bass","warm"]}""", body)
        assertEquals(TransportLibraryOwnerApi.MAX_BYTES, cap)
    }

    @Test
    fun `a new version posts the code and returns the version number`() = runBlocking {
        val t = Recording { """{"version":3}""" }
        assertEquals(3, TransportLibraryOwnerApi(t) { "K".repeat(43) }.newVersion("abc123", "RURU-EQ1:xyz"))
        assertEquals("https://ruru-app.pages.dev/api/mine/version", t.posts.single().first)
        assertEquals("""{"id":"abc123","ownerKey":"${"K".repeat(43)}","code":"RURU-EQ1:xyz"}""", t.posts.single().second)
        assertFailsWith<OwnerException> { runBlocking { TransportLibraryOwnerApi(Recording { """{"version":"x"}""" }) { "K" }.newVersion("a", "c") } }
        Unit
    }

    @Test
    fun `a delete posts the id and key to the delete address`() = runBlocking {
        val t = Recording()
        TransportLibraryOwnerApi(t) { "K".repeat(43) }.delete("abc123")
        assertEquals("https://ruru-app.pages.dev/api/mine/delete", t.posts.single().first)
        assertEquals("""{"id":"abc123","ownerKey":"${"K".repeat(43)}"}""", t.posts.single().second)
    }

    @Test
    fun `each failure is sorted into the plain reason the sheet shows`() {
        fun failure(message: String, wrapped: Boolean = false): OwnerFailure {
            val inner = LibraryException(message)
            return TransportLibraryOwnerApi.failureOf(if (wrapped) LibraryException("The library could not be reached", RuntimeException(message)) else inner)
        }
        assertEquals(OwnerFailure.NOT_FOUND, failure("HTTP 404"))
        assertEquals(OwnerFailure.SAME_CURVE, failure("HTTP 409 for https://ruru-app.pages.dev/api/mine/version", wrapped = true))
        assertEquals(OwnerFailure.TOO_MANY, failure("HTTP 429"))
        assertEquals(OwnerFailure.REFUSED, failure("HTTP 400"))
        assertEquals(OwnerFailure.OTHER, failure("HTTP 500"))
        assertEquals(OwnerFailure.OFFLINE, failure("The library could not be reached"))
        assertEquals(OwnerFailure.OFFLINE, TransportLibraryOwnerApi.failureOf(IllegalStateException("socket")))
    }

    @Test
    fun `a transport failure comes out as an owner exception with its reason`() {
        val broken = object : LibraryTransport {
            override fun get(url: String, maxBytes: Int): String = error("no")
            override fun post(url: String, json: String, maxBytes: Int): String = throw LibraryException("HTTP 409")
        }
        val e = assertFailsWith<OwnerException> { runBlocking { TransportLibraryOwnerApi(broken) { "K" }.newVersion("a", "c") } }
        assertEquals(OwnerFailure.SAME_CURVE, e.failure)
    }

    // ---- the manage sheet's model

    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val own = OwnProfile("abc123", "Warm Sony", "for films", "Kiwi", listOf("warm", "films"))

    private fun manage(api: FakeLibraryOwnerApi, store: MemorySettingsStore = MemorySettingsStore(), changed: () -> Unit = {}) =
        LibraryManageModel(api, OwnerIdentity(store), { "RURU-EQ1:current" }, scope, changed)

    @Test
    fun `opening shows the profile's own fields, and the remembered nickname is only a suggestion`() {
        val store = MemorySettingsStore()
        OwnerIdentity(store).nickname = "Remembered"
        val m = manage(FakeLibraryOwnerApi(), store)
        m.open(own.copy(name = ""))
        assertEquals("", m.ui.value.name)
        assertEquals("Remembered", m.ui.value.suggestedName)
        m.useSuggestedName()
        assertEquals("Remembered", m.ui.value.name)
        m.open(own)
        assertEquals("Kiwi", m.ui.value.name)
        assertEquals(listOf("warm", "films"), m.ui.value.tags)
    }

    @Test
    fun `at most three tags, only from the fixed list`() {
        val m = manage(FakeLibraryOwnerApi())
        m.open(own.copy(tags = emptyList()))
        listOf("bass", "warm", "films", "vocals", "nonsense").forEach(m::toggleTag)
        assertEquals(listOf("bass", "warm", "films"), m.ui.value.tags)
        m.toggleTag("warm")
        m.toggleTag("vocals")
        assertEquals(listOf("bass", "films", "vocals"), m.ui.value.tags)
    }

    @Test
    fun `save sends the edit, remembers the nickname and tells the list to ask again`() {
        val api = FakeLibraryOwnerApi()
        val store = MemorySettingsStore()
        var changed = 0
        val m = manage(api, store) { changed++ }
        m.open(own)
        m.setTitle("  Warmer  ")
        m.setName("Tui")
        m.save()
        assertEquals("abc123" to OwnerEdit("Warmer", "for films", "Tui", listOf("warm", "films")), api.edits.single())
        assertEquals(ManageMessage.Saved, m.ui.value.message)
        assertEquals("Tui", OwnerIdentity(store).nickname)
        assertEquals(1, changed)
    }

    @Test
    fun `a title only edit never sends a name, so a profile without one does not get the remembered nickname`() {
        val api = FakeLibraryOwnerApi()
        val store = MemorySettingsStore()
        OwnerIdentity(store).nickname = "Remembered"
        val m = manage(api, store)
        m.open(own.copy(name = null))
        m.setTitle("New title")
        m.save()
        assertEquals(null, api.edits.single().second.name)
        assertEquals("New title", api.edits.single().second.title)
    }

    @Test
    fun `the suggested nickname is sent only after the person takes it`() {
        val api = FakeLibraryOwnerApi()
        val store = MemorySettingsStore()
        OwnerIdentity(store).nickname = "Remembered"
        val m = manage(api, store)
        m.open(own.copy(name = ""))
        m.useSuggestedName()
        m.save()
        assertEquals("Remembered", api.edits.single().second.name)
    }

    @Test
    fun `an empty title cannot be saved`() {
        val api = FakeLibraryOwnerApi()
        val m = manage(api)
        m.open(own)
        m.setTitle("   ")
        m.save()
        assertEquals(0, api.edits.size)
    }

    @Test
    fun `update to my current curve sends the equaliser's current code as a new version`() {
        val api = FakeLibraryOwnerApi()
        val m = manage(api)
        m.open(own)
        m.updateToCurrent()
        assertEquals("abc123" to "RURU-EQ1:current", api.versions.single())
        assertEquals(ManageMessage.Updated, m.ui.value.message)
    }

    @Test
    fun `delete asks first, nothing is sent until it is confirmed, and then the sheet closes`() {
        val api = FakeLibraryOwnerApi()
        var changed = 0
        val m = manage(api) { changed++ }
        m.open(own)
        m.confirmDelete()
        assertEquals(0, api.deleted.size, "confirming without asking does nothing")
        m.askDelete()
        assertTrue(m.ui.value.askDelete)
        assertEquals(0, api.deleted.size)
        m.cancelDelete()
        m.confirmDelete()
        assertEquals(0, api.deleted.size)
        m.askDelete()
        m.confirmDelete()
        assertEquals(listOf("abc123"), api.deleted)
        assertFalse(m.ui.value.open)
        assertEquals(1, changed)
    }

    @Test
    fun `an answer for one profile never shows on another profile's sheet`() {
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val api = FakeLibraryOwnerApi(failWith = OwnerFailure.SAME_CURVE, gate = gate)
        var changed = 0
        val m = manage(api) { changed++ }
        m.open(own)
        m.updateToCurrent()
        assertTrue(m.ui.value.busy)
        m.open(own.copy(id = "other999", title = "Second"))
        gate.complete(Unit)
        assertEquals("other999", m.ui.value.profile?.id)
        assertEquals(null, m.ui.value.message, "the first sheet's failure is dropped")
        assertFalse(m.ui.value.busy)
    }

    @Test
    fun `a second press while a request is waiting sends nothing more`() {
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val api = FakeLibraryOwnerApi(gate = gate)
        val m = manage(api)
        m.open(own)
        m.updateToCurrent()
        m.updateToCurrent()
        m.save()
        assertEquals(1, api.started)
        assertEquals(0, api.edits.size)
        gate.complete(Unit)
        assertEquals(1, api.versions.size)
    }

    @Test
    fun `a lost reply or a server failure asks the list again, because the change may have gone through`() {
        for (failure in listOf(OwnerFailure.OTHER, OwnerFailure.OFFLINE)) {
            var changed = 0
            val m = manage(FakeLibraryOwnerApi(failure)) { changed++ }
            m.open(own)
            m.updateToCurrent()
            assertEquals(1, changed, "$failure")
        }
        for (failure in listOf(OwnerFailure.NOT_FOUND, OwnerFailure.SAME_CURVE, OwnerFailure.TOO_MANY, OwnerFailure.REFUSED)) {
            var changed = 0
            val m = manage(FakeLibraryOwnerApi(failure)) { changed++ }
            m.open(own)
            m.updateToCurrent()
            assertEquals(0, changed, "$failure")
        }
    }

    @Test
    fun `a failure shows its reason, changes nothing on the sheet and does not refresh the list`() {
        val api = FakeLibraryOwnerApi(OwnerFailure.SAME_CURVE)
        var changed = 0
        val m = manage(api) { changed++ }
        m.open(own)
        m.updateToCurrent()
        assertEquals(ManageMessage.Failed(OwnerFailure.SAME_CURVE), m.ui.value.message)
        assertFalse(m.ui.value.busy)
        assertTrue(m.ui.value.open)
        assertEquals(0, changed)
    }
}
