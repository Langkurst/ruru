package io.github.langkurst.ruru.app.eq

import io.github.langkurst.ruru.app.settings.MemorySettingsStore
import io.github.langkurst.ruru.dsp.EqProfile
import io.github.langkurst.ruru.dsp.EqProfileCurve
import io.github.langkurst.ruru.dsp.FilterType
import io.github.langkurst.ruru.dsp.ParametricBand
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The Try preview on a dispatcher that runs coroutines at once on the calling thread (like Main.immediate), with a backend
 * that never suspends. Anything that took the preview lock and then started a coroutine that takes it again would spin
 * forever, so every step runs on its own thread that is given a limit and a hang fails the test instead of blocking the run.
 */
class ProEqPreviewEagerTest {
    private val warm = EqProfile("Warm", null, null, null, EqProfileCurve.Parametric(-3.0, listOf(ParametricBand(100.0, 4.0, 1.0, FilterType.PEAK)))).toCode()

    private fun guarded(what: String, block: () -> Unit) {
        var failure: Throwable? = null
        val t = Thread { try { block() } catch (e: Throwable) { failure = e } }
        t.isDaemon = true
        t.start()
        t.join(5_000)
        assertTrue(!t.isAlive, "$what hung (the preview lock was taken again by the same thread)")
        failure?.let { throw it }
    }

    private fun run(previewMs: Long, steps: (ProEqModel, FakeEqBackend) -> Unit) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val be = FakeEqBackend()
            val m = ProEqModel(MemorySettingsStore(), scope, be, demoBackend = { FakeEqBackend() }, debounceMs = 0, saveMs = 0, previewMs = previewMs, previewTickMs = 50)
            m.setEnabled(true)
            steps(m, be)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `try then undo on an eager dispatcher does not hang and puts the sound back`() {
        guarded("try and undo") {
            run(30_000) { m, _ ->
                val original = m.ui.value.eq
                assertTrue(m.startPreview(warm, "Warm"))
                m.undoPreview()
                assertNull(m.ui.value.preview)
                assertEquals(original, m.ui.value.eq)
            }
        }
    }

    @Test
    fun `try then keep on an eager dispatcher hands over once and does not hang`() {
        guarded("try and keep") {
            run(30_000) { m, _ ->
                assertTrue(m.startPreview(warm, "Warm"))
                var kept = 0
                m.keepPreview { _, _ -> kept++ }
                m.keepPreview { _, _ -> kept++ }
                assertEquals(1, kept)
                assertNull(m.ui.value.preview)
            }
        }
    }

    @Test
    fun `try then stop and a second try on an eager dispatcher do not hang`() {
        guarded("try, stop, try") {
            run(30_000) { m, _ ->
                assertTrue(m.startPreview(warm, "Warm"))
                assertTrue(m.startPreview(warm, "Warm"))
                m.stopPreview()
                assertNull(m.ui.value.preview)
            }
        }
    }

    @Test
    fun `try then close on an eager dispatcher does not hang`() {
        guarded("try and close") {
            run(30_000) { m, be ->
                val original = m.ui.value.eq
                assertTrue(m.startPreview(warm, "Warm"))
                m.close()
                assertEquals(original, be.applied.last())
            }
        }
    }

    @Test
    fun `a preview time of zero ends at once on an eager dispatcher without hanging`() {
        guarded("try with no time") {
            run(0) { m, _ ->
                val original = m.ui.value.eq
                assertTrue(m.startPreview(warm, "Warm"))
                assertNull(m.ui.value.preview)
                assertEquals(original, m.ui.value.eq)
            }
        }
    }
}
