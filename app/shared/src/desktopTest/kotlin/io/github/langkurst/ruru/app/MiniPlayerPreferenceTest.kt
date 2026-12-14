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
    fun `the mini player is on until the person turns it off, and stays off after a restart`() {
        assertTrue(MiniPlayerPreference(node).on)
        MiniPlayerPreference(node).on = false
        assertFalse(MiniPlayerPreference(node).on)
    }
}
