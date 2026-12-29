package io.github.langkurst.ruru.app.eq

import io.github.langkurst.ruru.app.settings.MemorySettingsStore
import io.github.langkurst.ruru.dsp.AutoEqParser
import io.github.langkurst.ruru.dsp.BuiltInPresets
import io.github.langkurst.ruru.dsp.FilterType
import io.github.langkurst.ruru.dsp.ParametricBand
import io.github.langkurst.ruru.dsp.ProEq
import io.github.langkurst.ruru.dsp.ProEqMode
import io.github.langkurst.ruru.dsp.ProEqState
import io.github.langkurst.ruru.link.Words
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The Pro EQ model against a stand-in backend: what reaches the backend, what is saved, and what each headset remembers. */
class ProEqModelTest {
    private lateinit var scope: CoroutineScope
    private val settings = MemorySettingsStore()
    private val backend = FakeEqBackend()

    @BeforeTest
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }

    @AfterTest
    fun tearDown() = scope.cancel()

    private fun model(store: MemorySettingsStore = settings, be: EqBackend = backend) =
        ProEqModel(store, scope, be, demoBackend = { FakeEqBackend() }, debounceMs = 30, saveMs = 30)

    @Test
    fun `switching on goes to the backend at once and switching off undoes it`() = runBlocking {
        val m = model()
        m.setEnabled(true)
        m.settle()
        assertEquals(EqBackendStatus.On, m.ui.value.status)
        assertTrue(backend.applied.last().enabled)
        m.setEnabled(false)
        m.settle()
        assertEquals(1, backend.offCount)
        assertEquals(EqBackendStatus.Ready, m.ui.value.status)
    }

    @Test
    fun `a drag of many slider moves reaches the backend once, with the last value`() = runBlocking {
        val m = model()
        m.setEnabled(true)
        m.settle()
        val before = backend.applied.size
        for (i in 1..24) m.setGraphicGain(2, i * 0.5)
        m.settle()
        assertEquals(before + 1, backend.applied.size, "one write for the whole drag")
        assertEquals(12.0, backend.applied.last().graphicGainsDb[2], "the last value, clamped to 12 dB")
    }

    @Test
    fun `a change shows at once and is saved a moment later, then loads back`() = runBlocking {
        val m = model()
        m.setGraphicGain(0, 4.5)
        assertEquals(4.5, m.ui.value.eq.graphicGainsDb[0], "shown before it is saved")
        m.saveAs("Mine")
        m.flushSave()
        val again = model()
        assertEquals(4.5, again.ui.value.eq.graphicGainsDb[0])
        assertEquals("Mine", again.ui.value.activePreset?.name)
        assertTrue(settings.contains("eq.presets"), "the preset store sits under the key a backup carries")
    }

    @Test
    fun `an edit makes the sound Custom and Save as makes it a preset again`() {
        val m = model()
        m.applyPreset(BuiltInPresets.BASS_ID)
        assertEquals(BuiltInPresets.BASS_ID, m.ui.value.eq.activePresetId)
        m.setMode(ProEqMode.PARAMETRIC)
        assertEquals(BuiltInPresets.BASS_ID, m.ui.value.eq.activePresetId, "switching the editor keeps the sound")
        m.setBand(0, m.ui.value.eq.bands[0].copy(gainDb = 2.0))
        assertNull(m.ui.value.activePreset, "now Custom")
        m.saveAs("My bass")
        assertEquals("My bass", m.ui.value.activePreset?.name)
        assertFalse(m.ui.value.activePreset!!.isBuiltIn)
        m.rename(m.ui.value.eq.activePresetId!!, "Bass again")
        assertEquals("Bass again", m.ui.value.activePreset?.name)
        m.delete(m.ui.value.eq.activePresetId!!)
        assertNull(m.ui.value.activePreset)
        assertTrue(m.ui.value.presets.saved.isEmpty())
    }

    @Test
    fun `bands can be added up to the limit and removed`() {
        val m = model()
        m.setMode(ProEqMode.PARAMETRIC)
        val start = m.ui.value.eq.bands.size
        repeat(ProEq.MAX_BANDS + 5) { m.addBand() }
        assertEquals(ProEq.MAX_BANDS, m.ui.value.eq.bands.size)
        m.removeBand(0)
        assertEquals(ProEq.MAX_BANDS - 1, m.ui.value.eq.bands.size)
        assertTrue(start <= ProEq.MAX_BANDS)
        m.setBand(0, ParametricBand(99999.0, 40.0, 50.0, FilterType.HIGH_SHELF))
        val b = m.ui.value.eq.bands[0]
        assertEquals(ProEq.MAX_FREQUENCY_HZ, b.frequencyHz)
        assertEquals(ProEq.MAX_GAIN_DB, b.gainDb)
        assertEquals(ProEq.MAX_Q, b.q)
    }

    @Test
    fun `each pair of headphones gets its own preset back, found by name and never by address`() {
        val m = model()
        m.setHeadphone("Alex QC Ultra")
        m.applyPreset(BuiltInPresets.BASS_ID)
        m.setHeadphone("Spare Headphones")
        m.applyPreset(BuiltInPresets.VOCAL_ID)
        m.setHeadphone("  alex   qc ULTRA ")
        assertEquals(BuiltInPresets.BASS_ID, m.ui.value.eq.activePresetId)
        m.setHeadphone("Spare Headphones")
        assertEquals(BuiltInPresets.VOCAL_ID, m.ui.value.eq.activePresetId)
        val stored = m.ui.value.presets.perHeadset
        assertEquals(setOf("alex qc ultra", "spare headphones"), stored.keys)
        m.setHeadphone(null)
        assertEquals(BuiltInPresets.VOCAL_ID, m.ui.value.eq.activePresetId, "no headphones: the sound stays")
    }

    @Test
    fun `the headphones used last time keep the sound the person left, edits included`() = runBlocking {
        val first = model()
        first.setHeadphone("Alex QC Ultra")
        first.applyPreset(BuiltInPresets.BASS_ID)
        first.setMode(ProEqMode.PARAMETRIC)
        first.setBand(0, first.ui.value.eq.bands[0].copy(gainDb = -4.0))
        first.flushSave()
        val gain = first.ui.value.eq.bands[0].gainDb
        val second = model()
        second.setHeadphone("Alex QC Ultra")
        assertEquals(gain, second.ui.value.eq.bands[0].gainDb)
        assertNull(second.ui.value.activePreset)
    }

    @Test
    fun `demo mode works on its own copy and leaves the real settings and backend alone`() = runBlocking {
        val m = model()
        m.setGraphicGain(0, 3.0)
        m.flushSave()
        val realState = settings.getString(ProEqModel.KEY_STATE)
        val applied = backend.applied.size
        m.setDemo(true)
        assertEquals(0.0, m.ui.value.eq.graphicGainsDb[0], "demo starts from nothing")
        m.setEnabled(true)
        m.setGraphicGain(0, -6.0)
        m.saveAs("Demo preset")
        m.settle()
        m.flushSave()
        assertEquals(realState, settings.getString(ProEqModel.KEY_STATE), "the real settings did not change")
        assertEquals(applied, backend.applied.size, "the real backend was not asked")
        m.setDemo(false)
        assertEquals(3.0, m.ui.value.eq.graphicGainsDb[0], "back to the person's own sound")
        assertTrue(m.ui.value.presets.saved.isEmpty())
    }

    @Test
    fun `an AutoEq file becomes a preset that is played, and a bad file leaves a notice`() {
        val m = model()
        m.importAutoEq("My Cans ParametricEQ.txt", "Preamp: -3.0 dB\nFilter 1: ON PK Fc 100 Hz Gain 4.0 dB Q 1.00\nFilter 2: ON HSC Fc 8000 Hz Gain -2.0 dB Q 0.70\n")
        val ui = m.ui.value
        assertEquals("My Cans", ui.activePreset?.name)
        assertEquals(ProEqMode.PARAMETRIC, ui.eq.mode)
        assertEquals(2, ui.eq.bands.size)
        assertNull(ui.notice)
        m.importAutoEq("notes.txt", "this is not a preset")
        assertEquals(Words("eq_import_failed"), m.ui.value.notice)
        assertEquals(1, m.ui.value.presets.saved.size, "a bad file adds nothing")
        m.dismissNotice()
        assertNull(m.ui.value.notice)
    }

    @Test
    fun `export gives an AutoEq file that reads back to the same bands`() {
        val m = model()
        m.applyPreset(BuiltInPresets.PODCAST_ID)
        val parsed = AutoEqParser.parse(m.exportText(), id = "x", name = "x")
        assertEquals(m.ui.value.eq.outputBands().size, parsed.bands.size)
        assertEquals(m.ui.value.eq.desktopPreampDb(), parsed.preampDb)
    }

    @Test
    fun `settings saved while the preset taken out after 0_3_9 was playing open as Custom with the same sound`() {
        // "qc_ultra" was a built-in preset up to 0.3.9. Its id is in the saved state and under the headphones' name.
        val bands = listOf(
            ParametricBand(90.0, -2.0, 0.8, FilterType.LOW_SHELF),
            ParametricBand(4200.0, 2.4, 2.75),
            ParametricBand(9000.0, 1.8, 0.8, FilterType.HIGH_SHELF),
        )
        val saved = ProEqState(enabled = true, mode = ProEqMode.PARAMETRIC, bands = bands, preampDb = -2.5, autoPreamp = false, activePresetId = "qc_ultra")
        val old = MemorySettingsStore()
        old.putString(ProEqModel.KEY_STATE, saved.encode())
        old.putStringList(ProEqModel.KEY_PRESETS, listOf("""{"saved":[],"perHeadset":{"my headphones":"qc_ultra"}}"""))

        val m = model(old)
        assertNull(m.ui.value.activePreset, "the page calls it Custom")
        assertFalse(m.ui.value.presets.all().any { it.id == "qc_ultra" }, "the preset is not offered")
        assertEquals(bands, m.ui.value.eq.bands)
        assertEquals(-2.5, m.ui.value.eq.preampDb)
        assertTrue(m.ui.value.eq.enabled)

        m.setHeadphone("My Headphones")
        assertEquals(bands, m.ui.value.eq.bands, "connecting the headphones that used it plays nothing over the sound")

        m.saveAs("My old sound")
        assertEquals("My old sound", m.ui.value.activePreset?.name, "and it can be kept under a name")
        assertEquals(bands, m.ui.value.activePreset?.bands)
    }

    @Test
    fun `without a limiter the preamp shown is never above what the boosts need`() {
        val m = model()
        m.setGraphicGain(5, 12.0)
        m.setPreampDb(0.0)
        val ui = m.ui.value
        assertFalse(ui.hasLimiter)
        assertTrue(ui.shownPreampDb < -5.0, "a +12 dB boost needs headroom, got ${ui.shownPreampDb}")
        assertEquals(ui.eq.desktopPreampDb(), ui.shownPreampDb)
    }

    @Test
    fun `status and the setup note come from the backend, and its one button goes back to it`() {
        val needs = FakeEqBackend(EqStatuses.apoNotInstalled())
        val m = model(MemorySettingsStore(), needs)
        val status = m.ui.value.status as EqBackendStatus.NeedsSetup
        assertEquals(EqSetupKind.OPEN_WEBSITE, status.action.kind)
        assertEquals(EqStatuses.APO_URL, status.action.url)
        assertFalse(m.ui.value.status.switchable)
        assertNotNull(m.ui.value.setupNote)
        val allow = EqSetupAction(EqSetupKind.ALLOW, Words("eq_apo_consent", "x"), Words("eq_apo_allow"))
        m.perform(allow)
        m.refresh()
        assertEquals(listOf(allow), needs.performed)
        assertEquals(1, needs.refreshCount)
    }

    @Test
    fun `a model with no backend says so and does not fail`() {
        val m = ProEqModel(MemorySettingsStore(), scope, real = null)
        assertTrue(m.ui.value.status is EqBackendStatus.Unavailable)
        m.setEnabled(true)
        m.setGraphicGain(1, 2.0)
        assertEquals(2.0, m.ui.value.eq.graphicGainsDb[1])
    }

    @Test
    fun `what is on when Ruru starts is applied again`() = runBlocking {
        val first = model()
        first.setEnabled(true)
        first.flushSave()
        val be = FakeEqBackend()
        val second = model(settings, be)
        second.settle()
        assertTrue(be.applied.single().enabled)
    }

    // ---- reset to flat, and undo

    private fun bent(m: ProEqModel) {
        for (i in 0 until 10) m.setGraphicGain(i, if (i % 2 == 0) 5.0 else -4.0)
        m.setPreampDb(-7.0)
    }

    @Test
    fun `reset brings every gain and the preamp back to flat, keeps the switch, and leaves saved presets alone`() = runBlocking {
        val m = model()
        m.setEnabled(true)
        bent(m)
        m.saveAs("Mine")
        m.setGraphicGain(3, 9.0)
        val savedBefore = m.ui.value.presets
        m.resetToFlat()
        m.settle()
        val eq = m.ui.value.eq
        assertEquals(List(10) { 0.0 }, eq.graphicGainsDb)
        assertEquals(0.0, eq.preampDb)
        assertTrue(eq.isFlat() && eq.enabled)
        assertNull(m.ui.value.activePreset, "it is Custom again")
        assertEquals(savedBefore, m.ui.value.presets, "saved presets are not touched")
        assertEquals(List(10) { 0.0 }, backend.applied.last().graphicGainsDb, "the backend runs the flat sound")
        assertEquals(5.0, m.ui.value.presets.saved.single().graphicGainsDb[0], "the saved preset is still there with its own gains")
    }

    @Test
    fun `reset puts the parametric list back to its default bands`() {
        val m = model()
        m.setMode(ProEqMode.PARAMETRIC)
        m.addBand()
        m.setBand(0, m.ui.value.eq.bands[0].copy(gainDb = 6.0))
        m.resetToFlat()
        val eq = m.ui.value.eq
        assertEquals(ProEqMode.PARAMETRIC, eq.mode, "it stays in the editor it was in")
        assertEquals(ProEq.bandsFromGraphic(List(10) { 0.0 }), eq.bands)
        assertTrue(eq.isFlat())
    }

    @Test
    fun `undo brings the sound back exactly, and only for a few seconds`() = runBlocking {
        val m = ProEqModel(settings, scope, backend, demoBackend = { FakeEqBackend() }, debounceMs = 0, saveMs = 0, undoMs = 150)
        m.setEnabled(true)
        bent(m)
        val before = m.ui.value.eq
        m.resetToFlat()
        assertEquals(before, m.ui.value.undoReset, "the old sound is kept for Undo")
        m.undoReset()
        assertEquals(before, m.ui.value.eq)
        assertNull(m.ui.value.undoReset)
        m.settle()
        assertEquals(before.graphicGainsDb, backend.applied.last().graphicGainsDb, "the backend gets it back too")

        m.resetToFlat()
        assertNotNull(m.ui.value.undoReset)
        kotlinx.coroutines.delay(400)
        assertNull(m.ui.value.undoReset, "the Undo bar goes by itself")
        m.undoReset()
        assertTrue(m.ui.value.eq.isFlat(), "too late to undo: nothing changes")
    }

    @Test
    fun `any other edit takes the Undo away, and reset on a flat sound does nothing`() {
        val m = model()
        m.resetToFlat()
        assertNull(m.ui.value.undoReset, "already flat: nothing to undo")
        bent(m)
        m.resetToFlat()
        assertNotNull(m.ui.value.undoReset)
        m.setGraphicGain(0, 3.0)
        assertNull(m.ui.value.undoReset, "undoing now would throw that edit away")
        bent(m)
        m.resetToFlat()
        m.dismissUndo()
        assertNull(m.ui.value.undoReset)
        assertTrue(m.ui.value.eq.isFlat())
    }

    @Test
    fun `switching the equaliser on or off does not take the Undo away, and undo keeps the switch where it is now`() = runBlocking {
        val m = model()
        bent(m)
        val before = m.ui.value.eq
        m.resetToFlat()
        m.setEnabled(true)
        assertNotNull(m.ui.value.undoReset, "the switch is not an edit of the curve")
        m.undoReset()
        assertEquals(before.copy(enabled = true), m.ui.value.eq)
    }

    // ---- download and install of the filtering program

    @Test
    fun `the install buttons reach the backend's installer, and its state shows on the page`() {
        val installer = FakeEqInstaller()
        val be = FakeEqBackend(EqStatuses.apoNotInstalled(canInstall = true), installer = installer)
        val m = model(be = be)
        val action = (m.ui.value.status as EqBackendStatus.NeedsSetup).action
        assertEquals(EqSetupKind.INSTALL, action.kind)
        assertEquals(EqStatuses.APO_URL, action.url, "its website stays one press away")
        assertEquals(0, installer.starts, "nothing started by itself")
        m.startInstall()
        assertEquals(1, installer.starts)
        m.cancelInstall()
        assertEquals(1, installer.cancels)
        installer.set(EqInstallState.Downloading("1.4.2", 5_000_000, 11_980_366))
        runBlocking { kotlinx.coroutines.delay(100) }
        assertEquals(EqInstallState.Downloading("1.4.2", 5_000_000, 11_980_366), m.ui.value.install)
        m.dismissInstall()
        assertEquals(1, installer.cancels)
        // A backend with no installer: the buttons do nothing and the state stays Idle.
        val none = model(be = FakeEqBackend())
        none.startInstall()
        assertEquals(EqInstallState.Idle, none.ui.value.install)
    }

    private fun waitUntil(timeoutMs: Long = 3_000, condition: () -> Boolean) = runBlocking {
        val end = kotlin.time.TimeSource.Monotonic.markNow()
        while (!condition()) {
            check(end.elapsedNow().inWholeMilliseconds < timeoutMs) { "timed out waiting" }
            kotlinx.coroutines.delay(10)
        }
    }

    @Test
    fun `an install pressed in Ruru switches the equaliser on by itself once the program is ready, with no second Allow`() {
        val installer = FakeEqInstaller()
        val be = FakeEqBackend(initial = EqStatuses.apoNotInstalled(canInstall = true), installer = installer)
        val m = model(be = be)
        assertFalse(m.ui.value.eq.enabled)
        m.startInstall()
        installer.set(EqInstallState.InstallerOpen("1.4.2"))
        // Equalizer APO appears (Ruru's re-check finds it): ready, and the install that Ruru started has ended.
        be.setStatus(EqBackendStatus.Ready)
        waitUntil { m.ui.value.eq.enabled && be.applied.lastOrNull()?.enabled == true }
        waitUntil { m.ui.value.status == EqBackendStatus.On } // reaches the screen just after the sound is applied
        assertTrue(be.performed.isEmpty(), "no Allow button was pressed")
    }

    @Test
    fun `a program that was already there is not switched on by itself`() {
        val installer = FakeEqInstaller()
        val be = FakeEqBackend(initial = EqBackendStatus.NeedsSetup(EqSetupAction(EqSetupKind.ALLOW, Words("eq_apo_consent", "x"), Words("eq_apo_allow"))), installer = installer)
        val m = model(be = be)
        be.setStatus(EqBackendStatus.Ready)
        runBlocking { kotlinx.coroutines.delay(150) }
        assertFalse(m.ui.value.eq.enabled)
        assertTrue(be.applied.isEmpty())
    }

    @Test
    fun `the install is not switched on while its installer is still open`() {
        val installer = FakeEqInstaller()
        val be = FakeEqBackend(initial = EqStatuses.apoNotInstalled(canInstall = true), installer = installer)
        val m = model(be = be)
        m.startInstall() // no scope: the fake never gets as far as an open installer
        be.setStatus(EqBackendStatus.Ready)
        runBlocking { kotlinx.coroutines.delay(150) }
        assertFalse(m.ui.value.eq.enabled, "the person has not finished the installer's own steps")
    }
}
