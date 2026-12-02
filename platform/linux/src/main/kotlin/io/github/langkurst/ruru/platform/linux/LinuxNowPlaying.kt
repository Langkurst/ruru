package io.github.langkurst.ruru.platform.linux

import io.github.langkurst.ruru.link.LogRing
import io.github.langkurst.ruru.media.ArtScaler
import io.github.langkurst.ruru.media.MediaAction
import io.github.langkurst.ruru.media.NowPlayingAvailability
import io.github.langkurst.ruru.media.NowPlayingClock
import io.github.langkurst.ruru.media.NowPlayingInfo
import io.github.langkurst.ruru.media.NowPlayingSource
import io.github.langkurst.ruru.media.PlayStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/** What happened on the session bus that the card cares about. */
internal sealed interface MprisEvent {
    /** A player appeared or went away. */
    data object PlayersChanged : MprisEvent

    /** A player's properties changed (status, track, rate, what it can do). */
    data class PlayerChanged(val bus: String) : MprisEvent

    /** A player jumped to a new position (a seek). */
    data class Seeked(val bus: String) : MprisEvent
}

/** The session bus as the card needs it; [DbusMpris] is the real one, the tests use a fake. */
internal interface MprisBus {
    /** The well-known names of the media players now on the bus. */
    fun players(): List<String>

    /** One player's Player properties as plain values, or null when it went away or does not answer. */
    fun read(bus: String): MprisState?

    fun send(bus: String, action: MediaAction)

    /** Calls the player's SetPosition for the track [trackId] (an object path) at [positionUs] microseconds. */
    fun setPosition(bus: String, trackId: String, positionUs: Long)

    /** Calls [onEvent] on bus signals until closed. Never polls. Throws when there is no session bus. */
    fun listen(onEvent: (MprisEvent) -> Unit): AutoCloseable
}

/**
 * What is playing on this Linux desktop, from MPRIS (the standard media player interface on the session bus:
 * Spotify, VLC, browsers, Rhythmbox, mpv with a plugin). It reads a player when the bus says it changed, and
 * carries the position forward from there; the buttons call the player's own Play, Pause, Next and Previous.
 */
class LinuxNowPlaying internal constructor(private val bus: MprisBus) : NowPlayingSource {
    private val infoFlow = MutableStateFlow<NowPlayingInfo?>(null)
    private val availabilityFlow = MutableStateFlow(NowPlayingAvailability.Ready)
    override val info: StateFlow<NowPlayingInfo?> = infoFlow.asStateFlow()
    override val availability: StateFlow<NowPlayingAvailability> = availabilityFlow.asStateFlow()

    private val lock = Any()
    private val states = LinkedHashMap<String, MprisState>()
    private var lastPlaying: String? = null
    private var lastTouched: String? = null
    private var listener: AutoCloseable? = null
    private var shownBus: String? = null

    // The cover of the player on show: read and scaled once per address.
    private var coverUrl: String? = null
    private var cover: ByteArray? = null

    override fun start() {
        synchronized(lock) {
            if (listener != null) return
            try {
                listener = bus.listen(::onEvent)
            } catch (e: Exception) {
                LogRing.add('W', TAG, "No session bus for Now Playing: ${e.message}".take(300))
                availabilityFlow.value = NowPlayingAvailability.NotPossible
                return
            }
        }
        refreshAll()
    }

    override fun stop() {
        val l = synchronized(lock) {
            val old = listener
            listener = null
            states.clear()
            shownBus = null
            coverUrl = null
            cover = null
            old
        }
        runCatching { l?.close() }
        infoFlow.value = null
    }

    override fun control(action: MediaAction): Boolean {
        val (target, now) = synchronized(lock) { shownBus to infoFlow.value }
        if (target == null || now == null) return false
        val allowed = when (action) {
            MediaAction.PLAY, MediaAction.PAUSE -> now.canPlayPause
            MediaAction.NEXT -> now.canNext
            MediaAction.PREVIOUS -> now.canPrevious
        }
        if (!allowed) return false
        return try {
            bus.send(target, action)
            if (action == MediaAction.PLAY || action == MediaAction.PAUSE) {
                // Shown at once; the player's own change signal confirms.
                val at = NowPlayingClock.nowMs()
                val pos = io.github.langkurst.ruru.media.NowPlayingMath.positionAt(now, at)
                infoFlow.value = now.copy(status = if (action == MediaAction.PLAY) PlayStatus.PLAYING else PlayStatus.PAUSED, positionMs = pos, stampedAtMs = at)
            }
            true
        } catch (e: Exception) {
            LogRing.add('W', TAG, "$action failed: ${e.message}".take(300))
            false
        }
    }

    override fun seek(positionMs: Long): Boolean {
        val (target, now, id) = synchronized(lock) {
            val b = shownBus
            @Suppress("UNCHECKED_CAST")
            val meta = b?.let { states[it]?.props?.get("Metadata") as? Map<String, Any?> }
            Triple(b, infoFlow.value, meta?.let(MprisMapping::trackId))
        }
        if (target == null || now == null || id == null || !now.canSeek) return false
        val to = positionMs.coerceIn(0L, now.durationMs ?: return false)
        return try {
            bus.setPosition(target, id, to * 1000L)
            // Shown at once; the player's own Seeked signal confirms.
            infoFlow.value = now.copy(positionMs = to, stampedAtMs = NowPlayingClock.nowMs())
            true
        } catch (e: Exception) {
            LogRing.add('W', TAG, "seek failed: ${e.message}".take(300))
            false
        }
    }

    internal fun onEvent(event: MprisEvent) {
        when (event) {
            MprisEvent.PlayersChanged -> refreshAll()
            is MprisEvent.PlayerChanged -> refresh(event.bus)
            is MprisEvent.Seeked -> refresh(event.bus)
        }
    }

    private fun refreshAll() {
        val names = try {
            bus.players()
        } catch (e: Exception) {
            LogRing.add('W', TAG, "Listing players failed: ${e.message}".take(300))
            emptyList()
        }
        synchronized(lock) {
            states.keys.retainAll(names.toSet())
            if (lastPlaying !in states) lastPlaying = null
            if (lastTouched !in states) lastTouched = null
        }
        for (n in names) read(n, touched = false)
        publish()
    }

    private fun refresh(name: String) {
        read(name, touched = true)
        publish()
    }

    private fun read(name: String, touched: Boolean) {
        val state = try {
            bus.read(name)
        } catch (e: Exception) {
            null
        }
        synchronized(lock) {
            if (state == null) {
                states.remove(name)
                return
            }
            val before = states[name]?.props?.get("PlaybackStatus")
            states[name] = state
            if (touched) lastTouched = name
            if (state.props["PlaybackStatus"] == "Playing" && before != "Playing") lastPlaying = name
        }
    }

    private fun publish() {
        val shown: MprisState? = synchronized(lock) {
            val chosen = MprisMapping.pick(states, lastPlaying, lastTouched)
            shownBus = chosen
            chosen?.let { states[it] }
        }
        if (shown == null) {
            infoFlow.value = null
            coverUrl = null
            cover = null
            return
        }
        val url = coverUrlOf(shown)
        val art = coverFor(url)
        infoFlow.value = MprisMapping.toInfo(shown, art, if (art != null) "${shown.bus}|$url" else null)
    }

    @Suppress("UNCHECKED_CAST")
    private fun coverUrlOf(state: MprisState): String? = ((state.props["Metadata"] as? Map<String, Any?>)?.get("mpris:artUrl") as? String)

    private fun coverFor(url: String?): ByteArray? {
        if (url == null) {
            coverUrl = null
            cover = null
            return null
        }
        if (url == coverUrl) return cover
        val file: File? = MprisMapping.artFile(url)
        val bytes = try {
            file?.takeIf { it.isFile && it.length() in 1..8L * 1024 * 1024 }?.readBytes()
        } catch (_: Exception) {
            null
        }
        coverUrl = url
        cover = bytes?.let { ArtScaler.scale(it) }
        return cover
    }

    companion object {
        const val TAG = "Linux-Media"

        /** The one the desktop app builds, by name (Main.kt); it talks to the real session bus. */
        @JvmStatic
        fun create(): LinuxNowPlaying = LinuxNowPlaying(DbusMpris())
    }
}
