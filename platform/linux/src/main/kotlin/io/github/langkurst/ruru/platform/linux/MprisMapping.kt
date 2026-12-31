package io.github.langkurst.ruru.platform.linux

import io.github.langkurst.ruru.media.NowPlayingInfo
import io.github.langkurst.ruru.media.PlayStatus
import java.io.File
import java.net.URI

/** What one MPRIS player said the last time it was read: its Player properties as plain values, and its position. */
internal class MprisState(
    val bus: String,
    val props: Map<String, Any?>,
    /** The Position property in microseconds, or null when the player does not give one. */
    val positionUs: Long?,
    /** On the now-playing clock, when the state was read. */
    val readAtMs: Long,
)

/**
 * The words of the MPRIS standard (org.mpris.MediaPlayer2.Player) turned into Ruru's card, and the choice of
 * which player to show. Pure, so the tests use recorded property maps, not a session bus.
 */
internal object MprisMapping {
    const val PREFIX = "org.mpris.MediaPlayer2."

    /** "Playing", "Paused" or "Stopped"; anything else is not understood. */
    fun status(text: String?): PlayStatus? = when (text) {
        "Playing" -> PlayStatus.PLAYING
        "Paused" -> PlayStatus.PAUSED
        "Stopped" -> PlayStatus.STOPPED
        else -> null
    }

    /** "org.mpris.MediaPlayer2.vlc.instance4521" is "vlc": the name people know the player by. */
    fun playerName(bus: String): String = bus.removePrefix(PREFIX).substringBefore(".instance")

    /** D-Bus numbers come as Int, Long, or the library's unsigned types (all Numbers); anything else is not a number. */
    fun number(v: Any?): Long? = (v as? Number)?.toLong()

    /** A string, or the first of a list of strings (a few players send the artist as plain text). */
    fun text(v: Any?): String = when (v) {
        is String -> v
        else -> strings(v).firstOrNull().orEmpty()
    }

    /** A list of strings: xesam:artist is one, with several names when there are several artists. */
    fun strings(v: Any?): List<String> = when (v) {
        is String -> listOf(v)
        is Iterable<*> -> v.filterIsInstance<String>()
        is Array<*> -> v.filterIsInstance<String>()
        else -> emptyList()
    }

    /** MPRIS's "no track" path: a player with nothing loaded names this, and SetPosition must not be sent for it. */
    const val NO_TRACK = "/org/mpris/MediaPlayer2/TrackList/NoTrack"

    /** The track's id as an object path (mpris:trackid), or null when the player gives none that can be sought on. SetPosition needs it. */
    fun trackId(meta: Map<String, Any?>): String? {
        val id = meta["mpris:trackid"]?.toString()?.trim().orEmpty()
        return id.takeIf { it.startsWith("/") && it != NO_TRACK }
    }

    /** The card for [state], or null when it holds no track (stopped with no title) or no status. [art] is the scaled cover. */
    fun toInfo(state: MprisState, art: ByteArray?, artKey: String?): NowPlayingInfo? {
        val p = state.props
        val status = status(p["PlaybackStatus"] as? String) ?: return null
        @Suppress("UNCHECKED_CAST")
        val meta = p["Metadata"] as? Map<String, Any?> ?: emptyMap()
        val title = text(meta["xesam:title"]).trim()
        val artists = strings(meta["xesam:artist"]).map { it.trim() }.filter { it.isNotEmpty() }
        if (title.isEmpty() && artists.isEmpty()) return null
        val lengthMs = number(meta["mpris:length"])?.takeIf { it > 0 }?.let { it / 1000 }
        val positionMs = state.positionUs?.takeIf { it >= 0 }?.let { it / 1000 }
        val rate = (p["Rate"] as? Number)?.toFloat()?.takeIf { it in 0.1f..8f } ?: 1f
        val name = playerName(state.bus)
        return NowPlayingInfo(
            title = title.ifEmpty { artists.first() },
            artist = if (title.isEmpty()) "" else artists.joinToString(", "),
            album = text(meta["xesam:album"]).trim(),
            genre = strings(meta["xesam:genre"]).joinToString(", ") { it.trim() }.take(120),
            art = art,
            artKey = artKey,
            status = status,
            positionMs = positionMs,
            durationMs = lengthMs,
            rate = rate,
            stampedAtMs = state.readAtMs,
            app = name,
            canPlayPause = (p["CanPlay"] as? Boolean ?: true) || (p["CanPause"] as? Boolean ?: true),
            canNext = p["CanGoNext"] as? Boolean ?: true,
            canPrevious = p["CanGoPrevious"] as? Boolean ?: true,
            // Only a player that says it can seek, with a length to drag along and a track id to name in SetPosition.
            canSeek = (p["CanSeek"] as? Boolean ?: false) && lengthMs != null && trackId(meta) != null,
        )
    }

    /**
     * The cover as a file on this computer: only a `file:` address is read. Players like Spotify give a web
     * address instead; Ruru does not fetch it (it makes no web requests for a picture), so such a track shows without a cover.
     */
    fun artFile(url: String?): File? {
        if (url.isNullOrBlank()) return null
        return try {
            val uri = URI(url)
            if (uri.scheme != "file" || uri.path.isNullOrEmpty()) null else File(uri.path)
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Which player the card shows: one that is playing (the one that most recently began playing, when several do),
     * otherwise the one most recently active that still has a track. [lastPlaying] is the player that most recently
     * began playing; [lastTouched] the one that most recently changed.
     */
    fun pick(states: Map<String, MprisState>, lastPlaying: String?, lastTouched: String?): String? {
        fun hasTrack(s: MprisState) = toInfo(s, null, null) != null
        fun isPlaying(s: MprisState) = s.props["PlaybackStatus"] == "Playing" && hasTrack(s)
        states[lastPlaying]?.takeIf(::isPlaying)?.let { return it.bus }
        states.values.firstOrNull(::isPlaying)?.let { return it.bus }
        states[lastTouched]?.takeIf(::hasTrack)?.let { return it.bus }
        return states.values.firstOrNull(::hasTrack)?.bus
    }
}
