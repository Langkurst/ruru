package io.github.langkurst.ruru.app

import java.util.UUID
import java.util.prefs.Preferences
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MiniPlayerPreferenceTest {
    private val node: Preferences = Preferences.userRoot().node("io/github/langkurst/ruru/test-" + UUID.randomUUID())

    @AfterTest
    fun cleanUp() {
        node.removeNode()
    }

    @Test
    fun `the mini player is off until the person turns it on, and stays on after a restart`() {
        assertFalse(MiniPlayerPreference(node).on)
        MiniPlayerPreference(node).on = true
        assertTrue(MiniPlayerPreference(node).on)
    }
}
