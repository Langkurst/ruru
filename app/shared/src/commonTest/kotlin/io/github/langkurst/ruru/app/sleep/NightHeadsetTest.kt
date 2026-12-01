package io.github.langkurst.ruru.app.sleep

import io.github.langkurst.ruru.app.DemoPlatform
import io.github.langkurst.ruru.app.HeadsetController
import io.github.langkurst.ruru.app.settings.MemorySettingsStore
import io.github.langkurst.ruru.core.ModeMeaning
import io.github.langkurst.ruru.core.ModeRef
import io.github.langkurst.ruru.sleep.NightExtra
import io.github.langkurst.ruru.sleep.RestoreRecord
import io.github.langkurst.ruru.sleep.SleepPlan
import io.github.langkurst.ruru.sleep.SleepStorage
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/** The start of a night must not lose a restore still waiting from the night before. */
class NightHeadsetTest {

    @Test
    fun `a restore still waiting from last night survives the start of the next night`() = runTest {
        val settings = MemorySettingsStore()
        // Last night's end action switched the headphones off; the restore waits for them to connect again.
        val pending = RestoreRecord(
            address = "00:11:22:33:44:55",
            mode = ModeRef(ModeMeaning.QUIET),
            touchControlsEnabled = true,
            due = true,
        )
        settings.putString(SleepStorage.SLEEP_RESTORE_KEY, SleepStorage.encodeRestore(pending))
        // Never started, so the headphones are not connected and nothing can be changed tonight.
        val controller = HeadsetController(DemoPlatform(), backgroundScope)
        val night = NightHeadset(settings, { controller }, { 0L }, { TimeZone.UTC })

        night.begin(SleepPlan(noiseOffAfterMinutes = 0, nightExtras = setOf(NightExtra.TOUCH_LOCK)))

        val kept = SleepStorage.decodeRestore(assertNotNull(settings.getString(SleepStorage.SLEEP_RESTORE_KEY), "the record is still there"))
        assertEquals(ModeRef(ModeMeaning.QUIET), kept.mode)
        assertEquals(true, kept.touchControlsEnabled)
        assertEquals("00:11:22:33:44:55", kept.address)
    }
}
