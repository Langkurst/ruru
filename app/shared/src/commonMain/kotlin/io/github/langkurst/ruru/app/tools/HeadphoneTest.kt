package io.github.langkurst.ruru.app.tools

import io.github.langkurst.ruru.app.AppState
import io.github.langkurst.ruru.app.HeadphoneNaming
import io.github.langkurst.ruru.app.HeadsetController
import io.github.langkurst.ruru.app.Phase
import io.github.langkurst.ruru.app.eq.secureRandomBytes
import io.github.langkurst.ruru.app.settings.SettingsStore
import io.github.langkurst.ruru.core.HeadphoneEq
import io.github.langkurst.ruru.core.HeadphoneState
import io.github.langkurst.ruru.core.ListeningMode
import io.github.langkurst.ruru.core.ModeMeaning
import io.github.langkurst.ruru.core.ModeResolver
import io.github.langkurst.ruru.core.NoiseSettings
import io.github.langkurst.ruru.vendors.DeviceFamily
import io.github.langkurst.ruru.vendors.HeadsetCommand
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** One change of the second test and the way back from it. Every value in it was reported by the headphones themselves. */
sealed interface TestStep {
    val part: TestPart
    val change: HeadsetCommand
    val restore: HeadsetCommand

    /** True while [h] shows what it showed before the test. */
    fun isBefore(h: HeadphoneState): Boolean

    /** True while [h] shows what the test set. Anything else was chosen by the person in the meantime, and is left alone. */
    fun isChanged(h: HeadphoneState): Boolean

    /** The step as a line for the settings, so a test that was cut short is undone at the next connection. */
    fun note(): String

    data class Mode(
        val from: Int, val to: Int, val fromName: String, val toName: String,
        /** The noise level that goes with [from], when the headphones let it be set again without rewriting a saved mode. */
        val noise: NoiseSettings? = null,
    ) : TestStep {
        override val part get() = TestPart.MODE
        override val change get() = HeadsetCommand.SetMode(to)
        override val restore get() = HeadsetCommand.SetMode(from)
        override fun isBefore(h: HeadphoneState) = h.currentModeIndex == from
        override fun isChanged(h: HeadphoneState) = h.currentModeIndex == to
        override fun note() = "mode=$from>$to"
    }

    data class Bass(val from: HeadphoneEq, val to: HeadphoneEq) : TestStep {
        override val part get() = TestPart.BASS
        override val change get() = HeadsetCommand.SetEq(to)
        override val restore get() = HeadsetCommand.SetEq(from)
        override fun isBefore(h: HeadphoneState) = h.eq == from
        override fun isChanged(h: HeadphoneState) = h.eq == to
        override fun note() = "bass=${from.bass},${from.mid},${from.treble}>${to.bass},${to.mid},${to.treble}"
    }

    data class Volume(val from: Int, val to: Int) : TestStep {
        override val part get() = TestPart.VOLUME
        override val change get() = HeadsetCommand.SetVolume(to)
        override val restore get() = HeadsetCommand.SetVolume(from)
        override fun isBefore(h: HeadphoneState) = h.volume == from
        override fun isChanged(h: HeadphoneState) = h.volume == to
        override fun note() = "volume=$from>$to"
    }

    companion object {
        /** The step in [note], or null when the line is not one. */
        fun parse(note: String): TestStep? {
            val (name, values) = note.split('=', limit = 2).takeIf { it.size == 2 } ?: return null
            val sides = values.split('>').takeIf { it.size == 2 }?.map { side -> side.split(',').map { it.trim().toIntOrNull() ?: return null } } ?: return null
            val (from, to) = sides
            return when {
                name == "mode" && from.size == 1 && to.size == 1 -> Mode(from[0], to[0], "", "")
                name == "volume" && from.size == 1 && to.size == 1 && to[0] < from[0] -> Volume(from[0], to[0])
                name == "bass" && from.size == 3 && to.size == 3 && (from + to).all { it in -10..10 } -> Bass(HeadphoneEq(from[0], from[1], from[2]), HeadphoneEq(to[0], to[1], to[2]))
                else -> null
            }
        }
    }
}

/**
 * What the second test may change on a headset: the listening mode, the bass and the volume, and each only where the headphones have
 * already reported the value, so it can be put back. Names, paired devices, touch controls, saved modes and firmware are never touched.
 */
object TestPlan {
    fun steps(h: HeadphoneState): List<TestStep> {
        if (!h.capabilities.ownSettings || h.capabilities.batteryOnly) return emptyList()
        return listOfNotNull(mode(h), bass(h), volume(h))
    }

    /** Letting sound in is the change that is easiest to hear, so the step goes there; from there it goes to quiet. */
    internal fun mode(h: HeadphoneState): TestStep.Mode? {
        if (!h.capabilities.listeningModes) return null
        val now = h.modes.firstOrNull { it.index == h.currentModeIndex } ?: return null
        val wanted = if (ModeResolver.meaningOf(now) == ModeMeaning.AWARE) ModeMeaning.QUIET else ModeMeaning.AWARE
        val target = h.modes.firstOrNull { it.isConfigured && it.index != now.index && ModeResolver.meaningOf(it) == wanted } ?: return null
        // On a mode the person saved themselves, setting the noise again could write into that saved mode, so only the mode is put back.
        val noise = h.noise?.takeIf { h.capabilities.liveNoiseControl && keepsNoise(now) }
        return TestStep.Mode(now.index, target.index, now.name, target.name, noise)
    }

    private fun keepsNoise(mode: ListeningMode) = mode.isPreset

    /**
     * Bose only. Its headphones keep the three tone levels Ruru shows, so putting them back puts back exactly what was there. Sennheiser
     * keeps five or more bands and Ruru shows three averages of them: writing those back would flatten a curve made in its own app.
     */
    internal fun bass(h: HeadphoneState): TestStep.Bass? {
        if (HeadphoneNaming.makerOf(h) != DeviceFamily.BOSE) return null
        val eq = h.eq ?: return null
        val range = h.eqRange ?: -10..10
        val move = maxOf(2, (range.last - range.first) / 4)
        val to = when {
            eq.bass !in range -> return null
            eq.bass - move >= range.first -> eq.bass - move
            eq.bass + move <= range.last -> eq.bass + move
            else -> return null
        }
        return TestStep.Bass(eq, eq.copy(bass = to))
    }

    /** Only ever down, by about a fifth of the whole range, and never to silence. */
    internal fun volume(h: HeadphoneState): TestStep.Volume? {
        // Only the Bose session can set the volume; the others would refuse it.
        if (HeadphoneNaming.makerOf(h) != DeviceFamily.BOSE) return null
        val now = h.volume ?: return null
        val max = h.volumeMax?.takeIf { it > 0 } ?: return null
        val to = now - maxOf(2, max / 5)
        if (now > max || to < 1) return null
        return TestStep.Volume(now, to)
    }
}

/** Where the test stands. */
sealed interface TestPhase {
    data object Idle : TestPhase

    /** The first test: reading, nothing else. */
    data object Looking : TestPhase

    /** There is a result to look over. */
    data object Ready : TestPhase

    /** The second test, on change [number] of [of]. */
    data class Trying(val step: TestStep, val number: Int, val of: Int, val moment: Moment) : TestPhase
    data object Sending : TestPhase

    enum class Moment { CHANGING, ASKING, PUTTING_BACK }
}

/** What went wrong, for one plain sentence on the screen. */
enum class TestProblem { NOT_CONNECTED, LOOK_FAILED, NOT_PUT_BACK, SEND_FAILED, REMOVE_FAILED }

data class TestUi(
    val phase: TestPhase = TestPhase.Idle,
    val result: TestResult? = null,
    val problem: TestProblem? = null,
    /** The list's answer to the result now showing; null until it was sent. */
    val answer: TestAnswer? = null,
    /** This install has a result for these headphones on the list, so it can be taken back. */
    val onList: Boolean = false,
    /** The last press of Take it back went through. */
    val takenBack: Boolean = false,
    /** A test that was cut short was undone when the headphones came back. */
    val putBackLate: Boolean = false,
    /** Whether the headphones report anything the second test can change and put back. */
    val canTry: Boolean = false,
    /** These are the demo headphones: a result of them is never sent. */
    val pretend: Boolean = false,
    /** Test my headphones was pressed on another page: the panel scrolls itself into view, then says so with [HeadphoneTest.arrived]. */
    val arriving: Boolean = false,
) {
    val busy: Boolean get() = phase != TestPhase.Idle && phase != TestPhase.Ready
}

/** What the test needs from the app: the state, one way to change a setting, and the read-only scan. */
interface TestHeadset {
    val state: StateFlow<AppState>
    suspend fun send(command: HeadsetCommand): Boolean
    suspend fun scan(): List<String>
}

/**
 * "Test my headphones". [look] only reads. [tryChanges] changes up to three settings, one at a time, asks after each, and puts each
 * back before the next, whatever happens in between: Stop, no answer, a refused change, or the screen closing. If the app or the
 * connection goes away in the middle, the change is noted in the settings and undone at the next connection to the same model.
 * [send] is the only thing that uploads, from its own button.
 */
class HeadphoneTest(
    private val headset: TestHeadset,
    private val settings: SettingsStore,
    private val sender: TestSender,
    private val appVersion: String,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    /** How long a change may take to show, and how long the question waits before it counts as skipped. */
    private val settleMs: Long = 4_000,
    private val answerMs: Long = 90_000,
) {
    constructor(controller: HeadsetController, settings: SettingsStore, sender: TestSender, appVersion: String) : this(
        object : TestHeadset {
            override val state get() = controller.state
            override suspend fun send(command: HeadsetCommand) = controller.send(command)
            override suspend fun scan() = controller.scanLab()
        },
        settings, sender, appVersion,
    )

    private val current = MutableStateFlow(TestUi())
    val ui: StateFlow<TestUi> = current
    private var job: Job? = null
    private var watching: Job? = null

    /** Undoing an old change and starting a new one never overlap. */
    private val turn = Mutex()

    /** The person's answer to the question now showing: what they heard, or null for Stop. */
    private var question: CompletableDeferred<Heard?>? = null

    /** Stop was pressed, perhaps while a change was still on its way. */
    private var stopping = false

    /** Follows the connection: a different headset gets a clean start, and a test that was cut short is undone. Reads and sends nothing to anyone. */
    fun watch() {
        if (watching != null) return
        watching = scope.launch {
            var shown: String? = null
            // Every new connection is checked once, also to the headphones that were here before: a dropped link can leave a change behind.
            var checked = false
            headset.state.collect { state ->
                if (state.phase != Phase.Connected) {
                    checked = false
                    return@collect
                }
                val model = state.headset.info?.modelName ?: return@collect
                val fresh = TestWire.resultOf(state, emptyList(), appVersion)
                if (model != shown && !current.value.busy) {
                    if (shown != null) current.value = TestUi()
                    shown = model
                }
                if (!checked && !current.value.busy) {
                    checked = true
                    turn.withLock { undoLeftover(state) }
                }
                current.update { it.copy(pretend = state.demo, canTry = TestPlan.steps(state.headset).isNotEmpty(), onList = keyOf(fresh)?.let { key -> key in sentKeys() } ?: false) }
            }
        }
    }

    /**
     * Test my headphones was pressed somewhere other than the panel. With nothing on the panel yet that press is the first test,
     * so the person doesn't have to press a second button of the same name when they get there. A result that is already showing
     * stays. Like [look], it only reads.
     */
    fun open() {
        current.update { it.copy(arriving = true) }
        if (current.value.result == null) look()
    }

    /** The panel is in view. */
    fun arrived() = current.update { it.copy(arriving = false) }

    /** The first test. It reads what the headphones report and changes nothing. */
    fun look() {
        if (current.value.busy) return
        current.update { it.copy(phase = TestPhase.Looking, result = null, problem = null, answer = null, takenBack = false, putBackLate = false) }
        job = scope.launch {
            val state = headset.state.value
            val problem = try {
                if (state.phase != Phase.Connected) TestProblem.NOT_CONNECTED else {
                    // Battery-only headphones answer nothing: their battery comes from an advert, so there is nothing to ask.
                    val lines = if (state.headset.capabilities.batteryOnly || !state.headset.capabilities.ownSettings) emptyList() else headset.scan()
                    val result = TestWire.resultOf(headset.state.value, lines, appVersion)
                    current.update { it.copy(phase = TestPhase.Ready, result = result, pretend = state.demo, canTry = TestPlan.steps(headset.state.value.headset).isNotEmpty()) }
                    null
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (headset.state.value.phase == Phase.Connected) TestProblem.LOOK_FAILED else TestProblem.NOT_CONNECTED
            }
            if (problem != null) current.update { it.copy(phase = TestPhase.Idle, problem = problem) }
        }
    }

    /** The second test: one change at a time, each put back before the next. */
    fun tryChanges() {
        val ui = current.value
        val result = ui.result ?: return
        if (ui.busy) return
        val steps = TestPlan.steps(headset.state.value.headset)
        if (steps.isEmpty()) return
        stopping = false
        current.update { it.copy(phase = TestPhase.Trying(steps[0], 1, steps.size, TestPhase.Moment.CHANGING), problem = null, answer = null, takenBack = false, result = result.copy(tries = emptyList())) }
        job = scope.launch {
            turn.withLock { runSteps(steps) }
            current.update { it.copy(phase = TestPhase.Ready) }
        }
    }

    private suspend fun runSteps(steps: List<TestStep>) {
        for (index in steps.indices) {
            // Planned again from what the headphones say now, so each step starts from the truth and not from what was read a minute ago.
            val step = TestPlan.steps(headset.state.value.headset).firstOrNull { it.part == steps[index].part } ?: continue
            val (tried, stop) = change(step, index + 1, steps.size)
            current.update { it.copy(result = it.result?.let { r -> r.copy(tries = r.tries + tried) }, problem = if (tried.back) null else TestProblem.NOT_PUT_BACK) }
            if (stop || !tried.back) break
        }
    }

    /** Yes, No or Skip on the question now showing. */
    fun answer(heard: Heard) {
        question?.complete(heard)
    }

    /** Stop: the setting is put back and the rest is left out. */
    fun stop() {
        stopping = true
        question?.complete(null)
    }

    /** Sends the result on the screen, after the person pressed Send under it. Nothing else calls this. */
    fun send() {
        val ui = current.value
        val result = ui.result ?: return
        val key = keyOf(result) ?: return
        if (ui.busy || ui.answer != null || headset.state.value.demo) return
        current.update { it.copy(phase = TestPhase.Sending, problem = null, takenBack = false) }
        job = scope.launch {
            try {
                val answer = sender.send(TestWire.body(install(), result) ?: error("not sendable"))
                if (answer.counted) settings.putStringList(SENT_KEY, (sentKeys() - key + key).takeLast(MAX_SENT))
                current.update { it.copy(phase = TestPhase.Ready, answer = answer, onList = it.onList || answer.counted) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                current.update { it.copy(phase = TestPhase.Ready, problem = TestProblem.SEND_FAILED) }
            }
        }
    }

    /** Takes this install's result for the connected headphones off the list. */
    fun takeBack() {
        val ui = current.value
        if (ui.busy || headset.state.value.demo) return
        val result = ui.result ?: TestWire.resultOf(headset.state.value, emptyList(), appVersion)
        val key = keyOf(result) ?: return
        val after = if (ui.result == null) TestPhase.Idle else TestPhase.Ready
        current.update { it.copy(phase = TestPhase.Sending, problem = null) }
        job = scope.launch {
            try {
                sender.remove(TestWire.removeBody(install(), result.maker!!, result.model!!))
                settings.putStringList(SENT_KEY, sentKeys() - key)
                current.update { it.copy(phase = after, answer = null, onList = false, takenBack = true) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                current.update { it.copy(phase = after, problem = TestProblem.REMOVE_FAILED) }
            }
        }
    }

    /** Forgets the result on the screen. A result that was sent stays on the list until Take it back. */
    fun clear() {
        if (current.value.busy) return
        current.update { TestUi(canTry = it.canTry, onList = it.onList, pretend = it.pretend) }
    }

    /** The screen is going away. A change that is under way is still put back. */
    fun close() = scope.cancel()

    private suspend fun change(step: TestStep, number: Int, of: Int): Pair<TestTry, Boolean> {
        fun show(moment: TestPhase.Moment) = current.update { it.copy(phase = TestPhase.Trying(step, number, of, moment)) }
        show(TestPhase.Moment.CHANGING)
        note(step)
        var heard: Heard? = Heard.SKIPPED
        var back = false
        // Whether the headphones were seen in the changed state: only then does another value mean that the person chose it.
        var landed = false
        try {
            if (headset.send(step.change)) {
                landed = waitFor { step.isChanged(it) }
                val asked = CompletableDeferred<Heard?>().also { question = it }
                if (stopping) asked.complete(null)
                show(TestPhase.Moment.ASKING)
                heard = withTimeoutOrNull(answerMs) { Answer(asked.await()) }.let { if (it == null) Heard.SKIPPED else it.heard }
            } else {
                heard = Heard.REFUSED
            }
        } finally {
            question = null
            withContext(NonCancellable) {
                show(TestPhase.Moment.PUTTING_BACK)
                back = putBack(step, landed)
                if (back) forgetNote()
            }
        }
        return TestTry(step.part, heard ?: Heard.SKIPPED, back) to (heard == null || stopping)
    }

    private class Answer(val heard: Heard?)

    /** Puts [step] back and says whether the headphones show it. Tries twice, because the first try can meet a busy link. */
    private suspend fun putBack(step: TestStep, landed: Boolean): Boolean {
        repeat(2) { attempt ->
            val now = headset.state.value
            if (now.phase != Phase.Connected) return false
            // The person moved it themselves while the question was up. That is their choice now, so it stays.
            if (landed && !step.isChanged(now.headset) && !step.isBefore(now.headset)) return true
            if (attempt > 0) delay(settleMs / 4)
            headset.send(step.restore)
            if (waitFor { step.isBefore(it) }) {
                if (step is TestStep.Mode) putNoiseBack(step)
                return true
            }
        }
        return false
    }

    /** Most headphones bring the noise level back with the mode. Where one doesn't, its old level is set again. */
    private suspend fun putNoiseBack(step: TestStep.Mode) {
        val noise = step.noise ?: return
        if (!waitFor { it.noise == noise }) headset.send(HeadsetCommand.SetNoise(noise))
    }

    private suspend fun waitFor(test: (HeadphoneState) -> Boolean): Boolean =
        withTimeoutOrNull(settleMs) { headset.state.first { it.phase == Phase.Connected && test(it.headset) } } != null

    // ---- A test that was cut short ------------------------------------------------------------

    private fun note(step: TestStep) {
        val state = headset.state.value
        if (state.demo) return
        settings.putStringList(UNDO_KEY, listOf(state.headset.info?.modelName ?: return, step.note()))
    }

    private fun forgetNote() {
        if (!headset.state.value.demo) settings.remove(UNDO_KEY)
    }

    /** Undoes the change a closed app or a lost connection left behind, if the headphones still show it. */
    private suspend fun undoLeftover(state: AppState) {
        if (state.demo) return
        val (model, line) = settings.getStringList(UNDO_KEY)?.takeIf { it.size == 2 } ?: return
        if (model != state.headset.info?.modelName) return
        val step = TestStep.parse(line)
        // The first moments of a connection can still be missing values, so give them the time to arrive.
        if (step != null && waitFor { step.isChanged(it) }) {
            if (!putBack(step, landed = true)) return
            current.update { it.copy(putBackLate = true) }
        }
        forgetNote()
    }

    // ---- What is remembered -------------------------------------------------------------------

    /** The random id of the results this install sent, made at the first Send. It is not the library's id, so the two can't be matched. */
    private fun install(): String {
        settings.getString(INSTALL_KEY)?.takeIf { it.length == INSTALL_LENGTH }?.let { return it }
        val made = secureRandomBytes(INSTALL_LENGTH / 2).joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }
        settings.putString(INSTALL_KEY, made)
        return made
    }

    private fun sentKeys(): List<String> = settings.getStringList(SENT_KEY).orEmpty()
    private fun keyOf(result: TestResult): String? = if (result.canSend) "${result.maker} ${result.model}" else null

    companion object {
        const val INSTALL_KEY = "test.install"
        const val SENT_KEY = "test.sent"
        const val UNDO_KEY = "test.undo"
        const val INSTALL_LENGTH = 32
        private const val MAX_SENT = 50
    }
}
