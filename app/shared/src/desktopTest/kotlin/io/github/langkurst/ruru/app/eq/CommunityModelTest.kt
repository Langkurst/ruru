package io.github.langkurst.ruru.app.eq

import io.github.langkurst.ruru.app.settings.MemorySettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CommunityModelTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private fun until(what: String, check: () -> Boolean) = runBlocking { withTimeout(10_000) { while (!check()) delay(5) }; assertTrue(check(), what) }
    private val session = "a".repeat(43)

    private class Fake(var on: Boolean = true) : CommunityApi {
        val sent = mutableListOf<String>()
        var verifyFails = false
        var nameAfterVerify: String? = null
        var comments = mutableListOf(CommunityComment("0123456789ab", null, "aroha", "", "Lovely.", false, 3, 0, false))
        override suspend fun enabled() = on
        override suspend fun start(email: String) { sent += "start:$email" }
        override suspend fun verify(email: String, code: String): Pair<String, String?> {
            if (verifyFails) throw CommunityException(CommunityFailure.BAD_CODE)
            return "a".repeat(43) to nameAfterVerify
        }
        override suspend fun setName(session: String, name: String): String { sent += "name:$name"; return name }
        override suspend fun signOut(session: String) { sent += "out" }
        override suspend fun deleteAccount(session: String) { sent += "delete" }
        override suspend fun comments(session: String?, profile: String, cursor: String?) = CommentPage(comments.toList(), null)
        override suspend fun post(session: String, profile: String, body: String, parent: String?) {
            sent += "post:$body:${parent ?: "-"}"
            comments += CommunityComment("ba9876543210", parent, "me", "", body, false, 0, 0, true)
        }
        override suspend fun voteComment(session: String, id: String, value: Int): Int { sent += "vote:$value"; return 3 + value }
        override suspend fun reportComment(session: String, id: String) { sent += "report" }
        override suspend fun deleteComment(session: String, id: String) { sent += "del" }
        override suspend fun voteProfile(session: String, id: String, value: Int): Int { sent += "down:$value"; return -1 }
    }

    @Test fun nothing_is_shown_or_asked_until_the_library_says_the_community_is_on() {
        val api = Fake(on = false)
        val m = CommunityModel(api, MemorySettingsStore(), scope)
        assertNull(m.ui.value.enabled)
        m.probe(); until("answered") { m.ui.value.enabled != null }
        assertEquals(false, m.ui.value.enabled)
        assertTrue(api.sent.isEmpty())
    }

    @Test fun signing_in_goes_email_then_code_then_name_and_keeps_only_the_session_and_name() {
        val api = Fake()
        val store = MemorySettingsStore()
        val m = CommunityModel(api, store, scope)
        m.open("0123456789ab", "Gentle bass boost"); until("comments") { m.ui.value.comments.size == 1 }
        m.setEmail("a@example.com"); m.sendCode(); until("code step") { m.ui.value.step == SignInStep.CODE }
        m.setCode("ABCD-EFGH"); m.verify(); until("name step") { m.ui.value.step == SignInStep.NAME }
        assertTrue(m.ui.value.signedIn)
        m.setNameInput("morepork"); m.saveName(); until("done") { m.ui.value.step == SignInStep.DONE }
        assertEquals("morepork", store.getString(CommunityModel.NAME_KEY))
        assertEquals(session, store.getString(CommunityModel.SESSION_KEY))
        assertFalse(store.contains("community.email"), "the email address is not kept")
        // a new model on the same settings is still signed in
        assertTrue(CommunityModel(api, store, scope).ui.value.signedIn)
    }

    @Test fun a_wrong_code_says_so_and_stays_on_the_code_step() {
        val api = Fake().also { it.verifyFails = true }
        val m = CommunityModel(api, MemorySettingsStore(), scope)
        m.open("0123456789ab", "T"); m.setEmail("a@example.com"); m.sendCode(); until("code") { m.ui.value.step == SignInStep.CODE }
        m.setCode("AAAAAAAA"); m.verify(); until("failed") { m.ui.value.failure == CommunityFailure.BAD_CODE }
        assertFalse(m.ui.value.signedIn)
    }

    @Test fun comments_replies_votes_reports_and_the_downvote_go_to_the_library_with_the_session() {
        val api = Fake()
        val store = MemorySettingsStore().also { it.putString(CommunityModel.SESSION_KEY, session); it.putString(CommunityModel.NAME_KEY, "me") }
        var changed = 0
        val m = CommunityModel(api, store, scope) { changed++ }
        m.open("0123456789ab", "T"); until("loaded") { m.ui.value.comments.isNotEmpty() }
        m.setCompose("Nice"); m.replyTo("0123456789ab"); m.post()
        until("posted") { api.sent.contains("post:Nice:0123456789ab") && m.ui.value.comments.size == 2 }
        assertEquals("", m.ui.value.compose)
        m.voteComment("0123456789ab", 1); until("voted") { m.ui.value.comments.first().mine == 1 && m.ui.value.comments.first().score == 4 }
        m.voteComment("0123456789ab", 1); until("taken back") { m.ui.value.comments.first().mine == 0 }
        assertTrue(api.sent.contains("vote:0"))
        m.report("0123456789ab"); until("reported") { m.ui.value.note == CommunityNote.REPORTED }
        m.downvote(); until("downvoted") { m.ui.value.note == CommunityNote.DOWNVOTED }
        assertEquals(1, changed)
    }

    @Test fun an_expired_session_signs_the_person_out_and_asks_again() {
        val api = object : CommunityApi by Fake() {
            override suspend fun voteProfile(session: String, id: String, value: Int): Int = throw CommunityException(CommunityFailure.SIGN_IN)
        }
        val store = MemorySettingsStore().also { it.putString(CommunityModel.SESSION_KEY, session); it.putString(CommunityModel.NAME_KEY, "me") }
        val m = CommunityModel(api, store, scope)
        m.open("0123456789ab", "T"); m.downvote(); until("signed out") { !m.ui.value.signedIn }
        assertNull(store.getString(CommunityModel.SESSION_KEY))
    }

    @Test fun signing_out_and_deleting_the_account_forget_the_session() {
        val api = Fake()
        val store = MemorySettingsStore().also { it.putString(CommunityModel.SESSION_KEY, session); it.putString(CommunityModel.NAME_KEY, "me") }
        val m = CommunityModel(api, store, scope)
        m.open("0123456789ab", "T"); m.deleteAccount(); until("deleted") { api.sent.contains("delete") && !m.ui.value.signedIn }
        assertNull(store.getString(CommunityModel.SESSION_KEY))
        assertNull(store.getString(CommunityModel.NAME_KEY))
    }

    @Test fun http_statuses_become_plain_failures() {
        fun f(msg: String?) = TransportCommunityApi.failureOf(java.io.IOException(msg))
        assertEquals(CommunityFailure.SIGN_IN, f("HTTP 401 for x"))
        assertEquals(CommunityFailure.NOT_YET, f("HTTP 403 for x"))
        assertEquals(CommunityFailure.TAKEN, f("HTTP 409 for x"))
        assertEquals(CommunityFailure.TOO_MANY, f("HTTP 429 for x"))
        assertEquals(CommunityFailure.NOT_SET_UP, f("HTTP 503 for x"))
        assertEquals(CommunityFailure.OFFLINE, f("connection reset"))
    }
}
