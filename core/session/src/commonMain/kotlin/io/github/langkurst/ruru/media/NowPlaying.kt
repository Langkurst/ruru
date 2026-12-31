package io.github.langkurst.ruru.media

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.time.TimeSource

/** What the playing app says it is doing. */
enum class PlayStatus { PLAYING, PAUSED, STOPPED }

/** What a button on the Now Playing card asks the playing app to do. */
enum class MediaAction { PLAY, PAUSE, NEXT, PREVIOUS }

/**
 * One clock for everything that is stamped or measured here (monotonic, so a changed system clock never
 * moves a progress bar). Milliseconds since the first call in this run.
 */
object NowPlayingClock {
    private val origin = TimeSource.Monotonic.markNow()
    fun nowMs(): Long = origin.elapsedNow().inWholeMilliseconds
}

/**
 * The track the playing app on this device reports. [art] is already scaled to a small picture (PNG or
 * JPEG bytes, at most 256 pixels on a side) by the source, or null; [artKey] changes when the picture does.
 * [positionMs] was true at [stampedAtMs] (on [NowPlayingClock]); [NowPlayingMath] carries it forward at [rate].
 */
class NowPlayingInfo(
    val title: String,
    val artist: String = "",
    val album: String = "",
    val art: ByteArray? = null,
    val artKey: String? = null,
    val status: PlayStatus = PlayStatus.PLAYING,
    val positionMs: Long? = null,
    val durationMs: Long? = null,
    val rate: Float = 1f,
    val stampedAtMs: Long = NowPlayingClock.nowMs(),
    /** The app's own name or id ("Spotify.exe", "org.mpris.MediaPlayer2.vlc"), for a line under the title; may be blank. */
    val app: String = "",
    val canPlayPause: Boolean = true,
    val canNext: Boolean = true,
    val canPrevious: Boolean = true,
    /** True when the app takes a new position ([NowPlayingSource.seek]); the bar can then be dragged. Off unless the source says so. */
    val canSeek: Boolean = false,
    /** The kind of music in the app's own words ("Drum & Bass"), when it says; Ruru picks a dance by it. Many apps leave it out. */
    val genre: String = "",
) {
    /** Same for the same song, whatever else changes (the position, play or pause, the picture arriving late). */
    val trackKey: String get() = "$app|$title|$artist|$album"

    val playing: Boolean get() = status == PlayStatus.PLAYING

    fun copy(
        status: PlayStatus = this.status,
        positionMs: Long? = this.positionMs,
        stampedAtMs: Long = this.stampedAtMs,
        art: ByteArray? = this.art,
        artKey: String? = this.artKey,
    ) = NowPlayingInfo(title, artist, album, art, artKey, status, positionMs, durationMs, rate, stampedAtMs, app, canPlayPause, canNext, canPrevious, canSeek, genre)

    /** True when the card would look the same: the same words, picture, state and buttons (the position is not looked at). */
    fun sameCard(other: NowPlayingInfo?): Boolean = other != null &&
        title == other.title && artist == other.artist && album == other.album && artKey == other.artKey &&
        status == other.status && durationMs == other.durationMs && rate == other.rate && app == other.app &&
        canPlayPause == other.canPlayPause && canNext == other.canNext && canPrevious == other.canPrevious && canSeek == other.canSeek && genre == other.genre
}

/** Whether a source can show anything on this system, for the line the card shows when it cannot. */
enum class NowPlayingAvailability {
    /** Listening; the card shows when something plays. */
    Ready,

    /** The system wants the person's permission first (Android: notification access). */
    NeedsAccess,

    /** The system gives apps no way to read other apps' playback (iPhone, Mac). */
    NotPossible,
}

/**
 * Where "what is playing on this device" comes from: the Windows media session list, MPRIS on Linux,
 * Android's active media sessions. One per system; [NowPlayingHub] holds the one this run uses.
 */
interface NowPlayingSource {
    /** The track now playing or paused on this device, or null when there is none. */
    val info: StateFlow<NowPlayingInfo?>

    val availability: StateFlow<NowPlayingAvailability>

    /** Starts listening for changes (once; a second call does nothing). The source never polls. */
    fun start()

    /** Stops listening and lets go of the picture. The source may be started again. */
    fun stop()

    /**
     * Sends [action] to the app that is playing. True when it was sent; false when there is no app to send it
     * to or it does not offer that button, and the caller uses the headphones' own buttons instead.
     */
    fun control(action: MediaAction): Boolean

    /**
     * Moves the playing app to [positionMs]. True when it was sent; false when there is no app, the app cannot seek
     * ([NowPlayingInfo.canSeek]), or the source has no way to. Shows the new position at once; the app's own state confirms.
     */
    fun seek(positionMs: Long): Boolean = false

    /** Opens the system's page where the person can allow what [NowPlayingAvailability.NeedsAccess] waits for. */
    fun requestAccess() {}
}

/** The one source this run uses, set by each app at start-up; the screens read it. Null where there is none. */
object NowPlayingHub {
    var source: NowPlayingSource? = null

    /** What demo mode shows instead of [source]; left null, the screens use a made-up song. The snapshots set it to get a cover. */
    var demoSource: NowPlayingSource? = null
}

/** A source with nothing behind it: the demo, the snapshots and the tests drive it with [show]. */
class FakeNowPlaying(
    initial: NowPlayingInfo? = null,
    availability: NowPlayingAvailability = NowPlayingAvailability.Ready,
) : NowPlayingSource {
    private val infoFlow = MutableStateFlow(initial)
    private val availabilityFlow = MutableStateFlow(availability)
    override val info: StateFlow<NowPlayingInfo?> = infoFlow.asStateFlow()
    override val availability: StateFlow<NowPlayingAvailability> = availabilityFlow.asStateFlow()

    val actions = ArrayList<MediaAction>()
    var started = 0
        private set
    var accessRequests = 0
        private set

    /** What [control] answers; false makes the card fall back to the headphones. */
    var accepts = true

    fun show(info: NowPlayingInfo?) {
        infoFlow.value = info
    }

    fun setAvailability(value: NowPlayingAvailability) {
        availabilityFlow.value = value
    }

    override fun start() {
        started++
    }

    override fun stop() = Unit

    override fun control(action: MediaAction): Boolean {
        if (!accepts) return false
        actions += action
        // Play and pause really move the song, so the demo and the tests see the card change.
        val now = infoFlow.value
        if (now != null && (action == MediaAction.PLAY || action == MediaAction.PAUSE)) {
            val at = NowPlayingClock.nowMs()
            infoFlow.value = now.copy(
                status = if (action == MediaAction.PLAY) PlayStatus.PLAYING else PlayStatus.PAUSED,
                positionMs = NowPlayingMath.positionAt(now, at),
                stampedAtMs = at,
            )
        }
        return true
    }

    /** The positions [seek] was asked for, in order. */
    val seeks = ArrayList<Long>()

    override fun seek(positionMs: Long): Boolean {
        val now = infoFlow.value ?: return false
        if (!accepts || !now.canSeek) return false
        seeks += positionMs
        val end = now.durationMs
        infoFlow.value = now.copy(positionMs = if (end != null && end > 0L) positionMs.coerceIn(0L, end) else positionMs.coerceAtLeast(0L), stampedAtMs = NowPlayingClock.nowMs())
        return true
    }

    override fun requestAccess() {
        accessRequests++
    }
}

/** The pure sums behind the card: where the song has got to now, and how to write times. */
object NowPlayingMath {
    /** The position now: the last known one, plus the time since at the playback rate while playing; kept inside the song. Null when the app gave none. */
    fun positionAt(info: NowPlayingInfo, nowMs: Long): Long? {
        val known = info.positionMs ?: return null
        val moved = if (info.playing) ((nowMs - info.stampedAtMs).coerceAtLeast(0L) * info.rate.toDouble()).toLong() else 0L
        val at = (known + moved).coerceAtLeast(0L)
        val end = info.durationMs
        return if (end != null && end > 0L) at.coerceAtMost(end) else at
    }

    /** 0 to 1 along the song, or null when the length or the position is not known. */
    fun progressAt(info: NowPlayingInfo, nowMs: Long): Float? {
        val end = info.durationMs?.takeIf { it > 0L } ?: return null
        val at = positionAt(info, nowMs) ?: return null
        return (at.toDouble() / end.toDouble()).toFloat().coerceIn(0f, 1f)
    }

    /** How long is left, or null when the length or the position is not known. */
    fun remainingAt(info: NowPlayingInfo, nowMs: Long): Long? {
        val end = info.durationMs?.takeIf { it > 0L } ?: return null
        val at = positionAt(info, nowMs) ?: return null
        return (end - at).coerceAtLeast(0L)
    }

    /** "3:07", or "1:02:03" from an hour; a negative time is "0:00". Whole seconds, rounded down, as players show them. */
    fun format(ms: Long): String {
        val total = (ms.coerceAtLeast(0L)) / 1000L
        val h = total / 3600L
        val m = (total % 3600L) / 60L
        val s = total % 60L
        val ss = if (s < 10) "0$s" else "$s"
        return if (h > 0) "$h:${if (m < 10) "0$m" else "$m"}:$ss" else "$m:$ss"
    }

    /** The remaining time as a player writes it: "-3:07". */
    fun formatRemaining(ms: Long): String = "-" + format(ms)

}
