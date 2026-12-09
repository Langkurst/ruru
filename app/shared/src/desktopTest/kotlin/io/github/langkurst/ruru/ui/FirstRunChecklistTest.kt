package io.github.langkurst.ruru.ui

import io.github.langkurst.ruru.app.AppState
import io.github.langkurst.ruru.app.Phase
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
}
