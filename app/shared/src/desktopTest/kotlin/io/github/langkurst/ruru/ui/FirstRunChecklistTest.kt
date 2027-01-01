package io.github.langkurst.ruru.ui

import io.github.langkurst.ruru.app.AppState
import io.github.langkurst.ruru.app.Phase
import io.github.langkurst.ruru.link.Words
import io.github.langkurst.ruru.ui.pages.SystemKind
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The first-run checklist shows only where Ruru is looking for paired headphones and found none to control. */
class FirstRunChecklistTest {
    @Test
    fun showsOnAComputerWithNothingFound() {
        assertTrue(showsFirstRunChecklist(AppState(phase = Phase.NoHeadset(null), platformName = "Windows")))
        assertTrue(showsFirstRunChecklist(AppState(phase = Phase.NoHeadset("Bose QC Ultra"), platformName = "Android")))
    }

    @Test
    fun staysAwayWhenItWouldNotHelp() {
        assertFalse(showsFirstRunChecklist(AppState(phase = Phase.NoHeadset(null), platformName = "iPhone")))
        assertFalse(showsFirstRunChecklist(AppState(phase = Phase.Starting, platformName = "Windows")))
        assertFalse(showsFirstRunChecklist(AppState(phase = Phase.Connected, platformName = "Windows")))
    }

    /** People whose headphones Ruru can't control are sent to the Library, where its sounds work without them. */
    @Test
    fun offersTheLibraryToOtherHeadphonesWhereItsSoundsPlay() {
        val none = AppState(phase = Phase.NoHeadset(null))
        val failed = AppState(phase = Phase.Failed("Some Headset", Words("message_unsupported")))
        for (state in listOf(none, failed)) {
            assertTrue(showsOtherHeadphones(state, SystemKind.Windows))
            assertTrue(showsOtherHeadphones(state, SystemKind.Android))
            // Linux sends the sound to the headphones Ruru knows, and a Mac or an iPhone has no equaliser of its own.
            for (system in listOf(SystemKind.Linux, SystemKind.Mac, SystemKind.IPhone)) assertFalse(showsOtherHeadphones(state, system), "$system")
        }
        assertFalse(showsOtherHeadphones(AppState(phase = Phase.Connected), SystemKind.Windows))
        assertFalse(showsOtherHeadphones(AppState(phase = Phase.Connecting("Some Headset")), SystemKind.Windows))
    }
}
