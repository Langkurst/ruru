package io.github.langkurst.ruru.app.eq

import io.github.langkurst.ruru.app.settings.MemorySettingsStore
import io.github.langkurst.ruru.dsp.ProEqState
import io.github.langkurst.ruru.link.Words
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The backend's new steps against a temporary folder standing in for APO's: the sample lines, which output APO is on,
 * the button that opens the Device Selector, and no second Allow after Ruru's own install. No registry is read, no
 * program is started and nothing outside the temporary folder is touched.
 */
class ApoEqBackendRoutingTest {
    private lateinit var root: File
    private lateinit var dir: File
    private lateinit var scope: CoroutineScope
    private val settings = MemorySettingsStore()

    private val stock = "Preamp: -6 dB\r\nInclude: example.txt\r\nGraphicEQ: 25 0; 40 0; 16000 0\r\n".toByteArray()
    private val on = ProEqState(enabled = true).withGraphicGain(2, 4.0)

    @BeforeTest
    fun setUp() {
        root = Files.createTempDirectory("ruru-apo-root").toFile()
        dir = File(root, "config").also { it.mkdirs() }
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        File(dir, "config.txt").writeBytes(stock)
    }

    @AfterTest
    fun tearDown() {
        scope.cancel()
        root.deleteRecursively()
    }

    private val config get() = File(dir, "config.txt")

    private class Outputs(var list: List<RenderOutput>?) : OutputSource {
        override fun outputs() = list
    }

    private fun output(name: String, iface: String, apo: Boolean) = RenderOutput("{$name$iface}", true, name, iface, apo)

    private fun backend(outputs: OutputSource = OutputSource { null }, installer: EqInstaller? = null, selector: InstallerLauncher = InstallerLauncher { LaunchOutcome.Declined }) =
        ApoEqBackend(settings, scope, locator = { dir }, installer = installer, outputs = outputs, selector = selector, settleMs = 0)

    // ---- the sample lines

    @Test
    fun `switching on turns APO's two sample lines into comments, and switching off puts the file back byte for byte`() = runBlocking {
        settings.putBoolean(ApoEqBackend.CONSENT_KEY, true)
        val b = backend()
        b.apply(on)
        assertEquals(
            "Include: ruru.txt\r\n# Preamp: -6 dB (turned off by Ruru)\r\n# Include: example.txt (turned off by Ruru)\r\nGraphicEQ: 25 0; 40 0; 16000 0\r\n",
            String(config.readBytes()),
        )
        b.off()
        assertContentEquals(stock, config.readBytes())
        // On, off, on again is stable: the second switch-on gives the same file as the first.
        b.apply(on)
        val firstOn = config.readBytes()
        b.off()
        b.apply(on)
        assertContentEquals(firstOn, config.readBytes())
        b.off()
        assertContentEquals(stock, config.readBytes())
    }

    @Test
    fun `a config txt whose sample lines were edited keeps them as they are`() = runBlocking {
        val edited = "Preamp: -3 dB\r\nInclude: mine.txt\r\nGraphicEQ: 25 0\r\n".toByteArray()
        config.writeBytes(edited)
        settings.putBoolean(ApoEqBackend.CONSENT_KEY, true)
        val b = backend()
        b.apply(on)
        assertContentEquals("Include: ruru.txt\r\n".toByteArray() + edited, config.readBytes())
        b.off()
        assertContentEquals(edited, config.readBytes())
    }

    // ---- which output APO is on

    @Test
    fun `APO installed but not on the headphones' output shows one card with the Open Device Selector button, and it goes by itself once the output is ticked`() = runBlocking {
        val outputs = Outputs(listOf(output("Speakers", "Test Speakers", apo = true), output("Headphones", "Test Cans", apo = false)))
        val b = backend(outputs)
        b.setHeadphone("Test Cans")
        b.detect()
        val action = (b.status.value as EqBackendStatus.NeedsSetup).action
        assertEquals(EqSetupKind.OPEN_SELECTOR, action.kind)
        assertEquals(Words("eq_apo_not_routed", "Headphones (Test Cans)"), action.message)
        assertEquals(Words("eq_apo_open_selector"), action.button)
        assertFalse(action.running, "the equaliser is off")
        outputs.list = listOf(output("Speakers", "Test Speakers", apo = false), output("Headphones", "Test Cans", apo = true))
        b.detect()
        assertEquals(EqBackendStatus.Ready, b.status.value)
    }

    @Test
    fun `with the equaliser on but the output not ticked the card says it is not routed yet`() = runBlocking {
        settings.putBoolean(ApoEqBackend.CONSENT_KEY, true)
        val b = backend(Outputs(listOf(output("Headphones", "Test Cans", apo = false))))
        b.setHeadphone("Test Cans")
        b.apply(on)
        val action = (b.status.value as EqBackendStatus.NeedsSetup).action
        assertEquals(EqSetupKind.OPEN_SELECTOR, action.kind)
        assertTrue(action.running, "Ruru's line is in place; only the output is missing")
        assertTrue(b.status.value.switchable)
        assertTrue(ApoConfigFile.hasInclude(config.readBytes()))
    }

    @Test
    fun `when the outputs cannot be read nothing is claimed`() = runBlocking {
        val b = backend(Outputs(null))
        b.setHeadphone("Test Cans")
        b.detect()
        assertEquals(EqBackendStatus.Ready, b.status.value)
    }

    @Test
    fun `the button opens DeviceSelector from APO's folder, then looks again`() = runBlocking {
        File(root, "DeviceSelector.exe").writeText("not a program")
        val outputs = Outputs(listOf(output("Headphones", "Test Cans", apo = false)))
        val launched = mutableListOf<Path>()
        val selector = InstallerLauncher { file ->
            launched.add(file)
            // The person ticks the output in the Device Selector, which then closes.
            outputs.list = listOf(output("Headphones", "Test Cans", apo = true))
            LaunchOutcome.Started {}
        }
        val b = backend(outputs, selector = selector)
        b.setHeadphone("Test Cans")
        b.detect()
        val action = (b.status.value as EqBackendStatus.NeedsSetup).action
        assertEquals(EqSetupKind.OPEN_SELECTOR, action.kind)
        b.perform(action)
        waitFor { b.status.value == EqBackendStatus.Ready }
        assertEquals(listOf(File(root, "DeviceSelector.exe").toPath()), launched)
    }

    /** An installer that only records the output name it is told. */
    private class RecordingInstaller : EqInstaller {
        val names = mutableListOf<String?>()
        override val state: StateFlow<EqInstallState> = MutableStateFlow(EqInstallState.Idle)
        override fun start() {}
        override fun cancel() {}
        override fun dismiss() {}
        override fun finished() {}
        override fun setOutputName(name: String?) {
            names += name
        }
    }

    @Test
    fun `the install steps are told which output is the headphones'`() = runBlocking {
        val installer = RecordingInstaller()
        val b = backend(Outputs(listOf(output("Headphones", "Test Cans", apo = false))), installer = installer)
        b.setHeadphone("Test Cans")
        waitFor { installer.names.lastOrNull() == "Headphones (Test Cans)" }
    }

    // ---- no second Allow after Ruru's own install

    @Test
    fun `an install started from Ruru is the consent, so switching on needs no Allow`() = runBlocking {
        val installer = FakeEqInstaller()
        installer.start()
        installer.set(EqInstallState.InstallerOpen("1.4.2"))
        val b = backend(installer = installer)
        b.apply(on)
        assertEquals(EqBackendStatus.On, b.status.value)
        assertTrue(ApoConfigFile.hasInclude(config.readBytes()))
        assertTrue(settings.getBoolean(ApoEqBackend.CONSENT_KEY, false), "remembered like an Allow")
    }

    @Test
    fun `without Ruru's own install the Allow card still comes first, and an Allow given for the old wording does not count`() = runBlocking {
        settings.putBoolean("eq.apo.consent", true)
        val b = backend(installer = FakeEqInstaller())
        b.apply(on)
        assertEquals(EqSetupKind.ALLOW, (b.status.value as EqBackendStatus.NeedsSetup).action.kind)
        assertContentEquals(stock, config.readBytes())
    }

    private fun waitFor(timeoutMs: Long = 5_000, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (!condition()) {
            check(System.currentTimeMillis() < end) { "timed out waiting" }
            Thread.sleep(10)
        }
    }
}
