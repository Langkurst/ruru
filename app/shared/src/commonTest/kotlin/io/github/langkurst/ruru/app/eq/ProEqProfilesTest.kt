package io.github.langkurst.ruru.app.eq

import io.github.langkurst.ruru.app.settings.MemorySettingsStore
import io.github.langkurst.ruru.dsp.EqProfile
import io.github.langkurst.ruru.dsp.EqProfileCurve
import io.github.langkurst.ruru.dsp.FilterType
import io.github.langkurst.ruru.dsp.ParametricBand
import io.github.langkurst.ruru.dsp.ProEqMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Saving, exporting and importing equaliser profiles through the model: what changes, what is shown, and what stays put when a profile is refused. */
class ProEqProfilesTest {
    private lateinit var scope: CoroutineScope

    @BeforeTest
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }

    @AfterTest
    fun tearDown() = scope.cancel()

    private class Files(var pick: PickedText? = null) : EqFiles {
        var savedName: String? = null
        var savedText: String? = null
        override suspend fun pickText(title: String): PickedText? = pick
        override suspend fun saveText(title: String, suggestedName: String, text: String): Boolean {
            savedName = suggestedName
            savedText = text
            return true
        }
    }

    private fun model(files: EqFiles? = null, toastMs: Long = 2_000) =
        ProEqModel(MemorySettingsStore(), scope, FakeEqBackend(), demoBackend = { FakeEqBackend() }, files = files, debounceMs = 0, saveMs = 0, appVersion = "9.9.9", toastMs = toastMs)

    private val bands = listOf(
        ParametricBand(80.0, 4.0, 0.7, FilterType.LOW_SHELF),
        ParametricBand(2500.0, -3.5, 2.0, FilterType.PEAK),
        ParametricBand(9000.0, 2.0, 0.7, FilterType.HIGH_SHELF),
    )

    private fun code(name: String = "Warm", maker: String? = "Sony", model: String? = "WH-1000XM5") =
        EqProfile(name, "0.3.0", maker, model, EqProfileCurve.Parametric(-4.5, bands)).toCode()

    @Test
    fun `importing a code plays the sound and keeps it as a saved profile with its headphones`() {
        val m = model()
        m.importProfile(code())
        val ui = m.ui.value
        assertEquals(ProEqMode.PARAMETRIC, ui.eq.mode)
        assertEquals(bands, ui.eq.bands)
        assertEquals(-4.5, ui.eq.preampDb)
        val saved = ui.presets.saved.single()
        assertEquals("Warm", saved.name)
        assertEquals("Sony WH-1000XM5", saved.madeOn)
        assertEquals(saved.id, ui.eq.activePresetId)
        assertNull(ui.notice)
    }

    @Test
    fun `the import starts an animation from the old sound, and a toast with the profile name`() {
        val m = model()
        m.setGraphicGain(0, 5.0)
        val before = m.ui.value.eq
        m.importProfile(code())
        val ui = m.ui.value
        val anim = assertNotNull(ui.importAnim)
        assertEquals(before, anim.from)
        val toast = assertNotNull(ui.toast)
        assertEquals("Warm", toast.name)
        assertEquals(anim.id, toast.id)
        m.animationDone(anim.id)
        assertNull(m.ui.value.importAnim)
        assertNotNull(m.ui.value.toast, "the toast outlives the animation")
    }

    @Test
    fun `the toast goes by itself`() = runBlocking {
        val m = model(toastMs = 60)
        m.importProfile(code(maker = null, model = null))
        assertNotNull(m.ui.value.toast)
        assertNull(m.ui.value.toast!!.madeOn)
        delay(250)
        assertNull(m.ui.value.toast)
        assertNull(m.ui.value.importAnim)
    }

    @Test
    fun `a newer import replaces the toast and the old timer does not remove the new one`() = runBlocking {
        val m = model(toastMs = 120)
        m.importProfile(code("One", null, null))
        delay(70)
        m.importProfile(code("Two", null, null))
        delay(90) // past the first timer, before the second
        assertEquals("Two", m.ui.value.toast?.name)
        delay(250)
        assertNull(m.ui.value.toast)
    }

    @Test
    fun `a profile from other headphones comes with a note, one from the same headphones does not`() {
        val m = model()
        m.setHeadphoneIdentity("Bose", "QuietComfort Ultra Headphones")
        m.importProfile(code(maker = "Sony", model = "WH-1000XM5"))
        assertEquals("Sony WH-1000XM5", m.ui.value.toast?.madeOn)
        m.importProfile(code(maker = "Bose", model = "QuietComfort Ultra Headphones"))
        assertNull(m.ui.value.toast?.madeOn)
        m.importProfile(code(maker = "bose", model = "quietcomfort ultra headphones"))
        assertNull(m.ui.value.toast?.madeOn, "capital letters do not make it a different pair")
    }

    @Test
    fun `a profile that is refused changes nothing`() {
        val m = model()
        m.setGraphicGain(3, 2.5)
        m.saveAs("Mine")
        val before = m.ui.value
        for (bad in listOf(
            "RURU-EQ2:" + code().removePrefix("RURU-EQ1:"),
            """{"format":"ruru-eq","version":1,"preamp":0,"bands":[{"type":"peak","freq":5,"gain":1,"q":1}]}""",
            "hello",
            code().dropLast(9),
        )) {
            m.importText(null, bad)
            val ui = m.ui.value
            assertEquals(before.eq, ui.eq, bad)
            assertEquals(before.presets, ui.presets, bad)
            assertNull(ui.toast)
            assertNull(ui.importAnim)
            assertNotNull(ui.notice)
        }
        assertEquals("eq_profile_newer", run { m.importText(null, "RURU-EQ2:AAAA"); m.ui.value.notice?.key })
    }

    @Test
    fun `a good import after a refused one clears the notice`() {
        val m = model()
        m.importProfile("nonsense")
        assertEquals("eq_profile_bad", m.ui.value.notice?.key)
        m.importProfile(code())
        assertNull(m.ui.value.notice)
    }

    @Test
    fun `an empty clipboard or one with no code says so and changes nothing`() {
        val m = model()
        m.importClipboard(null)
        assertEquals("eq_profile_clipboard_none", m.ui.value.notice?.key)
        m.dismissNotice()
        m.importClipboard("buy milk")
        assertEquals("eq_profile_clipboard_none", m.ui.value.notice?.key)
        assertTrue(m.ui.value.presets.saved.isEmpty())
    }

    @Test
    fun `text with no profile marks is read as an AutoEq file and still gets the toast`() {
        val m = model()
        m.importText("My Cans ParametricEQ.txt", "Preamp: -3.0 dB\nFilter 1: ON PK Fc 100 Hz Gain 4.0 dB Q 1.00\n")
        assertEquals("My Cans", m.ui.value.toast?.name)
        assertEquals(1, m.ui.value.presets.saved.size)
    }

    @Test
    fun `a code from one model is read by another to the very same sound`() {
        val a = model()
        a.setHeadphoneIdentity("Bose", "QuietComfort Ultra Headphones")
        a.setMode(ProEqMode.PARAMETRIC)
        a.setBand(0, bands[0]); a.setBand(1, bands[1]); a.setBand(2, bands[2])
        a.saveAs("Evening")
        val code = a.exportCode()
        val b = model()
        b.importClipboard(code)
        assertEquals(a.ui.value.eq.activeBands(), b.ui.value.eq.bands)
        assertEquals(a.ui.value.shownPreampDb, b.ui.value.eq.preampDb, 0.05)
        assertEquals("Evening", b.ui.value.presets.saved.single().name)
        assertEquals("Bose QuietComfort Ultra Headphones", b.ui.value.presets.saved.single().madeOn)
    }

    @Test
    fun `export names the profile, the version and the headphones, and never an address`() {
        val m = model()
        m.setHeadphoneIdentity("Bose", "QuietComfort Ultra Headphones")
        m.saveAs("Evening")
        val p = m.currentProfile()
        assertEquals("Evening", p.name)
        assertEquals("9.9.9", p.appVersion)
        assertEquals("Bose", p.maker)
        assertEquals("QuietComfort Ultra Headphones", p.model)
        assertTrue(m.exportCode().startsWith("RURU-EQ1:"))
    }

    @Test
    fun `a saved profile remembers the headphones it was made on`() {
        val m = model()
        m.setHeadphoneIdentity("Sony", "WH-1000XM5")
        m.saveAs("Mine")
        assertEquals("Sony WH-1000XM5", m.ui.value.presets.saved.single().madeOn)
    }

    @Test
    fun `export to a file writes a ruru-eq file named after the profile, and import from a file reads it`() = runBlocking {
        val files = Files()
        val m = model(files)
        m.saveAs("Late: night/mix")
        m.exportProfileToFile("Export")
        delay(200)
        assertEquals("Late_ night_mix.ruru-eq", files.savedName)
        val text = assertNotNull(files.savedText)
        assertTrue(text.trimStart().startsWith("{"))
        val n = model(Files(PickedText("whatever.ruru-eq", text)))
        n.importFromFile("Import")
        delay(200)
        assertEquals("Late: night/mix", n.ui.value.presets.saved.single().name)
        assertEquals(m.ui.value.eq.graphicGainsDb, n.ui.value.eq.graphicGainsDb)
    }

    @Test
    fun `a device profile can be played on the Pro EQ as three bands`() {
        val m = model()
        m.importProfile(EqProfile("Bass up", null, "Bose", "QC", EqProfileCurve.Device(5, 0, -2)).toCode())
        val eq = m.ui.value.eq
        assertEquals(3, eq.bands.size)
        assertEquals(5.0, eq.bands[0].gainDb)
        assertEquals(FilterType.LOW_SHELF, eq.bands[0].type)
    }
}
