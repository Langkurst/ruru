package io.github.langkurst.ruru.app

import java.util.UUID
import java.util.prefs.Preferences
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MusicVisualsPreferenceTest {
    private val node: Preferences = Preferences.userRoot().node("io/github/langkurst/ruru/test-" + UUID.randomUUID())

    @AfterTest
    fun cleanUp() {
        node.removeNode()
    }

    @Test
    fun `music visuals are off until the person turns them on, and stay on after a restart`() {
        assertFalse(MusicVisualsPreference(node).on)
        MusicVisualsPreference(node).on = true
        assertTrue(MusicVisualsPreference(node).on)
    }
}
