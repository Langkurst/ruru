package io.github.langkurst.ruru.app.eq

import io.github.langkurst.ruru.app.settings.SettingsStore
import io.github.langkurst.ruru.dsp.ApoConfigWriter
import io.github.langkurst.ruru.dsp.ProEqState
import io.github.langkurst.ruru.link.Words
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardOpenOption

/** Where Equalizer APO keeps its configuration. */
fun interface ApoLocator {
    /** The folder holding APO's `config.txt`, or null when APO is not installed. */
    fun configDir(): File?
}

/**
 * Reads APO's `ConfigPath` from HKLM\SOFTWARE\EqualizerAPO with `reg query` (reading needs no admin
 * rights and no extra library). RURU_APO_CONFIG_DIR names a folder to use instead, for trying Ruru against
 * a scratch folder without APO.
 */
object RegistryApoLocator : ApoLocator {
    override fun configDir(): File? {
        System.getenv("RURU_APO_CONFIG_DIR")?.takeIf { it.isNotBlank() }?.let { return File(it) }
        if (!System.getProperty("os.name").orEmpty().startsWith("Windows")) return null
        for (view in listOf(null, "/reg:32")) {
            val text = runReg(view) ?: continue
            parseConfigPath(text)?.let { return it }
        }
        return null
    }

    /** The folder named by a `reg query ... /v ConfigPath` answer, or null. */
    fun parseConfigPath(output: String): File? = parseConfigPathText(output)?.let { File(it) }

    internal fun parseConfigPathText(output: String): String? {
        for (line in output.lineSequence()) {
            val at = line.indexOf("REG_SZ")
            if (at < 0 || !line.trimStart().startsWith("ConfigPath")) continue
            return line.substring(at + "REG_SZ".length).trim().trimEnd('\\', '/').takeIf { it.isNotEmpty() }
        }
        return null
    }

    private fun runReg(view: String?): String? = runCatching {
        val command = buildList {
            add("reg"); add("query"); add("HKLM\\SOFTWARE\\EqualizerAPO"); add("/v"); add("ConfigPath")
            if (view != null) add(view)
        }
        // reg.exe writes in the console's (OEM) code page; ChildProcess reads on its own thread, so the timeout holds.
        val out = ChildProcess.run(command, timeoutMs = 4_000) ?: return@runCatching null
        if (out.exitCode == 0) out.text else null
    }.getOrNull()
}

/**
 * Pro EQ on Windows through Equalizer APO (https://equalizerapo.com), which filters the sound of an output
 * device system-wide. Ruru downloads and installs APO only when the person presses the button for it (see [ApoInstaller]). With the person's consent (asked on the first
 * switch-on) it writes `ruru.txt` in APO's config folder and adds one `Include: ruru.txt` line to `config.txt`;
 * switching off takes that line out and removes `ruru.txt`. APO has no limiter, so the file carries the headroom preamp.
 * APO's two stock sample lines (`Preamp: -6 dB`, `Include: example.txt`) are made comments when Ruru's curve is first
 * switched on, so they do not stack on it, and they stay comments when it is off, so off is the plain sound (see
 * [ApoConfigFile.withSampleOff]).
 *
 * Which output APO filters is chosen in APO's own Device Selector, not here, and Ruru never writes the registry to do it.
 * Ruru only reads which output the headphones are ([outputs]), says when APO is not on it, and opens the Device Selector
 * ([selector], with Windows' administrator prompt) so the person can tick it. Nothing is written until the
 * person agrees (pressing "Download and install" in Ruru counts as agreeing), and a folder Ruru cannot write to becomes a
 * plain [EqBackendStatus.NeedsSetup] saying how to fix it.
 */
class ApoEqBackend(
    private val settings: SettingsStore,
    private val scope: CoroutineScope,
    private val locator: ApoLocator = RegistryApoLocator,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    /** Downloads and installs APO when the person asks; null where Ruru only opens APO's website. */
    override val installer: EqInstaller? = null,
    /** The playback outputs Windows lists, read-only; null from it means "can't tell" and no routing card is shown. */
    private val outputs: OutputSource = RegistryOutputs,
    /** Starts APO's DeviceSelector.exe with the administrator prompt. */
    private val selector: InstallerLauncher = RunAsLauncher(),
    /** How long to wait after the Device Selector closes (it restarts the audio service) before looking again. */
    private val settleMs: Long = 1_500,
) : EqBackend {
    private val current = MutableStateFlow<EqBackendStatus>(EqBackendStatus.Unavailable(Words("eq_apo_checking")))
    override val status: StateFlow<EqBackendStatus> = current

    override val hasLimiter: Boolean = false
    override val setupNote: Words = Words("eq_apo_note")

    private val lock = Mutex()
    @Volatile private var wanted: ProEqState? = null
    @Volatile private var headphone: String? = null

    /** The outputs as last read (never read while a write waits: see [loadOutputs]). */
    @Volatile private var cached: List<RenderOutput>? = null

    /** Whether APO's sample lines were dealt with since Ruru's curve was switched on: they are commented once, at that moment. */
    @Volatile private var sampleHandled = false
    private val selectorOpen = AtomicBoolean(false)
    @Volatile private var selectorIssue: SelectorIssue? = null

    private enum class SelectorIssue { DECLINED, MISSING }

    override fun setHeadphone(name: String?) {
        if (name == headphone) return
        headphone = name
        refresh()
    }

    override suspend fun apply(state: ProEqState) {
        wanted = state
        withContext(io) { lock.withLock { if (state.enabled) switchOn(state) else switchOff() } }
    }

    override suspend fun off() {
        wanted = null
        withContext(io) { lock.withLock { switchOff() } }
    }

    override fun perform(action: EqSetupAction) {
        when (action.kind) {
            EqSetupKind.ALLOW -> {
                settings.putBoolean(CONSENT_KEY, true)
                scope.launch(io) { wanted?.let { apply(it) } ?: detect() }
            }
            EqSetupKind.CHECK_AGAIN -> refresh()
            EqSetupKind.OPEN_SELECTOR -> scope.launch(io) { openSelector() }
            EqSetupKind.OPEN_WEBSITE, EqSetupKind.INSTALL -> Unit
        }
    }

    override fun refresh() {
        scope.launch(io) { detect() }
    }

    /**
     * Look at APO and set the status. Runs `reg`, so not on the screen's thread. While the person has the
     * equaliser switched on this goes through [switchOn], so a re-check keeps the consent card up until they
     * answer it (rather than reporting "Off" and hiding it), and finishes switching on once APO can be written.
     */
    suspend fun detect() = withContext(io) {
        // The registry is read here, before the lock: a write (a slider move) never waits for it.
        loadOutputs()
        lock.withLock {
            val asked = wanted
            if (asked != null && asked.enabled) {
                switchOn(asked)
                return@withLock
            }
            current.value = when (val p = probe()) {
                is Probe.Bad -> p.status
                is Probe.Ok -> routed(if (ApoConfigFile.hasInclude(p.config.readBytes())) EqBackendStatus.On else EqBackendStatus.Ready)
            }
        }
    }

    /** Reads the outputs (off the lock) and tells the install steps which one is the headphones'. */
    private fun loadOutputs() {
        val list = outputs.outputs()
        cached = list
        installer?.setOutputName(ApoRouting.target(list, headphone)?.label)
    }

    /**
     * [base] (Ready or On) unless Equalizer APO is installed but not set on the headphones' output, which becomes a card with
     * one button that opens the Device Selector. When the outputs can't be read, or the headphones can't be found while APO is
     * on another output, nothing is claimed and [base] stands. Uses the outputs read last; it never reads the registry itself.
     */
    private fun routed(base: EqBackendStatus): EqBackendStatus = when (val r = ApoRouting.decide(cached, headphone)) {
        is ApoRoutingResult.NotRouted -> when (selectorIssue) {
            SelectorIssue.MISSING -> EqBackendStatus.NeedsSetup(
                if (installer != null) EqSetupAction(EqSetupKind.INSTALL, Words("eq_apo_no_selector"), Words("eq_apo_install"), EqStatuses.APO_URL)
                else EqSetupAction(EqSetupKind.OPEN_WEBSITE, Words("eq_apo_no_selector"), Words("eq_apo_get"), EqStatuses.APO_URL),
            )
            SelectorIssue.DECLINED -> EqBackendStatus.NeedsSetup(
                EqSetupAction(EqSetupKind.OPEN_SELECTOR, Words("eq_apo_selector_declined"), Words("eq_apo_open_selector"), running = base == EqBackendStatus.On),
            )
            null -> EqBackendStatus.NeedsSetup(
                EqSetupAction(
                    EqSetupKind.OPEN_SELECTOR,
                    if (r.name != null) Words("eq_apo_not_routed", r.name) else Words("eq_apo_not_routed_generic"),
                    Words("eq_apo_open_selector"),
                    running = base == EqBackendStatus.On,
                ),
            )
        }
        else -> {
            if (r == ApoRoutingResult.Routed) selectorIssue = null
            base
        }
    }

    /** Opens APO's Device Selector (the person approves Windows' prompt), waits for it to close, and looks again. One at a time. */
    private suspend fun openSelector() {
        if (!selectorOpen.compareAndSet(false, true)) return
        try {
            selectorIssue = null
            val exe = locator.configDir()?.parentFile?.let { File(it, "DeviceSelector.exe") }?.takeIf { it.isFile }
            if (exe == null) {
                selectorIssue = SelectorIssue.MISSING
            } else {
                when (val outcome = selector.launch(exe.toPath())) {
                    is LaunchOutcome.Started -> {
                        outcome.waitForExit()
                        delay(settleMs)
                    }
                    LaunchOutcome.Declined -> selectorIssue = SelectorIssue.DECLINED
                    is LaunchOutcome.Error -> selectorIssue = SelectorIssue.MISSING
                }
            }
        } finally {
            selectorOpen.set(false)
        }
        detect()
    }

    private suspend fun switchOn(state: ProEqState) {
        val p = probe()
        if (p !is Probe.Ok) {
            current.value = (p as Probe.Bad).status
            return
        }
        if (!consented()) {
            current.value = EqBackendStatus.NeedsSetup(
                EqSetupAction(EqSetupKind.ALLOW, Words("eq_apo_consent", p.dir.path), Words("eq_apo_allow")),
            )
            return
        }
        current.value = try {
            // A write that has begun is finished even if the page moves on, so the two files are never left half done.
            withContext(NonCancellable) {
                write(File(p.dir, ApoConfigWriter.FILE_NAME), ApoConfigWriter.write(state).toByteArray(Charsets.UTF_8))
                val before = p.config.readBytes()
                val withInclude = ApoConfigFile.withInclude(before)
                // APO's sample lines are commented once, when the curve is switched on; a line the person turns back on stays on.
                val after = if (sampleHandled) withInclude else ApoConfigFile.withSampleOff(withInclude)
                if (!after.contentEquals(before)) write(p.config, after)
                sampleHandled = true
            }
            routed(EqBackendStatus.On)
        } catch (e: IOException) {
            cantWrite(p.dir)
        }
    }

    private suspend fun switchOff() {
        val p = probe()
        if (p !is Probe.Ok) {
            current.value = (p as Probe.Bad).status
            return
        }
        current.value = try {
            withContext(NonCancellable) {
                val before = p.config.readBytes()
                // The sample lines stay comments: putting APO's demo back made "off" sound like 6 dB down with a bass
                // boost, so off and on sounded alike. The person can still turn them back on by hand.
                val after = ApoConfigFile.withoutInclude(before)
                if (!after.contentEquals(before)) write(p.config, after)
                Files.deleteIfExists(File(p.dir, ApoConfigWriter.FILE_NAME).toPath())
                sampleHandled = false
            }
            routed(EqBackendStatus.Ready)
        } catch (e: IOException) {
            cantWrite(p.dir)
        }
    }

    /** Consent is the person's own "Allow", or pressing Download and install in Ruru (then it is remembered like an Allow). */
    private fun consented(): Boolean {
        if (settings.getBoolean(CONSENT_KEY, false)) return true
        if (installer?.startedHere != true) return false
        settings.putBoolean(CONSENT_KEY, true)
        return true
    }

    private sealed interface Probe {
        class Ok(val dir: File, val config: File) : Probe
        class Bad(val status: EqBackendStatus) : Probe
    }

    private fun probe(): Probe {
        val dir = locator.configDir()?.takeIf { it.isDirectory } ?: return Probe.Bad(EqStatuses.apoNotInstalled(canInstall = installer != null))
        // APO is there now, so the download card has nothing left to say and the page moves on to the consent step.
        installer?.finished()
        val config = File(dir, "config.txt")
        if (!config.isFile) {
            return Probe.Bad(
                EqBackendStatus.NeedsSetup(EqSetupAction(EqSetupKind.CHECK_AGAIN, Words("eq_apo_no_config", dir.path), Words("eq_check_again"))),
            )
        }
        val bytes = runCatching { config.readBytes() }.getOrNull() ?: return Probe.Bad(cantWrite(dir))
        if (ApoConfigFile.isUtf16(bytes)) return Probe.Bad(EqBackendStatus.Unavailable(Words("eq_apo_unreadable")))
        if (!Files.isWritable(dir.toPath()) || !Files.isWritable(config.toPath())) return Probe.Bad(cantWrite(dir))
        return Probe.Ok(dir, config)
    }

    private fun cantWrite(dir: File): EqBackendStatus = EqBackendStatus.NeedsSetup(
        EqSetupAction(EqSetupKind.CHECK_AGAIN, Words("eq_apo_cant_write", dir.path), Words("eq_check_again")),
    )

    /** Overwrite in place: the file keeps its permissions, and APO reads a whole small file. */
    private fun write(file: File, bytes: ByteArray) {
        Files.write(file.toPath(), bytes, StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)
    }

    companion object {
        /** Versioned: the wording now also covers APO's two sample lines, so an earlier "Allow" does not count. */
        const val CONSENT_KEY = "eq.apo.consent.v2"
    }
}
