package io.github.langkurst.ruru.ui

import io.github.langkurst.ruru.app.eq.EqBackendStatus
import io.github.langkurst.ruru.app.eq.EqSetupAction
import io.github.langkurst.ruru.app.eq.EqSetupKind
import io.github.langkurst.ruru.link.Words
import io.github.langkurst.ruru.ui.pages.statusHint
import io.github.langkurst.ruru.ui.res.Res
import io.github.langkurst.ruru.ui.res.eq_status_not_routed
import io.github.langkurst.ruru.ui.res.eq_status_off
import io.github.langkurst.ruru.ui.res.eq_status_on
import io.github.langkurst.ruru.ui.res.eq_status_setup
import io.github.langkurst.ruru.ui.res.eq_status_unavailable
import kotlin.test.Test
import kotlin.test.assertEquals

/** The line under the Equaliser switch must agree with the switch. */
class StatusHintTest {
    private fun setup(kind: EqSetupKind, running: Boolean = false) =
        EqBackendStatus.NeedsSetup(EqSetupAction(kind, Words("m"), Words("b"), running = running))

    @Test
    fun `the program still running Ruru's file from before an update does not say On while the switch is off`() {
        assertEquals(Res.string.eq_status_off, statusHint(EqBackendStatus.On, switchedOn = false))
        assertEquals(Res.string.eq_status_off, statusHint(setup(EqSetupKind.OPEN_SELECTOR, running = true), switchedOn = false))
    }

    @Test
    fun `with the switch on the line says what is happening`() {
        assertEquals(Res.string.eq_status_on, statusHint(EqBackendStatus.On, switchedOn = true))
        assertEquals(Res.string.eq_status_not_routed, statusHint(setup(EqSetupKind.OPEN_SELECTOR, running = true), switchedOn = true))
        assertEquals(Res.string.eq_status_off, statusHint(EqBackendStatus.Ready, switchedOn = true))
    }

    @Test
    fun `setup and unavailable keep their own lines`() {
        assertEquals(Res.string.eq_status_off, statusHint(setup(EqSetupKind.ALLOW), switchedOn = false))
        assertEquals(Res.string.eq_status_setup, statusHint(setup(EqSetupKind.INSTALL), switchedOn = false))
        assertEquals(Res.string.eq_status_unavailable, statusHint(EqBackendStatus.Unavailable(Words("x")), switchedOn = true))
    }
}
