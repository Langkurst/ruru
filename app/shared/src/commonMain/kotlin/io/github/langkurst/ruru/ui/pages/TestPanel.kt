package io.github.langkurst.ruru.ui.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.langkurst.ruru.app.AppState
import io.github.langkurst.ruru.app.Feature
import io.github.langkurst.ruru.app.tools.HeadphoneTest
import io.github.langkurst.ruru.app.tools.Heard
import io.github.langkurst.ruru.app.tools.TestAnswer
import io.github.langkurst.ruru.app.tools.TestPart
import io.github.langkurst.ruru.app.tools.TestPhase
import io.github.langkurst.ruru.app.tools.TestPlan
import io.github.langkurst.ruru.app.tools.TestProblem
import io.github.langkurst.ruru.app.tools.TestResult
import io.github.langkurst.ruru.app.tools.TestTry
import io.github.langkurst.ruru.app.tools.TestUi
import io.github.langkurst.ruru.app.tools.TestWire
import io.github.langkurst.ruru.core.HeadphoneState
import io.github.langkurst.ruru.ui.HintMaxWidth
import io.github.langkurst.ruru.ui.LinkButton
import io.github.langkurst.ruru.ui.LocalDesk
import io.github.langkurst.ruru.ui.Panel
import io.github.langkurst.ruru.ui.PrimaryButton
import io.github.langkurst.ruru.ui.QuietButton
import io.github.langkurst.ruru.ui.Ruru
import io.github.langkurst.ruru.ui.Shapes
import io.github.langkurst.ruru.ui.Txt
import io.github.langkurst.ruru.ui.cardMaxWidth
import io.github.langkurst.ruru.ui.featureWord
import io.github.langkurst.ruru.ui.res.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** The app's "Test my headphones". The screen makes one; a test or a snapshot can provide its own. */
val LocalHeadphoneTest = staticCompositionLocalOf<HeadphoneTest?> { null }

/**
 * Test my headphones, for a button on any other page: it goes to the panel and, with no result there yet, starts the first test.
 * Null while there is nothing to test. It changes with the connection, so only its readers redraw for it.
 */
internal val LocalOpenTest = compositionLocalOf<(() -> Unit)?> { null }

/** Every headset Ruru talks to can be tested, and one it only reads the battery of can say that much. */
internal fun hasTest(h: HeadphoneState): Boolean = hasLab(h) || h.capabilities.batteryOnly

/**
 * Test my headphones. The first button only looks. What it found is shown in full, every field that would be sent, and
 * only Send under it sends it. The second test is offered below the result, says what it changes before it starts, and
 * asks after each change.
 */
@Composable
internal fun TestPanel(state: AppState, test: HeadphoneTest) {
    val c = Ruru.colors
    val ui = test.ui.collectAsState().value
    val result = ui.result
    // On a phone the panel is far down More, so a press on another page scrolls to it: once on arriving, and again when the result
    // has made it taller, so Send is on the screen without a search for it.
    val inView = remember { BringIntoViewRequester() }
    LaunchedEffect(ui.arriving, ui.phase == TestPhase.Looking) {
        if (ui.arriving) {
            try {
                withFrameNanos { }
                inView.bringIntoView()
            } finally {
                // Also when the person scrolls away in the middle: the page is theirs again and isn't pulled back later.
                if (ui.phase != TestPhase.Looking) test.arrived()
            }
        }
    }
    Panel(stringResource(Res.string.ht_title), Modifier.cardMaxWidth(620.dp).bringIntoViewRequester(inView)) {
        Hint(stringResource(Res.string.ht_text), big = true)
        Spacer(Modifier.height(4.dp))
        Hint(stringResource(Res.string.ht_note))
        if (ui.putBackLate) Said(stringResource(Res.string.ht_put_back_late))
        when {
            ui.phase == TestPhase.Looking -> Said(stringResource(Res.string.tools_lab_scanning))
            result == null -> {
                Spacer(Modifier.height(12.dp))
                Buttons { PrimaryButton(stringResource(Res.string.ht_title), test::look, enabled = !ui.busy, touchTarget = !LocalDesk.current) }
            }
            else -> {
                Found(result)
                val trying = ui.phase as? TestPhase.Trying
                if (trying != null) Question(trying, test)
                else {
                    SendPart(ui, result, test)
                    if (ui.canTry && ui.phase == TestPhase.Ready) SecondTest(state.headset, again = result.tries.isNotEmpty(), start = test::tryChanges)
                }
            }
        }
        ui.problem?.let { Said(problemText(it, ui)) }
        if (ui.takenBack) Said(stringResource(Res.string.ht_taken_back))
        if (ui.onList && !ui.pretend && ui.phase !is TestPhase.Trying) {
            Spacer(Modifier.height(12.dp))
            Txt(stringResource(Res.string.ht_on_list), Ruru.type.small, c.ink3, Modifier.widthIn(max = HintMaxWidth))
            LinkButton(stringResource(Res.string.ht_take_back)) { test.takeBack() }
        }
    }
}

/** Every field of the result, on a recessed card: this is what Send sends. */
@Composable
private fun Found(result: TestResult) {
    val c = Ruru.colors
    val nothing = stringResource(Res.string.ht_nothing)
    Spacer(Modifier.height(14.dp))
    Card {
        Heading(stringResource(Res.string.ht_found))
        val maker = result.maker?.takeIf { result.model?.startsWith(it, ignoreCase = true) != true }
        Field(stringResource(Res.string.ht_headphones), listOfNotNull(maker, result.model).joinToString(" ").ifEmpty { nothing })
        if (result.firmware.isNotEmpty()) Field(stringResource(Res.string.about_firmware), result.firmware)
        // Battery-only headphones are never asked anything, so there is no count to show.
        if (result.reads > 0) Field(stringResource(Res.string.ht_answered_label), stringResource(Res.string.ht_answered, result.answered, result.reads))
        Field(stringResource(Res.string.ht_works), words(result.works).ifEmpty { nothing })
        if (result.missing.isNotEmpty()) Field(stringResource(Res.string.ht_missing), words(result.missing))
        result.tries.forEach { Field(partWord(it.part), tryWords(it)) }
        Field(stringResource(Res.string.ht_from), listOfNotNull(systemWord(result.system), "Ruru ${result.app}").joinToString(stringResource(Res.string.list_separator)))
        Txt(stringResource(Res.string.ht_code), Ruru.type.small, c.ink3, Modifier.padding(top = 4.dp).widthIn(max = HintMaxWidth))
    }
}

/** What the second test changes, what it leaves alone and what could go wrong, all before its button. */
@Composable
private fun SecondTest(h: HeadphoneState, again: Boolean, start: () -> Unit) {
    val parts = TestPlan.steps(h).map { it.part }
    if (parts.isEmpty()) return
    val names = parts.map { partWord(it) }.joinToString(stringResource(Res.string.list_separator))
    Spacer(Modifier.height(22.dp))
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Heading(stringResource(Res.string.ht_try_title))
        Hint(stringResource(Res.string.ht_try_text, names), big = true)
        if (TestPart.VOLUME in parts) Hint(stringResource(Res.string.ht_try_volume), big = true)
        Hint(stringResource(Res.string.ht_try_leaves))
        Hint(stringResource(Res.string.ht_try_risk))
        Hint(stringResource(Res.string.ht_try_ready))
    }
    Spacer(Modifier.height(12.dp))
    QuietButton(stringResource(if (again) Res.string.ht_try_again else Res.string.ht_try_start), start)
}

/** One change of the second test: what to listen for, and the question. */
@Composable
private fun Question(trying: TestPhase.Trying, test: HeadphoneTest) {
    val c = Ruru.colors
    Spacer(Modifier.height(14.dp))
    Card {
        Heading(stringResource(Res.string.ht_step, trying.number, trying.of, partWord(trying.step.part)))
        when (trying.moment) {
            TestPhase.Moment.CHANGING -> Txt(stringResource(Res.string.ht_changing), Ruru.type.body, c.ink2)
            TestPhase.Moment.PUTTING_BACK -> Txt(stringResource(Res.string.ht_putting_back), Ruru.type.body, c.ink2)
            TestPhase.Moment.ASKING -> {
                val listenFor = when (trying.step.part) {
                    TestPart.MODE -> Res.string.ht_hint_mode
                    TestPart.BASS -> Res.string.ht_hint_bass
                    TestPart.VOLUME -> Res.string.ht_hint_volume
                }
                Txt(stringResource(listenFor), Ruru.type.body, c.ink2, Modifier.widthIn(max = HintMaxWidth))
                Txt(stringResource(Res.string.ht_ask), Ruru.type.bodyMedium, c.ink, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                Spacer(Modifier.height(4.dp))
                Buttons {
                    QuietButton(stringResource(Res.string.ht_yes), { test.answer(Heard.YES) })
                    QuietButton(stringResource(Res.string.ht_no), { test.answer(Heard.NO) })
                    QuietButton(stringResource(Res.string.ht_skip), { test.answer(Heard.SKIPPED) })
                }
            }
        }
        if (trying.moment != TestPhase.Moment.PUTTING_BACK) LinkButton(stringResource(Res.string.tools_stop)) { test.stop() }
    }
}

/** Send and what came of it. Where a result can't be sent, one line says why and there is no button. */
@Composable
private fun SendPart(ui: TestUi, result: TestResult, test: HeadphoneTest) {
    val browser = LocalUriHandler.current
    val answer = ui.answer
    when {
        answer != null -> Said(answerText(answer))
        ui.pretend -> Said(stringResource(Res.string.ht_demo))
        !result.canSend -> Said(stringResource(Res.string.ht_no_model))
        ui.phase == TestPhase.Sending -> Said(stringResource(Res.string.ht_sending))
    }
    Spacer(Modifier.height(14.dp))
    Buttons {
        if (answer == null && !ui.pretend && result.canSend) PrimaryButton(stringResource(Res.string.ht_send), test::send, enabled = !ui.busy, touchTarget = !LocalDesk.current)
        QuietButton(stringResource(Res.string.ht_again), test::clear, enabled = !ui.busy)
        if (answer != null) QuietButton(stringResource(Res.string.ht_see_list), { runCatching { browser.openUri(TestWire.LIST_PAGE) } })
    }
}

@Composable
private fun answerText(answer: TestAnswer): String = when {
    !answer.counted -> stringResource(Res.string.ht_not_counted)
    answer.waiting -> stringResource(Res.string.ht_sent_waiting)
    else -> stringResource(Res.string.ht_sent, answer.testers, answer.needed)
}

@Composable
private fun problemText(problem: TestProblem, ui: TestUi): String = when (problem) {
    TestProblem.NOT_CONNECTED -> stringResource(Res.string.ht_connect)
    TestProblem.LOOK_FAILED -> stringResource(Res.string.tools_lab_failed)
    TestProblem.NOT_PUT_BACK -> {
        val names = ui.result?.tries.orEmpty().filter { !it.back }.map { partWord(it.part) }
        stringResource(Res.string.ht_problem_back, names.joinToString(stringResource(Res.string.list_separator)))
    }
    TestProblem.SEND_FAILED, TestProblem.REMOVE_FAILED -> stringResource(Res.string.ht_problem_send)
}

@Composable
private fun partWord(part: TestPart): String = stringResource(
    when (part) {
        TestPart.MODE -> Res.string.vendor_soundcore_listening_mode
        TestPart.BASS -> Res.string.eq_bass
        TestPart.VOLUME -> Res.string.volume_label
    },
)

@Composable
private fun tryWords(tried: TestTry): String {
    val heard: StringResource = when (tried.heard) {
        Heard.YES -> Res.string.ht_heard_yes
        Heard.NO -> Res.string.ht_heard_no
        Heard.SKIPPED -> Res.string.ht_skipped
        Heard.REFUSED -> Res.string.ht_refused
    }
    val back = if (tried.back) Res.string.ht_back else Res.string.ht_not_back
    return stringResource(heard) + stringResource(Res.string.list_separator) + stringResource(back)
}

@Composable
private fun words(features: List<Feature>): String = features.map { stringResource(featureWord(it)) }.joinToString(stringResource(Res.string.list_separator))

private fun systemWord(system: String?): String? = when (system) {
    "windows" -> "Windows"
    "macos" -> "macOS"
    "linux" -> "Linux"
    "android" -> "Android"
    "iphone" -> "iPhone"
    else -> null
}

@Composable
private fun Hint(text: String, big: Boolean = false) =
    Txt(text, if (big) Ruru.type.body else Ruru.type.small, if (big) Ruru.colors.ink2 else Ruru.colors.ink3, Modifier.widthIn(max = HintMaxWidth))

/** A line that says what just happened; screen readers read it out as it appears. */
@Composable
private fun Said(text: String) =
    Txt(text, Ruru.type.body, Ruru.colors.ink, Modifier.padding(top = 12.dp).widthIn(max = HintMaxWidth).semantics { liveRegion = LiveRegionMode.Polite })

@Composable
private fun Heading(text: String) = Txt(text, Ruru.type.bodyMedium, Ruru.colors.ink, Modifier.semantics { heading() })

@Composable
private fun Card(content: @Composable ColumnScope.() -> Unit) {
    val c = Ruru.colors
    Column(
        Modifier.fillMaxWidth().clip(Shapes.Row).background(c.bough).border(1.dp, c.line, Shapes.Row).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        content = content,
    )
}

/** A name and what it says, side by side; the name keeps one width so the values line up. */
@Composable
private fun Field(name: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Txt(name, Ruru.type.small, Ruru.colors.ink3, Modifier.width(FieldNameWidth).padding(end = 10.dp, top = 1.dp))
        Txt(value, Ruru.type.small, Ruru.colors.ink2, Modifier.weight(1f))
    }
}

/** Buttons side by side, going onto a second line where a language or a phone needs it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Buttons(content: @Composable () -> Unit) =
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }

private val FieldNameWidth = 118.dp
