package io.github.langkurst.ruru.app.eq

import io.github.langkurst.ruru.app.settings.MemorySettingsStore
import io.github.langkurst.ruru.dsp.EqProfile
import io.github.langkurst.ruru.dsp.EqProfileCurve
import io.github.langkurst.ruru.dsp.FilterType
import io.github.langkurst.ruru.dsp.ParametricBand
import io.github.langkurst.ruru.dsp.PresetStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The room for saved profiles (50): the question when it is full, what a yes and a no do, and which one is asked about. */
class ProEqStorageTest {
    private lateinit var scope: CoroutineScope
    private var clock = 1_000L

    @BeforeTest
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        clock = 1_000L
    }

    @AfterTest
    fun tearDown() = scope.cancel()

    private fun model() = ProEqModel(
        MemorySettingsStore(), scope, FakeEqBackend(), demoBackend = { FakeEqBackend() },
        debounceMs = 0, saveMs = 0, appVersion = "9.9.9", now = { clock++ },
    )

    private fun code(name: String) = EqProfile(
        name, "0.3.0", "Sony", "WH-1000XM5",
        EqProfileCurve.Parametric(-2.0, listOf(ParametricBand(1000.0, 3.0, 1.0, FilterType.PEAK))),
    ).toCode()

    private val autoEq = "Preamp: -1.0 dB\nFilter 1: ON PK Fc 1000 Hz Gain 2.0 dB Q 1.00\n"

    private fun full(): ProEqModel {
        val m = model()
        repeat(PresetStore.MAX_SAVED) { m.saveAs("p${it + 1}") }
        return m
    }

    @Test
    fun `with room left a save just saves`() {
        val m = model()
        m.saveAs("one")
        assertEquals(1, m.ui.value.presets.count)
        assertNull(m.ui.value.replaceAsk)
    }

    @Test
    fun `the fifty-first save asks which one goes, and saves nothing yet`() {
        val m = full()
        assertEquals(50, m.ui.value.presets.count)
        m.saveAs("p51")
        assertEquals("p1", m.ui.value.replaceAsk?.name)
        assertEquals(50, m.ui.value.presets.count)
        assertTrue(m.ui.value.presets.saved.none { it.name == "p51" })
    }

    @Test
    fun `yes replaces the oldest and saves the new one, no changes nothing`() {
        val m = full()
        m.saveAs("p51")
        m.cancelReplace()
        assertNull(m.ui.value.replaceAsk)
        assertEquals(50, m.ui.value.presets.count)
        assertTrue(m.ui.value.presets.saved.any { it.name == "p1" })
        m.saveAs("p51")
        m.confirmReplace()
        assertNull(m.ui.value.replaceAsk)
        assertEquals(50, m.ui.value.presets.count)
        assertTrue(m.ui.value.presets.saved.none { it.name == "p1" })
        val added = m.ui.value.presets.saved.single { it.name == "p51" }
        assertEquals(added.id, m.ui.value.eq.activePresetId)
    }

    @Test
    fun `playing a preset keeps it, so the one used longest ago is asked about`() {
        val m = full()
        val first = m.ui.value.presets.saved.first { it.name == "p1" }
        m.applyPreset(first.id)
        m.saveAs("p51")
        assertEquals("p2", m.ui.value.replaceAsk?.name)
    }

    @Test
    fun `importing a profile into a full store asks first, and a bad one is refused without asking`() {
        val m = full()
        m.importProfile("this is not a profile")
        assertNull(m.ui.value.replaceAsk)
        assertNotNull(m.ui.value.notice)
        m.importProfile(code("Shared"))
        assertEquals("p1", m.ui.value.replaceAsk?.name)
        assertEquals(50, m.ui.value.presets.count)
        m.confirmReplace()
        assertEquals(50, m.ui.value.presets.count)
        val shared = m.ui.value.presets.saved.single { it.name == "Shared" }
        assertEquals(shared.id, m.ui.value.eq.activePresetId)
        assertTrue(m.ui.value.presets.saved.none { it.name == "p1" })
    }

    @Test
    fun `importing an AutoEq file into a full store asks first and cancel keeps everything`() {
        val m = full()
        m.importAutoEq("HD600 ParametricEQ.txt", autoEq)
        assertEquals("p1", m.ui.value.replaceAsk?.name)
        m.cancelReplace()
        assertEquals(50, m.ui.value.presets.count)
        assertTrue(m.ui.value.presets.saved.none { it.name.startsWith("HD600") })
        m.importAutoEq("HD600 ParametricEQ.txt", autoEq)
        m.confirmReplace()
        assertEquals(50, m.ui.value.presets.count)
        assertTrue(m.ui.value.presets.saved.any { it.name == "HD600" })
    }

    @Test
    fun `an AutoEq file that cannot be read is refused before any question`() {
        val m = full()
        m.importAutoEq("junk.txt", "nothing here")
        assertNull(m.ui.value.replaceAsk)
        assertNotNull(m.ui.value.notice)
    }

    @Test
    fun `the replaced profile that was the sound being played makes way for the new one`() {
        val m = full()
        val first = m.ui.value.presets.saved.first { it.name == "p1" }
        // Make p1 the oldest again: play everything else after it.
        m.applyPreset(first.id)
        for (p in m.ui.value.presets.saved.filter { it.id != first.id }) m.applyPreset(p.id)
        m.saveAs("p51")
        assertEquals("p1", m.ui.value.replaceAsk?.name)
        m.confirmReplace()
        assertTrue(m.ui.value.presets.saved.none { it.name == "p1" })
        assertEquals(m.ui.value.presets.saved.single { it.name == "p51" }.id, m.ui.value.eq.activePresetId)
    }
}
