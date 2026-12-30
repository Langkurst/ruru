package io.github.langkurst.ruru.app.eq

import io.github.langkurst.ruru.app.settings.MemorySettingsStore
import io.github.langkurst.ruru.dsp.ProEqState
import io.github.langkurst.ruru.link.Words
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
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
        // Wait for the backend's background work to stop before the folder goes: a job still writing into a deleted folder throws on another thread, and that
        // uncaught exception is reported against whichever test happens to be running then (it showed up in NightRunnerTest).
        runBlocking { scope.coroutineContext[kotlinx.coroutines.Job]?.cancelAndJoin() }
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
    fun `switching on turns APO's two sample lines into comments, and switching off leaves them off so off is the plain sound`() = runBlocking {
        settings.putBoolean(ApoEqBackend.CONSENT_KEY, true)
        val b = backend()
        b.apply(on)
        assertEquals(
            "Include: ruru.txt\r\n# Preamp: -6 dB (turned off by Ruru)\r\n# Include: example.txt (turned off by Ruru)\r\nGraphicEQ: 25 0; 40 0; 16000 0\r\n",
            String(config.readBytes()),
        )
        // Putting the sample back on switch-off made "off" sound like APO's demo (6 dB down and a bass boost), so
        // Ruru's off and on sounded alike. Off takes out only Ruru's own line.
        val sampleOff = "# Preamp: -6 dB (turned off by Ruru)\r\n# Include: example.txt (turned off by Ruru)\r\nGraphicEQ: 25 0; 40 0; 16000 0\r\n"
        b.off()
        assertEquals(sampleOff, String(config.readBytes()))
        // On, off, on again is stable: the second switch-on gives the same file as the first.
        b.apply(on)
        val firstOn = config.readBytes()
        b.off()
        b.apply(on)
        assertContentEquals(firstOn, config.readBytes())
        b.off()
        assertEquals(sampleOff, String(config.readBytes()))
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
        b.detect() // the outputs are read here, never inside apply
        b.apply(on)
        val action = (b.status.value as EqBackendStatus.NeedsSetup).action
        assertEquals(EqSetupKind.OPEN_SELECTOR, action.kind)
        assertTrue(action.running, "Wubwob's line is in place; only the output is missing")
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

    // ---- the review's fixes

    private class CountingOutputs(var list: List<RenderOutput>?, val delayMs: Long = 0) : OutputSource {
        val reads = java.util.concurrent.atomic.AtomicInteger()
        override fun outputs(): List<RenderOutput>? {
            reads.incrementAndGet()
            if (delayMs > 0) Thread.sleep(delayMs)
            return list
        }
    }

    @Test
    fun `applying a curve never reads the registry and never waits for it`() = runBlocking {
        settings.putBoolean(ApoEqBackend.CONSENT_KEY, true)
        val outputs = CountingOutputs(listOf(output("Headphones", "Test Cans", apo = true)))
        val b = backend(outputs)
        b.setHeadphone("Test Cans")
        waitFor { outputs.reads.get() >= 1 }
        b.detect()
        val before = outputs.reads.get()
        b.apply(on)
        b.apply(on.withGraphicGain(3, 2.0))
        b.off()
        b.apply(on)
        assertEquals(before, outputs.reads.get(), "apply and off use the outputs read last")
        // A slow read (the registry under load) does not hold up a write either.
        val slow = CountingOutputs(listOf(output("Headphones", "Test Cans", apo = true)), delayMs = 1_500)
        val b2 = backend(slow)
        b2.setHeadphone("Test Cans") // starts a 1.5 s read in the background
        val t0 = System.nanoTime()
        b2.apply(on)
        val ms = (System.nanoTime() - t0) / 1_000_000
        assertTrue(ms < 1_000, "apply took $ms ms while a read was running")
    }

    @Test
    fun `a second press of Open Device Selector while one is open starts nothing`() = runBlocking {
        File(root, "DeviceSelector.exe").writeText("not a program")
        val outputs = Outputs(listOf(output("Headphones", "Test Cans", apo = false)))
        val launches = java.util.concurrent.atomic.AtomicInteger()
        val release = java.util.concurrent.CountDownLatch(1)
        val selector = InstallerLauncher {
            launches.incrementAndGet()
            LaunchOutcome.Started { release.await(5, java.util.concurrent.TimeUnit.SECONDS) }
        }
        val b = backend(outputs, selector = selector)
        b.setHeadphone("Test Cans")
        b.detect()
        val action = (b.status.value as EqBackendStatus.NeedsSetup).action
        b.perform(action)
        waitFor { launches.get() == 1 }
        b.perform(action)
        b.perform(action)
        Thread.sleep(300)
        assertEquals(1, launches.get(), "one Device Selector at a time")
        release.countDown()
    }

    @Test
    fun `saying No to the administrator prompt shows a message that says so`() = runBlocking {
        File(root, "DeviceSelector.exe").writeText("not a program")
        val b = backend(Outputs(listOf(output("Headphones", "Test Cans", apo = false))), selector = { LaunchOutcome.Declined })
        b.setHeadphone("Test Cans")
        b.detect()
        b.perform((b.status.value as EqBackendStatus.NeedsSetup).action)
        waitFor { (b.status.value as? EqBackendStatus.NeedsSetup)?.action?.message == Words("eq_apo_selector_declined") }
        assertEquals(EqSetupKind.OPEN_SELECTOR, (b.status.value as EqBackendStatus.NeedsSetup).action.kind)
    }

    @Test
    fun `a missing DeviceSelector exe says so and offers to install APO again`() = runBlocking {
        val b = backend(Outputs(listOf(output("Headphones", "Test Cans", apo = false))))
        b.setHeadphone("Test Cans")
        b.detect()
        b.perform((b.status.value as EqBackendStatus.NeedsSetup).action)
        waitFor { (b.status.value as? EqBackendStatus.NeedsSetup)?.action?.message == Words("eq_apo_no_selector") }
        assertEquals(EqSetupKind.OPEN_WEBSITE, (b.status.value as EqBackendStatus.NeedsSetup).action.kind)
        val withInstaller = backend(Outputs(listOf(output("Headphones", "Test Cans", apo = false))), installer = FakeEqInstaller())
        withInstaller.setHeadphone("Test Cans")
        withInstaller.detect()
        withInstaller.perform((withInstaller.status.value as EqBackendStatus.NeedsSetup).action)
        waitFor { (withInstaller.status.value as? EqBackendStatus.NeedsSetup)?.action?.message == Words("eq_apo_no_selector") }
        assertEquals(EqSetupKind.INSTALL, (withInstaller.status.value as EqBackendStatus.NeedsSetup).action.kind)
    }

    @Test
    fun `a sample line the person turns back on by hand is not commented again by the next change`() = runBlocking {
        settings.putBoolean(ApoEqBackend.CONSENT_KEY, true)
        val b = backend()
        b.apply(on)
        val handEdited = String(config.readBytes()).replace("# Preamp: -6 dB (turned off by Ruru)", "Preamp: -6 dB")
        config.writeBytes(handEdited.toByteArray())
        b.apply(on.withGraphicGain(3, 2.0))
        b.apply(on)
        assertTrue(String(config.readBytes()).lines().any { it == "Preamp: -6 dB" }, "the line the person turned on stays on")
    }

    private fun waitFor(timeoutMs: Long = 5_000, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (!condition()) {
            check(System.currentTimeMillis() < end) { "timed out waiting" }
            Thread.sleep(10)
        }
    }
}
