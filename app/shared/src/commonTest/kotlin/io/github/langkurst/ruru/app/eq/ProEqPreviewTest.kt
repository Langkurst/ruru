package io.github.langkurst.ruru.app.eq

import io.github.langkurst.ruru.app.settings.MemorySettingsStore
import io.github.langkurst.ruru.dsp.EqProfile
import io.github.langkurst.ruru.dsp.EqProfileCurve
import io.github.langkurst.ruru.dsp.FilterType
import io.github.langkurst.ruru.dsp.ParametricBand
import io.github.langkurst.ruru.dsp.ProEqState
import io.github.langkurst.ruru.link.Words
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** "Try for 30 seconds": the profile plays, nothing is saved, and the sound from before comes back exactly. */
class ProEqPreviewTest {
    private lateinit var scope: CoroutineScope
    private val settings = MemorySettingsStore()
    private val backend = FakeEqBackend()

    @BeforeTest
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }

    @AfterTest
    fun tearDown() = scope.cancel()

    private fun model(previewMs: Long = 30_000, be: EqBackend = backend) =
        ProEqModel(settings, scope, be, demoBackend = { FakeEqBackend() }, debounceMs = 0, saveMs = 10, previewMs = previewMs, previewTickMs = 50)

    private fun code(gain: Double, freq: Double = 1000.0, name: String = "Tried") =
        EqProfile(name, null, null, null, EqProfileCurve.Parametric(-3.0, listOf(ParametricBand(freq, gain, 1.0, FilterType.PEAK)))).toCode()

    private val warm get() = code(4.0, 100.0, "Warm")
    private val bright get() = code(5.0, 8000.0, "Bright")

    @Test
    fun `trying plays the profile on and shows it, and the sound saved does not change`() = runBlocking {
        val m = model()
        m.setGraphicGain(2, 3.0)
        m.setEnabled(true)
        m.settle()
        m.flushSave()
        val before = m.ui.value.eq
        val savedBefore = settings.getString(ProEqModel.KEY_STATE)

        assertTrue(m.startPreview(warm, "Warm one"))
        m.settle()
        assertNotEquals(before, m.ui.value.eq)
        assertEquals("Warm one", m.ui.value.preview?.title)
        assertEquals(30, m.ui.value.preview?.secondsLeft)
        assertTrue(backend.applied.last().enabled)
        assertEquals(m.ui.value.eq, backend.applied.last())

        m.flushSave()
        delay(60) // a save that was waiting
        m.flushSave()
        assertEquals(savedBefore, settings.getString(ProEqModel.KEY_STATE), "what is saved is the sound from before, not the one being tried")
        m.close()
    }

    @Test
    fun `undo puts back exactly the curve, preamp and switch from before`() = runBlocking {
        val m = model()
        m.setGraphicGain(4, -2.0)
        m.setAutoPreamp(false)
        m.setPreampDb(-4.0)
        m.setEnabled(true)
        m.settle()
        val before = m.ui.value.eq
        m.startPreview(warm, "Warm")
        m.settle()
        m.undoPreview()
        m.settle()
        assertEquals(before, m.ui.value.eq)
        assertNull(m.ui.value.preview)
        assertEquals(before, backend.applied.last(), "the backend has the old sound again")
        m.close()
    }

    @Test
    fun `when the time runs out the sound goes back by itself`() = runBlocking {
        val m = model(previewMs = 200)
        m.setGraphicGain(1, 2.0)
        m.setEnabled(true)
        m.settle()
        val before = m.ui.value.eq
        m.startPreview(warm, "Warm")
        delay(120)
        assertEquals("Warm", m.ui.value.preview?.title, "still trying part way through")
        delay(400)
        m.settle()
        assertNull(m.ui.value.preview)
        assertEquals(before, m.ui.value.eq)
        assertEquals(before, backend.applied.last())
        m.close()
    }

    @Test
    fun `a second try goes back to the original, not to the first profile`() = runBlocking {
        val m = model()
        m.setGraphicGain(0, 1.0)
        m.setEnabled(true)
        m.settle()
        val before = m.ui.value.eq
        m.startPreview(warm, "Warm")
        val first = m.ui.value.eq
        m.startPreview(bright, "Bright")
        m.settle()
        assertEquals("Bright", m.ui.value.preview?.title)
        assertNotEquals(first, m.ui.value.eq)
        m.undoPreview()
        m.settle()
        assertEquals(before, m.ui.value.eq, "not the first preview")
        assertEquals(before, backend.applied.last())
        m.close()
    }

    @Test
    fun `nothing reaches the presets until the profile is added, and keep hands over the code`() = runBlocking {
        val m = model()
        m.setEnabled(true)
        m.settle()
        m.flushSave()
        val presetsBefore = m.ui.value.presets
        val storedBefore = settings.getStringList(ProEqModel.KEY_PRESETS)
        val original = m.ui.value.eq
        m.startPreview(warm, "Warm one")
        m.settle()
        m.flushSave()
        assertEquals(presetsBefore, m.ui.value.presets)
        assertEquals(storedBefore, settings.getStringList(ProEqModel.KEY_PRESETS))

        var kept: Pair<String, String>? = null
        assertTrue(m.ui.value.preview != null)
        m.keepPreview { c, t -> kept = c to t }
        m.settle()
        assertEquals(warm to "Warm one", kept)
        assertNull(m.ui.value.preview)
        assertEquals(presetsBefore, m.ui.value.presets, "Keep proposes the profile; the Add card is what saves it")
        assertEquals(original, m.ui.value.eq, "the sound from before is back while the Add card decides")
        m.close()
    }

    @Test
    fun `trying while the equaliser was off turns it on, and undo turns it off again`() = runBlocking {
        val m = model()
        m.setGraphicGain(2, 2.0)
        m.settle()
        assertFalse(m.ui.value.eq.enabled)
        val before = m.ui.value.eq
        val offsBefore = backend.offCount
        m.startPreview(warm, "Warm")
        m.settle()
        assertTrue(m.ui.value.eq.enabled)
        assertEquals(EqBackendStatus.On, m.ui.value.status)
        m.undoPreview()
        m.settle()
        assertEquals(before, m.ui.value.eq)
        assertFalse(m.ui.value.eq.enabled)
        assertEquals(EqBackendStatus.Ready, m.ui.value.status)
        assertTrue(backend.offCount > offsBefore, "the backend was told to switch off")
        m.close()
    }

    @Test
    fun `leaving the screen ends the trial the same way`() = runBlocking {
        val m = model()
        m.setGraphicGain(2, 2.0)
        m.setEnabled(true)
        m.settle()
        val before = m.ui.value.eq
        m.startPreview(warm, "Warm")
        m.stopPreview()
        m.settle()
        assertEquals(before, m.ui.value.eq)
        assertNull(m.ui.value.preview)
        m.close()
    }

    @Test
    fun `an edit while trying puts the original back first, so the trial is never saved`() = runBlocking {
        val m = model()
        m.setEnabled(true)
        m.settle()
        val before = m.ui.value.eq
        m.startPreview(warm, "Warm")
        m.setGraphicGain(3, 1.0)
        m.settle()
        m.flushSave()
        assertNull(m.ui.value.preview)
        assertEquals(before.mode, m.ui.value.eq.mode, "the edit is to the person's own sound, not the one that was being tried")
        assertEquals(1.0, m.ui.value.eq.graphicGainsDb[3])
        assertEquals(m.ui.value.eq.encode(), settings.getString(ProEqModel.KEY_STATE))
        m.close()
    }

    @Test
    fun `a code that cannot be read, or an equaliser that cannot run, changes nothing`() = runBlocking {
        val m = model()
        m.setEnabled(true)
        m.settle()
        val before = m.ui.value.eq
        assertFalse(m.startPreview("RURU-EQ1:not-a-profile", "Bad"))
        assertNull(m.ui.value.preview)
        assertEquals(before, m.ui.value.eq)

        val unavailable = FakeEqBackend(initial = EqBackendStatus.Unavailable(Words("eq_unavailable_here")))
        val n = ProEqModel(MemorySettingsStore(), scope, unavailable, debounceMs = 0, saveMs = 10)
        assertFalse(n.ui.value.canPreview)
        assertFalse(n.startPreview(warm, "Warm"))
        assertNull(n.ui.value.preview)
        assertEquals(0, unavailable.applied.size)
        n.close()
        m.close()
    }

    @Test
    fun `closing during a trial with the equaliser off puts the backend off and clears the marker`() = runBlocking {
        val m = model()
        m.settle()
        m.startPreview(warm, "Warm")
        m.settle()
        val offs = backend.offCount
        m.close()
        delay(300)
        assertTrue(backend.offCount > offs, "the backend was told to switch off")
        assertEquals(EqBackendStatus.Ready, backend.status.value)
        assertFalse(settings.getBoolean(ProEqModel.KEY_PREVIEWING, false))
    }

    @Test
    fun `closing during a trial with the equaliser on puts the original back on the backend`() = runBlocking {
        val m = model()
        m.setGraphicGain(3, 2.0)
        m.setEnabled(true)
        m.settle()
        m.flushSave()
        val original = m.ui.value.eq
        m.startPreview(warm, "Warm")
        m.settle()
        m.close()
        delay(300)
        assertEquals(original, backend.applied.last())
    }

    @Test
    fun `after a crash during a trial the next start puts the backend off`() = runBlocking {
        val first = model()
        first.settle()
        first.startPreview(warm, "Warm")
        first.settle()
        assertEquals(EqBackendStatus.On, backend.status.value)
        // The app dies here: no close, no restore. A new model starts on the same settings and backend.
        val offs = backend.offCount
        val second = model()
        second.settle()
        assertTrue(backend.offCount > offs)
        assertEquals(EqBackendStatus.Ready, backend.status.value)
        assertFalse(settings.getBoolean(ProEqModel.KEY_PREVIEWING, false))
        second.close()
        first.close()
    }

    @Test
    fun `an ordinary start with the equaliser off does not touch the backend`() = runBlocking {
        val m = model()
        m.settle()
        assertEquals(0, backend.offCount)
        assertEquals(0, backend.applied.size)
        m.close()
    }

    @Test
    fun `swapping to demo mode during a trial puts the original back on the real backend`() = runBlocking {
        val m = model()
        m.settle()
        m.startPreview(warm, "Warm")
        m.settle()
        assertEquals(EqBackendStatus.On, backend.status.value)
        m.setDemo(true)
        delay(300)
        assertEquals(EqBackendStatus.Ready, backend.status.value, "the real backend is off again")
        assertNull(m.ui.value.preview)
        m.setDemo(false)
        m.close()
    }

    @Test
    fun `reset during a trial resets the person's own sound, and its undo brings back that sound, not the trial`() = runBlocking {
        val m = model()
        m.setGraphicGain(3, 2.0)
        m.setEnabled(true)
        m.settle()
        m.flushSave()
        val original = m.ui.value.eq
        m.startPreview(warm, "Warm")
        m.settle()
        m.resetToFlat()
        m.settle()
        assertEquals(original, m.ui.value.undoReset)
        m.undoReset()
        m.settle()
        m.flushSave()
        assertEquals(original, m.ui.value.eq)
        assertEquals(original.encode(), settings.getString(ProEqModel.KEY_STATE))
        m.close()
    }

    @Test
    fun `reset during a trial on a sound that was flat offers no undo that brings the trial back`() = runBlocking {
        val m = model()
        m.settle()
        assertTrue(m.ui.value.eq.isFlat())
        m.startPreview(warm, "Warm")
        m.settle()
        m.resetToFlat()
        m.settle()
        assertNull(m.ui.value.undoReset)
        assertNull(m.ui.value.preview)
        assertTrue(m.ui.value.eq.isFlat())
        m.close()
    }

    @Test
    fun `copy, share, export and update to my current curve carry the person's sound, not the trial`() = runBlocking {
        val m = model()
        m.setGraphicGain(3, 2.0)
        m.setEnabled(true)
        m.settle()
        val code = m.exportCode()
        val text = m.exportText()
        val profile = m.currentProfile()
        m.startPreview(warm, "Warm")
        m.settle()
        assertEquals(code, m.exportCode())
        assertEquals(text, m.exportText())
        assertEquals(profile, m.currentProfile())
        m.close()
    }

    @Test
    fun `saving the sound during a trial saves the person's sound, not the trial`() = runBlocking {
        val m = model()
        m.setGraphicGain(3, 2.0)
        m.setEnabled(true)
        m.settle()
        val original = m.ui.value.eq
        m.startPreview(warm, "Warm")
        m.settle()
        m.saveAs("Mine")
        m.settle()
        val saved = m.ui.value.presets.saved.last()
        assertEquals("Mine", saved.name)
        assertEquals(original.graphicGainsDb, saved.graphicGainsDb)
        assertEquals(original.mode, saved.mode)
        assertNull(m.ui.value.preview)
        m.close()
    }

    private fun backToOriginal(m: ProEqModel, be: FakeEqBackend, original: ProEqState): Boolean {
        val ui = m.ui.value
        return ui.preview == null && ui.eq == original && (be.applied.isEmpty() || be.applied.last() == original)
    }

    @Test
    fun `four callers and the timer at once never leave a trial stuck on`() = runBlocking {
        var stuck = 0
        repeat(60) { round ->
            val store = MemorySettingsStore()
            val be = FakeEqBackend()
            val m = ProEqModel(store, scope, be, demoBackend = { FakeEqBackend() }, debounceMs = 0, saveMs = 0, previewMs = 4, previewTickMs = 1)
            m.setGraphicGain(2, 2.0)
            m.setEnabled(true)
            m.settle()
            val original = m.ui.value.eq
            val jobs = (0 until 4).map { t ->
                scope.launch(Dispatchers.Default) {
                    repeat(200) { i ->
                        when ((i + t) % 4) {
                            0, 1 -> m.startPreview(if (i % 2 == 0) warm else bright, "t$t")
                            2 -> m.undoPreview()
                            else -> m.keepPreview { _, _ -> }
                        }
                    }
                }
            }
            jobs.forEach { it.join() }
            // Wait until it has settled (any timer is 4 ms, but a busy machine can be slow), capped at 5 s: then everything
            // must be back as it was and nothing left running.
            var waited = 0
            while (waited < 5_000 && !backToOriginal(m, be, original)) {
                delay(10)
                waited += 10
            }
            m.settle()
            if (!backToOriginal(m, be, original)) stuck++
            m.close()
        }
        assertEquals(0, stuck, "rounds that ended with the trial still on or the sound not back")
    }

    @Test
    fun `the Library's Try action exists only where a trial can run`() {
        val m = model()
        assertTrue(io.github.langkurst.ruru.ui.pages.tryAction(m, m.ui.value) != null)
        assertNull(io.github.langkurst.ruru.ui.pages.tryAction(null, m.ui.value))
        val unavailable = ProEqModel(MemorySettingsStore(), scope, FakeEqBackend(initial = EqBackendStatus.Unavailable(Words("eq_unavailable_here"))))
        assertNull(io.github.langkurst.ruru.ui.pages.tryAction(unavailable, unavailable.ui.value))
        m.close()
        unavailable.close()
    }

    /** A backend whose every write takes 0 to 2 ms, like a real one writing a file. */
    private class SlowBackend(private val inner: FakeEqBackend) : EqBackend by inner {
        override suspend fun apply(state: ProEqState) {
            delay(kotlin.random.Random.nextLong(0, 3))
            inner.apply(state)
        }

        override suspend fun off() {
            delay(kotlin.random.Random.nextLong(0, 3))
            inner.off()
        }
    }

    @Test
    fun `with a slow backend and several threads the last write carries the sound on the screen`() = runBlocking {
        var wrong = 0
        repeat(120) {
            val fake = FakeEqBackend()
            val m = ProEqModel(MemorySettingsStore(), scope, SlowBackend(fake), demoBackend = { FakeEqBackend() }, debounceMs = 0, saveMs = 0, previewMs = 2, previewTickMs = 1)
            m.setEnabled(true)
            m.settle()
            val jobs = (0 until 4).map { t ->
                scope.launch(Dispatchers.Default) {
                    repeat(60) { i ->
                        when ((i + t) % 5) {
                            0 -> m.startPreview(if (i % 2 == 0) warm else bright, "t$t")
                            1 -> m.undoPreview()
                            else -> m.setGraphicGain((i + t) % 10, ((i * 7 + t) % 9 - 4).toDouble())
                        }
                    }
                }
            }
            jobs.forEach { it.join() }
            var waited = 0
            while (waited < 5_000 && m.ui.value.preview != null) {
                delay(10)
                waited += 10
            }
            m.settle()
            delay(30)
            val screen = m.ui.value.eq
            val last = fake.applied.lastOrNull()
            // Backend and screen agree (the last write is the screen's sound), and no crash marker is left once the trial is over.
            if (m.ui.value.preview != null || last == null || last != screen) wrong++
            m.close()
        }
        assertEquals(0, wrong, "rounds where the backend ended on an older sound than the screen")
    }
}
