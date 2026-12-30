package io.github.langkurst.ruru.app

import io.github.langkurst.ruru.core.ButtonAction
import io.github.langkurst.ruru.core.ConnectionState
import io.github.langkurst.ruru.core.ConnectionStatus
import io.github.langkurst.ruru.core.HeadphoneCommandException
import io.github.langkurst.ruru.core.HeadphoneEq
import io.github.langkurst.ruru.core.HeadphoneState
import io.github.langkurst.ruru.core.NoiseSettings
import io.github.langkurst.ruru.core.Playback
import io.github.langkurst.ruru.core.PlaybackState
import io.github.langkurst.ruru.core.ConcurrentMap
import io.github.langkurst.ruru.link.LogRing
import io.github.langkurst.ruru.core.Sidetone
import io.github.langkurst.ruru.core.TransportControl
import io.github.langkurst.ruru.link.ExplainedConnectException
import io.github.langkurst.ruru.link.HeadsetCandidate
import io.github.langkurst.ruru.link.HeadsetPlatform
import io.github.langkurst.ruru.link.LinkRoute
import io.github.langkurst.ruru.link.RfcommConnectException
import io.github.langkurst.ruru.link.UnresponsiveLinkException
import io.github.langkurst.ruru.link.Words
import io.github.langkurst.ruru.protocol.BmapException
import io.github.langkurst.ruru.session.QcUltra2Protocol
import io.github.langkurst.ruru.session.SinkSessionLog
import io.github.langkurst.ruru.session.StateCommands
import io.github.langkurst.ruru.vendors.AdvertVendor
import io.github.langkurst.ruru.vendors.DeviceFamily
import io.github.langkurst.ruru.vendors.HeadsetCommand
import io.github.langkurst.ruru.vendors.HeadsetSession
import io.github.langkurst.ruru.vendors.Vendor
import io.github.langkurst.ruru.vendors.VendorRegistry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.concurrent.Volatile
import kotlin.time.TimeSource

/** Where the app is with the headset. */
sealed interface Phase {
    data object Starting : Phase
    data object Unsupported : Phase
    /** No paired Bose headset is connected; [pairedName] is one that is paired but off or elsewhere. */
    /** [blocked] is the system's reason for showing Ruru nothing (a missing permission), in words for the user. */
    data class NoHeadset(val pairedName: String?, val blocked: Words? = null) : Phase
    data class Connecting(val name: String) : Phase
    data object Connected : Phase
    data class Failed(val name: String, val reason: Words) : Phase
}

data class AppState(
    val phase: Phase = Phase.Starting,
    val headset: HeadphoneState = HeadphoneState(),
    /** The last command's problem, in words for the user; null when there is none. */
    val message: Words? = null,
    val platformName: String = "",
    val demo: Boolean = false,
)

/**
 * Finds a connected headset Ruru can drive, keeps one session open to it, reconnects when it drops,
 * and runs the user's commands one at a time. Which maker's session drives it comes from
 * [DeviceFamily.resolve] and [VendorRegistry] (Bose: Earshot's QcUltra2Protocol in a BoseSession);
 * this class only owns the connection's lifetime and the app state. A headset whose maker has no
 * session yet, or none at all ([DeviceFamily.GENERIC]), is never opened.
 */
class HeadsetController(
    private val platform: HeadsetPlatform,
    private val scope: CoroutineScope,
    val demo: Boolean = false,
    /** The wait between two listening windows for a headset read from adverts alone (tests make it short). */
    private val advertPauseMs: Long = ADVERT_PAUSE_MS,
    /** Milliseconds on a steady clock; tests pass the virtual clock. Used to see how long no headset has been there. */
    private val nowMs: () -> Long = MonotonicMs,
    /** Milliseconds between two battery reads; null keeps the usual 1 or 5 minutes (tests make it short). */
    private val batteryPollMs: Long? = null,
) {
    private val headset = MutableStateFlow(HeadphoneState())
    private val phase = MutableStateFlow<Phase>(Phase.Starting)
    private val message = MutableStateFlow<Words?>(null)
    private val mutex = Mutex()
    private val poke = Channel<Unit>(Channel.CONFLATED)
    private val log = SinkSessionLog("Ruru/App")

    /** The open session commands go to; null between sessions. */
    @Volatile private var session: HeadsetSession? = null
    /** The latest session, kept after it ends (as 0.2 kept its protocol) so a late push is still read. */
    @Volatile private var pushTarget: HeadsetSession? = null
    private var loopJob: Job? = null
    /** One latest-wins sender per slider-driven setting ("volume", "noise", "equaliser", "vendor:<id>"). */
    private val senders = ConcurrentMap<String, LatestWinsSender<HeadsetCommand>>()
    private val writeCount = MutableStateFlow(0)
    /** How many slider writes are running or waiting; a slider keeps showing the dragged value until this is 0. */
    val writes: StateFlow<Int> = writeCount
    /** The battery read in progress, so a change from the person can cut ahead of it. */
    @Volatile private var pollAttempt: Job? = null

    /** False while the window is closed (Ruru sitting in the tray): an empty search then slows down, see [SearchSchedule]. */
    @Volatile private var windowVisible = true
    /** When the search first found no headset in this run of empty searches; null while one is connected or being tried. */
    private var noHeadsetSince: Long? = null

    private val commands = StateCommands<HeadsetSession, Any>(
        state = headset,
        mutex = mutex,
        requireConnection = { session?.takeIf { it.isOpen } ?: throw HeadphoneCommandException(NOT_CONNECTED) },
        log = log,
        onPush = { push, current -> pushTarget?.onPush(push, current) },
    )

    /** Owns the [state] sharing, so a replaced controller (demo mode switched) stops it with [dispose]. */
    private val stateJob = SupervisorJob(scope.coroutineContext[Job])

    val state: StateFlow<AppState> = combine(phase, headset, message) { p, h, m ->
        AppState(phase = p, headset = h, message = m, platformName = platform.name, demo = demo)
    }.stateIn(CoroutineScope(scope.coroutineContext + stateJob), SharingStarted.Eagerly, AppState(platformName = platform.name, demo = demo))

    fun start() {
        if (loopJob == null) loopJob = scope.launch { loop() }
    }

    fun stop() {
        loopJob?.cancel()
        loopJob = null
        session?.close()
    }

    /** Ends the sharing of [state] for good; call after [stop] when this controller is replaced. */
    fun dispose() {
        stateJob.cancel()
    }

    /**
     * Tell the controller whether the window is on screen. Showing it searches again at once, so the page
     * is current when it appears; hiding it lets an empty search slow down after a minute.
     */
    fun setWindowVisible(visible: Boolean) {
        windowVisible = visible
        if (visible) retryNow()
    }

    /** Look again now instead of waiting for the next try. */
    fun retryNow() {
        poke.trySend(Unit)
    }

    fun dismissMessage() {
        message.value = null
    }

    fun setMode(index: Int) = command("listening mode", HeadsetCommand.SetMode(index))
    fun setNoise(settings: NoiseSettings) = command("noise", HeadsetCommand.SetNoise(settings))
    fun setEq(eq: HeadphoneEq) = command("equaliser", HeadsetCommand.SetEq(eq))
    fun setSidetone(level: Sidetone) = command("self voice", HeadsetCommand.SetSidetone(level))
    fun setMultipoint(on: Boolean) = command("multipoint", HeadsetCommand.SetMultipoint(on))
    fun setAutoPlayPause(on: Boolean) = command("auto play/pause", HeadsetCommand.SetAutoPlayPause(on))
    fun setAutoAnswer(on: Boolean) = command("auto-answer", HeadsetCommand.SetAutoAnswer(on))
    fun setAutoOff(minutes: Int) = command("auto-off", HeadsetCommand.SetAutoOff(minutes))
    fun setShortcut(action: ButtonAction) = command("shortcut button", HeadsetCommand.SetShortcut(action))
    fun saveMode(index: Int, name: String, settings: NoiseSettings) =
        command("save mode", HeadsetCommand.SaveMode(index, name, settings))
    fun removeMode(index: Int) = command("remove mode", HeadsetCommand.RemoveMode(index))
    fun setVoicePrompts(on: Boolean) = command("voice prompts", HeadsetCommand.SetVoicePrompts(on))

    /** Star or unstar one mode: the whole favourites set is sent, as the headphones take it. */
    fun setFavorite(index: Int, favorite: Boolean) {
        val now = headset.value.modes.filter { it.isFavorite }.map { it.index }.toSet()
        val next = if (favorite) now + index else now - index
        if (next != now) command("favourite modes", HeadsetCommand.SetFavorites(next))
    }

    /** Set the whole favourites set at once (the hardware check restores the exact original set with this). */
    fun setFavorites(indices: Set<Int>) = command("favourite modes", HeadsetCommand.SetFavorites(indices))

    /** Touch controls on the headphones, for the ones that report them. */
    fun setTouchControls(on: Boolean) = command("touch controls", HeadsetCommand.SetTouchControls(on))

    /**
     * Move the sound to another device the headphones are connected to (by the address the headphones
     * listed it with). This is the only change the Devices page makes: there is no command here
     * (or anywhere in Ruru) that unpairs or clears a device, and the write guard refuses those frames.
     */
    fun switchDevice(address: String) = command("switch device", HeadsetCommand.SwitchDevice(address))

    /**
     * Play, pause, stop: the state on screen changes at once (unless [optimistic] is false, as the hardware check
     * wants the headphones' own answer) and the command is sent without waiting;
     * if the headphones refuse it or the link is down the old state comes back, and the headphones'
     * own report ([5.4] push) always has the last word. Next and previous have no state to show.
     */
    fun transport(control: TransportControl, optimistic: Boolean = true) {
        val shown = if (!optimistic) null else when (control) {
            TransportControl.PLAY -> PlaybackState.PLAYING
            TransportControl.PAUSE -> PlaybackState.PAUSED
            TransportControl.STOP -> PlaybackState.STOPPED
            TransportControl.NEXT, TransportControl.PREVIOUS -> null
        }
        var before: Playback? = null
        if (shown != null) headset.update { h -> before = h.playback; h.copy(playback = Playback(shown, h.playback?.trackPosition)) }
        cutAheadOfBatteryRead()
        scope.launch {
            val taken = runCommand("playback", HeadsetCommand.Transport(control))
            if (!taken && shown != null) {
                // Put the old state back unless the headphones have said something newer since.
                headset.update { h -> if (h.playback?.state == shown) h.copy(playback = before) else h }
            }
        }
    }

    /**
     * Set the headphones' volume. Dragging sends many values: the first goes out at once and later ones
     * are held in one slot, so at most one write is in flight and the last value always arrives.
     */
    fun setVolume(level: Int) = latest("volume", "volume", HeadsetCommand.SetVolume(level))

    /** The noise level slider: like [setVolume]; a switch uses [setNoise] with [live] false. */
    fun setNoise(settings: NoiseSettings, live: Boolean) =
        if (live) latest("noise", "noise", HeadsetCommand.SetNoise(settings)) else setNoise(settings)

    /** The headphones' own equaliser sliders: like [setVolume]; a reset button uses [setEq] with [live] false. */
    fun setEq(eq: HeadphoneEq, live: Boolean) =
        if (live) latest("equaliser", "equaliser", HeadsetCommand.SetEq(eq)) else setEq(eq)

    /**
     * Change one of the maker's own settings ([io.github.langkurst.ruru.core.HeadphoneState.vendorControls]):
     * a switch (0 or 1), the index of a choice, or a level. A [debounce]d change (a slider, a held arrow
     * key) goes through that setting's latest-wins sender, see [setVolume]; the name is kept from the
     * time a pause was what it waited for.
     */
    fun setVendorControl(id: String, value: Int, debounce: Boolean = false) {
        val command = HeadsetCommand.SetVendorControl(id, value)
        if (debounce) latest("vendor:$id", "setting", command) else command("setting", command)
    }

    /** Hand [command] to the latest-wins sender called [key], made on first use. */
    private fun latest(key: String, name: String, command: HeadsetCommand) {
        val sender = senders[key] ?: LatestWinsSender<HeadsetCommand>(
            scope = scope,
            onBusyChange = { busy -> writeCount.update { it + if (busy) 1 else -1 } },
        ) { runCommand(name, it) }.also { senders[key] = it }
        cutAheadOfBatteryRead()
        sender.submit(command)
    }

    /**
     * Runs one command for the night schedule and says whether the headphones took it. A refusal is
     * left to the caller (the schedule tries again and keeps its own note), not shown as the red bar.
     */
    suspend fun send(command: HeadsetCommand): Boolean = try {
        commands.run("night schedule") { s, state -> s.run(command, state) }
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: HeadphoneCommandException) {
        log.w("${command::class.simpleName} was not taken: ${e.message}")
        false
    }

    /**
     * The Lab's read-only scan on the open session: one line per read, GETs only (every session sends
     * them through its own write guard). Held under the command lock, so it never overlaps a change.
     * Throws [HeadphoneCommandException] when nothing is connected or the session can't be scanned.
     */
    suspend fun scanLab(): List<String> {
        val s = session?.takeIf { it.isOpen } ?: throw HeadphoneCommandException(NOT_CONNECTED)
        try {
            return mutex.withLock { s.scanLab() }
        } finally {
            // Pushes that arrived during the scan were parked behind the lock.
            commands.drainIfFree()
        }
    }

    private fun command(name: String, command: HeadsetCommand) {
        scope.launch { runCommand(name, command) }
    }

    /**
     * Runs one command and says whether the headphones took it; a refusal is shown as the message bar.
     * The time it waited for the link and the time the headphones took to answer go to the connection
     * report, so a slow change can be measured on real hardware instead of guessed at.
     */
    private suspend fun runCommand(name: String, command: HeadsetCommand): Boolean {
        val asked = TimeSource.Monotonic.markNow()
        var sentAt = asked
        try {
            commands.run(name) { s, state ->
                sentAt = TimeSource.Monotonic.markNow()
                s.run(command, state)
            }
            message.value = null
            if (name in TIMED) LogRing.add('I', "App", "$name: waited ${(sentAt - asked).inWholeMilliseconds} ms for the link, answered in ${sentAt.elapsedNow().inWholeMilliseconds} ms")
            return true
        } catch (e: CancellationException) {
            throw e
        } catch (e: HeadphoneCommandException) {
            message.value = if (name == "playback") transportMessage(e) else plainMessage(e.message)
            if (name in TIMED) LogRing.add('W', "App", "$name: refused after ${asked.elapsedNow().inWholeMilliseconds} ms (${e.message})")
            return false
        }
    }

    /** A change from the person must not sit behind a battery read that is waiting on a slow answer. */
    private fun cutAheadOfBatteryRead() {
        pollAttempt?.cancel()
    }

    private suspend fun loop() {
        var failures = 0
        while (scope.isActive) {
            if (!platform.supported) {
                phase.value = Phase.Unsupported
                return
            }
            val listed = try {
                platform.headsets()
            } catch (e: CancellationException) {
                if (!currentCoroutineContext().isActive) throw e
                log.w("listing headsets failed", e)
                emptyList()
            } catch (e: Throwable) {
                // An Error too (UnsatisfiedLinkError, NoClassDefFoundError: a security program blocking the
                // Bluetooth library): say so on screen and keep trying, never leave the app on Starting.
                // (A VirtualMachineError cannot be named in common code; retrying with a back-off is harmless.)
                log.w("listing headsets failed", e)
                null
            }
            if (listed == null) {
                failures++
                noHeadsetSince = null
                phase.value = Phase.Failed(platform.name, LISTING_FAILED)
                waitOrRetry(backoff(failures))
                continue
            }
            val seen = listed
            // A connected headset Ruru can drive comes first; one it can't is still reported.
            val target = seen.firstOrNull { it.connected && drivable(it) } ?: seen.firstOrNull { it.connected }
            if (target == null) {
                phase.value = Phase.NoHeadset(seen.firstOrNull()?.name, platform.blocked)
                failures = 0
                val since = noHeadsetSince ?: nowMs().also { noHeadsetSince = it }
                waitOrRetry(SearchSchedule.delayMs(nowMs() - since, windowVisible))
                continue
            }
            noHeadsetSince = null
            phase.value = Phase.Connecting(target.name)
            val attempt = advertVendor(target)?.let { advertSession(target, it) } ?: session(target)
            if (attempt.problem == null) {
                failures = 0
                waitOrRetry(AFTER_DROP_MS)
            } else {
                failures++
                phase.value = Phase.Failed(target.name, attempt.problem)
                if (attempt.waitForRetry) awaitRetry()
                else waitOrRetry(backoff(failures))
            }
        }
    }

    private fun backoff(failures: Int) = minOf(MAX_BACKOFF_MS, FIRST_BACKOFF_MS shl (failures - 1).coerceAtMost(4))

    private suspend fun waitOrRetry(ms: Long) {
        withTimeoutOrNull(ms) { poke.receive() }
    }

    /** The platform says trying again cannot help until the person asks: wait for Try again. */
    private suspend fun awaitRetry() {
        // A tap made before the failure is already queued and must not count as the answer.
        poke.tryReceive()
        poke.receive()
    }

    /** One session. [Attempt.problem] is null once it was connected and has ended. */
    private data class Attempt(val problem: Words?, val waitForRetry: Boolean = false)

    /** The maker's vendor and the route to open, or null when Ruru must not open [candidate] at all. */
    private fun plan(candidate: HeadsetCandidate): Pair<Vendor, LinkRoute>? {
        val family = DeviceFamily.resolve(override = null, learned = null, name = candidate.name, uuids = candidate.uuids)
        val vendor = VendorRegistry.forFamily(family)?.takeIf { it.sessionReady } ?: return null
        val route = vendor.route(candidate, platform.routes)?.takeIf { it.kind in platform.routes } ?: return null
        return vendor to route
    }

    /** The maker of [candidate] when its headsets are only listened to (AirPods, Beats): nothing is opened for them. */
    private fun advertVendor(candidate: HeadsetCandidate): AdvertVendor? =
        VendorRegistry.forFamily(DeviceFamily.resolve(override = null, learned = null, name = candidate.name, uuids = candidate.uuids)) as? AdvertVendor

    private fun drivable(candidate: HeadsetCandidate) = plan(candidate) != null || advertVendor(candidate) != null

    /**
     * A headset read from adverts alone: no link is opened and nothing is sent, [platform] only
     * listens. The battery is folded into the state after each listening window; there is no session,
     * so every command answers "not connected". Ends (null problem) when the headset is no longer
     * connected. A system that cannot hear the adverts gets the vendor's "not possible here" words.
     */
    private suspend fun advertSession(target: HeadsetCandidate, vendor: AdvertVendor): Attempt {
        if (!platform.listensForAdverts) {
            log.i("${target.name}: ${platform.name} cannot hear its adverts; not opened")
            return Attempt(Words(vendor.notPossibleKey))
        }
        val reader = vendor.reader(target.name)
        pushTarget = null
        commands.reset()
        session = null
        headset.value = HeadphoneState(connection = ConnectionState(status = ConnectionStatus.CONNECTING, deviceName = target.name))
        try {
            var first = true
            while (scope.isActive) {
                val heard = try {
                    platform.adverts()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    log.w("listening for adverts failed", e)
                    emptyList()
                }
                headset.update { reader.fold(heard, it).copy(connection = ConnectionState(status = ConnectionStatus.CONNECTED, deviceName = target.name)) }
                if (first) {
                    first = false
                    message.value = null
                    phase.value = Phase.Connected
                }
                delay(advertPauseMs)
                val stillThere = try {
                    platform.headsets().any { it.connected && it.name == target.name }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    true
                }
                if (!stillThere) return Attempt(null)
            }
            return Attempt(null)
        } finally {
            headset.update { it.copy(connection = ConnectionState(status = ConnectionStatus.DISCONNECTED, deviceName = target.name)) }
        }
    }

    /** One session. Null problem once it was connected and has ended; otherwise why it never connected. */
    private suspend fun session(target: HeadsetCandidate): Attempt {
        // GENERIC, a maker whose session is still a stub, or no route this system can open:
        // nothing is opened and no byte is sent. Looked at again after the usual back-off.
        val (vendor, route) = plan(target) ?: run {
            log.i("${target.name}: no session for these headphones on ${platform.name}; not opened")
            return Attempt(Words("message_unsupported"))
        }
        val transport = try {
            platform.open(target, route)
        } catch (e: CancellationException) {
            if (!currentCoroutineContext().isActive) throw e
            log.w("open failed for ${target.name}", e)
            return Attempt(openProblem(target.name, e))
        } catch (e: Exception) {
            log.w("open failed for ${target.name}", e)
            return Attempt(openProblem(target.name, e), waitForRetry = e is ExplainedConnectException && !e.retry)
        } catch (e: Throwable) {
            // A blocked or missing native library: an Error, not an Exception. Show the usual "could not open" words and retry.
            log.w("open failed for ${target.name}", e)
            return Attempt(genericOpenProblem(target.name))
        }
        val conn = try {
            vendor.session(transport, scope, target)
        } catch (e: CancellationException) {
            transport.close()
            throw e
        } catch (e: Throwable) {
            // A stub's NotImplementedError included: close what was opened, keep the loop alive.
            transport.close()
            log.w("no session for ${target.name}", e)
            return Attempt(Words("message_unsupported"))
        }
        pushTarget = conn
        commands.reset()
        session = conn
        headset.value = HeadphoneState(connection = ConnectionState(status = ConnectionStatus.CONNECTING, deviceName = target.name))
        val pushes = scope.launch { conn.pushes.collect { commands.push(it) } }
        var connected = false
        try {
            if (platform.checksIdentity) {
                val address = conn.readIdentityAddress()
                val words = platform.confirm(target, address)
                if (words != null) return Attempt(words)
            }
            commands.run("connect", showBusy = false) { c, s -> c.start(s) }
            connected = true
            headset.update { it.copy(connection = ConnectionState(status = ConnectionStatus.CONNECTED, deviceName = target.name)) }
            message.value = null
            phase.value = Phase.Connected
            val poll = scope.launch {
                while (isActive) {
                    delay(batteryPollMs ?: if (headset.value.livePushEnabled) LIVE_POLL_MS else POLL_MS)
                    // Its own job, so a change from the person can cancel this read alone (see cutAheadOfBatteryRead).
                    val attempt = launch {
                        try {
                            commands.run("battery", showBusy = false) { c, s -> c.pollBattery(s) }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: HeadphoneCommandException) {
                            // A dead link closes itself; the session then ends below.
                        }
                    }
                    pollAttempt = attempt
                    attempt.join()
                }
            }
            // finally: stop() cancels the session here, and the poll must not outlive it.
            try { conn.awaitClosed() } finally { poll.cancel() }
            return Attempt(null)
        } catch (e: CancellationException) {
            if (!currentCoroutineContext().isActive) throw e
            log.w("session with ${target.name} ended", e)
            return sessionEnded(target.name, e, connected)
        } catch (e: Exception) {
            log.w("session with ${target.name} ended", e)
            return sessionEnded(target.name, e, connected)
        } catch (e: Throwable) {
            log.w("session with ${target.name} ended", e)
            return if (connected) Attempt(null) else Attempt(Words("problem_stopped_answering", target.name))
        } finally {
            session = null
            pushes.cancel()
            conn.close()
            headset.update { it.copy(connection = ConnectionState(status = ConnectionStatus.DISCONNECTED, deviceName = target.name)) }
        }
    }

    private fun openProblem(name: String, e: Exception): Words = when {
        e is ExplainedConnectException -> e.words
        e is RfcommConnectException && e.looksBusy -> busy(name)
        else -> genericOpenProblem(name)
    }

    private fun genericOpenProblem(name: String) = Words(if (isPhone()) "problem_open_phone" else "problem_open_computer", name)

    /** A session that ended: nothing to show once it had connected, else why it never did. */
    private fun sessionEnded(name: String, e: Exception, connected: Boolean): Attempt {
        if (connected) return Attempt(null)
        // A maker's own refusal (an older Sony protocol, a Soundcore model Ruru doesn't know) is a sentence for the person,
        // and trying again cannot change it: wait for Try again instead of backing off and reopening.
        val explained = explained(e)
        return Attempt(sessionProblem(name, e), waitForRetry = explained != null && !explained.retry)
    }

    /** The session's start runs inside the command runner, which wraps what it doesn't know in a [HeadphoneCommandException]. */
    private fun explained(e: Throwable): ExplainedConnectException? = e as? ExplainedConnectException ?: e.cause as? ExplainedConnectException

    private fun sessionProblem(name: String, e: Exception): Words =
        explained(e)?.words
            ?: if (e is UnresponsiveLinkException || e.cause is UnresponsiveLinkException || e is HeadphoneCommandException) busy(name)
            else Words("problem_stopped_answering", name)

    // There is no Bose app for computers, but other tools for these headphones exist.
    private fun busy(name: String) = Words(if (isPhone()) "problem_busy_phone" else "problem_busy_computer", name)

    private fun isPhone() = platform.name == "Android" || platform.name == "iPhone"

    companion object {
        /**
         * The words shown when a change fails. The shared code's messages are written for the log
         * and the tests ("[31.6]: Invalid length"); people see what happened and what to do.
         */
        fun plainMessage(raw: String?): Words {
            val text = raw?.trim().orEmpty()
            return when {
                text.isEmpty() -> NOT_ACCEPTED
                text.contains("no reply", ignoreCase = true) -> Words("message_no_answer")
                text in DISCONNECTED || text.endsWith("is not connected") -> Words("message_disconnected")
                text.startsWith("Slot ") && " is empty" in text -> Words("message_mode_empty")
                text.startsWith("Only custom slots") -> Words("message_custom_only")
                " is a built-in mode and cannot be changed" in text -> Words("message_built_in_mode", text.substringBefore(" is a built-in mode"))
                text.startsWith("[") || text.startsWith("Unexpected reply") || text == "Command failed" -> NOT_ACCEPTED
                // The shared code's own sentences for a change the headphones can't take; the rest is shown as it came.
                text == HeadphoneCommandException.FIRMWARE_UNSUPPORTED_MESSAGE -> Words("message_firmware_unsupported")
                text == QcUltra2Protocol.MODES_UNAVAILABLE_MESSAGE -> Words("message_modes_unavailable")
                text == QcUltra2Protocol.MODES_READ_ONLY_MESSAGE -> Words("message_modes_read_only")
                text == QcUltra2Protocol.NOISE_READ_ONLY_MESSAGE -> Words("message_noise_read_only")
                text == QcUltra2Protocol.NOISE_PER_MODE_MESSAGE -> Words("message_noise_per_mode")
                text == QcUltra2Protocol.NO_FAVORITES_MESSAGE -> Words("message_no_favorites")
                text == QcUltra2Protocol.SWITCH_NEEDS_PLAYBACK_MESSAGE -> Words("message_switch_needs_playback")
                text == QcUltra2Protocol.UNSUPPORTED_MESSAGE -> Words("message_unsupported")
                else -> supportNoteKey(text)?.let { Words(it) } ?: Words("message_verbatim", text)
            }
        }

        /**
         * Play, pause, next and previous: when the headphones themselves answer with an error (most often because
         * nothing is playing for them to control) the person is told that, not to open an issue. A firmware that
         * cannot do it at all, a lost link and a missing answer keep their own words from [plainMessage].
         */
        fun transportMessage(e: HeadphoneCommandException): Words {
            val refusal = e.cause as? BmapException
            return if (refusal != null && !refusal.operatorNotSupported) Words("message_nothing_playing") else plainMessage(e.message)
        }

        private val NOT_ACCEPTED = Words("message_not_accepted")
        private val DISCONNECTED = setOf(
            "Connection to the headphones was lost", "The headphones stopped answering",
            "Headphones not connected", "The headphones are not connected",
        )

        const val NOT_CONNECTED = "The headphones are not connected"
        /** Shown (in English, as the verbatim words are) when the system's Bluetooth library cannot be used at all. */
        private val LISTING_FAILED = Words(
            "message_verbatim",
            "Wubwob could not use Bluetooth on this computer. A security program may be blocking it. Wubwob will keep trying.",
        )
        private val monotonicOrigin = TimeSource.Monotonic.markNow()
        private val MonotonicMs: () -> Long = { monotonicOrigin.elapsedNow().inWholeMilliseconds }
        private const val AFTER_DROP_MS = 1_500L
        private const val FIRST_BACKOFF_MS = 2_000L
        private const val MAX_BACKOFF_MS = 30_000L
        /** The changes whose round trip is written to the connection report. */
        private val TIMED = setOf("volume", "playback", "noise", "equaliser", "setting")
        private const val POLL_MS = 60_000L
        private const val LIVE_POLL_MS = 300_000L
        private const val ADVERT_PAUSE_MS = 20_000L
    }
}

/**
 * How long to wait between two searches when no headset is connected. Every 4 seconds while the window
 * is on screen or for the first minute; after that, with the window hidden in the tray, every 15 seconds
 * (on Windows each search opens every HID device, which a tray app should not do four times a minute).
 */
object SearchSchedule {
    const val ACTIVE_MS = 4_000L
    const val IDLE_MS = 15_000L
    const val QUIET_AFTER_MS = 60_000L

    fun delayMs(emptyForMs: Long, windowVisible: Boolean): Long =
        if (windowVisible || emptyForMs < QUIET_AFTER_MS) ACTIVE_MS else IDLE_MS
}
