package io.github.langkurst.ruru.platform.windows

import io.github.langkurst.ruru.media.MediaAction
import io.github.langkurst.ruru.media.NowPlayingInfo
import io.github.langkurst.ruru.media.PlayStatus
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

/**
 * How Ruru talks to `ruru-media-win.exe` (platform/windows/helper): one JSON object per line from the
 * helper (see the top of ruru-media-win.cpp), and the words play, pause, next, previous and "seek <ms>" back, one per line.
 * Pure, so the tests cover every line without a media player.
 */
object WinMediaProtocol {
    sealed interface Line {
        /** Nothing is playing or paused. */
        data object Nothing : Line

        data class Track(
            val status: PlayStatus,
            val app: String,
            val title: String,
            val artist: String,
            val album: String,
            /** A temporary file with the cover as the app gave it, or null. */
            val artPath: String?,
            val rate: Float,
            val canPlayPause: Boolean,
            val canNext: Boolean,
            val canPrevious: Boolean,
            val positionMs: Long?,
            val durationMs: Long?,
            /** The app takes a new position ("canSeek"); a helper that does not say is taken as one that cannot. */
            val canSeek: Boolean = false,
            /** The kind of music, when the app says; a helper that does not send it is taken as an app that does not say. */
            val genre: String = "",
        ) : Line

        data class Failure(val message: String) : Line

        /** A line this version does not understand (a newer helper, or noise). */
        data object Unknown : Line
    }

    const val VERSION = 1

    private val json = Json { ignoreUnknownKeys = true }

    fun parse(line: String): Line {
        val obj = try {
            json.parseToJsonElement(line.trim()) as? JsonObject
        } catch (_: Exception) {
            null
        } ?: return Line.Unknown
        if (obj.long("v") != VERSION.toLong()) return Line.Unknown
        return when (val state = obj.string("state")) {
            "none" -> Line.Nothing
            "error" -> Line.Failure(obj.string("message") ?: "unknown")
            "playing", "paused", "stopped" -> {
                val title = obj.string("title").orEmpty()
                val artist = obj.string("artist").orEmpty()
                if (title.isBlank() && artist.isBlank()) return Line.Nothing
                Line.Track(
                    status = when (state) {
                        "playing" -> PlayStatus.PLAYING
                        "paused" -> PlayStatus.PAUSED
                        else -> PlayStatus.STOPPED
                    },
                    app = obj.string("app").orEmpty(),
                    title = title,
                    artist = artist,
                    album = obj.string("album").orEmpty(),
                    artPath = obj.string("art")?.takeIf { it.isNotBlank() },
                    rate = (obj.double("rate") ?: 1.0).toFloat().takeIf { it in 0.1f..8f } ?: 1f,
                    canPlayPause = obj.bool("canPlayPause") ?: true,
                    canNext = obj.bool("canNext") ?: false,
                    canPrevious = obj.bool("canPrev") ?: false,
                    positionMs = obj.long("pos")?.takeIf { it >= 0 },
                    durationMs = obj.long("dur")?.takeIf { it > 0 },
                    canSeek = obj.bool("canSeek") ?: false,
                    genre = obj.string("genre").orEmpty().trim().take(120),
                )
            }
            else -> Line.Unknown
        }
    }

    /** The line to send the helper for [action]. */
    fun command(action: MediaAction): String = when (action) {
        MediaAction.PLAY -> "play"
        MediaAction.PAUSE -> "pause"
        MediaAction.NEXT -> "next"
        MediaAction.PREVIOUS -> "previous"
    }

    /** The line to send the helper to move the song to [positionMs] (whole milliseconds, not below zero). */
    fun seekCommand(positionMs: Long): String = "seek ${positionMs.coerceAtLeast(0L)}"

    /** The card's data for [track]: [art] is the scaled cover (already read from [Line.Track.artPath]) and [now] stamps the position. */
    fun toInfo(track: Line.Track, art: ByteArray?, now: Long): NowPlayingInfo = NowPlayingInfo(
        title = track.title.ifBlank { track.artist },
        artist = if (track.title.isBlank()) "" else track.artist,
        album = track.album,
        art = art,
        artKey = art?.let { "${track.app}|${track.title}|${track.artist}|${track.album}|art" },
        status = track.status,
        positionMs = track.positionMs,
        durationMs = track.durationMs,
        rate = track.rate,
        stampedAtMs = now,
        app = track.app,
        canPlayPause = track.canPlayPause,
        canNext = track.canNext,
        canPrevious = track.canPrevious,
        canSeek = track.canSeek && track.durationMs != null && track.positionMs != null,
        genre = track.genre,
    )

    private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull
    private fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.longOrNull
    private fun JsonObject.double(key: String): Double? = (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.doubleOrNull
    private fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.booleanOrNull
}
