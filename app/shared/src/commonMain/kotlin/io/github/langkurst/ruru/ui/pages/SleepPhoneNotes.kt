package io.github.langkurst.ruru.ui.pages

import androidx.compose.runtime.Composable
import io.github.langkurst.ruru.sleep.AlarmReliability
import io.github.langkurst.ruru.ui.res.Res
import io.github.langkurst.ruru.ui.res.sleep_ios_alarm_denied
import io.github.langkurst.ruru.ui.res.sleep_ios_alarm_note_notification
import io.github.langkurst.ruru.ui.res.sleep_ios_alarm_note_system
import io.github.langkurst.ruru.ui.res.sleep_ios_extras_note
import io.github.langkurst.ruru.ui.res.sleep_ios_night_note
import org.jetbrains.compose.resources.stringResource

/*
 * The sentences the Sleep tab shows on an iPhone, so the tab (SleepPage) only has to place them:
 * how firmly the wake alarm rings, what to do when alarms are switched off, why two night extras
 * are missing, and when the night schedule can switch the headphones. The sentences are in
 * strings_sleep_ios.xml in every language.
 */

/** Under the alarms: whether this iPhone's alarm rings through Silent mode and Focus or can be muted. */
@Composable
fun alarmReliabilityNote(reliability: AlarmReliability): String = when (reliability) {
    AlarmReliability.RINGS_THROUGH_SILENT -> stringResource(Res.string.sleep_ios_alarm_note_system)
    AlarmReliability.CAN_BE_MUTED -> stringResource(Res.string.sleep_ios_alarm_note_notification)
}

/** When the person has said no to alarms in the iPhone's Settings. */
@Composable
fun alarmDeniedNote(): String = stringResource(Res.string.sleep_ios_alarm_denied)

/** Under the night extras: Do Not Disturb and the volume cap are not offered on an iPhone. */
@Composable
fun unsupportedExtrasNote(): String = stringResource(Res.string.sleep_ios_extras_note)

/** The night schedule on an iPhone: it switches the headphones only while Ruru is open, else it reminds. */
@Composable
fun phoneNightNote(): String = stringResource(Res.string.sleep_ios_night_note)
