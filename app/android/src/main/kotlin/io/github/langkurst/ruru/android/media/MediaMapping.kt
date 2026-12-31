package io.github.langkurst.ruru.android.media

import io.github.langkurst.ruru.media.NowPlayingInfo
import io.github.langkurst.ruru.media.PlayStatus

/** The parts of Android's MediaMetadata the card uses; a missing text is null, a missing length is below zero. */
internal class MetaFields(
    val title: String?,
    val artist: String?,
    val albumArtist: String?,
    val album: String?,
    val displayTitle: String?,
    val displaySubtitle: String?,
    val durationMs: Long,
    val genre: String? = null,
)

/** The parts of Android's PlaybackState the card uses. [updatedAtElapsedMs] is on the SystemClock.elapsedRealtime clock. */
internal class PlaybackFields(
    val state: Int,
    val positionMs: Long,
    val speed: Float,
    val updatedAtElapsedMs: Long,
    val actions: Long,
)

/**
 * Android's media session words turned into Ruru's card. Pure (the constants are written out, as the platform
 * documents them), so the tests need no phone.
 */
internal object MediaMapping {
    // PlaybackState.STATE_*
    const val STATE_NONE = 0
    const val STATE_STOPPED = 1
    const val STATE_PAUSED = 2
    const val STATE_PLAYING = 3
    const val STATE_FAST_FORWARDING = 4
    const val STATE_REWINDING = 5
    const val STATE_BUFFERING = 6
    const val STATE_ERROR = 7
    const val STATE_CONNECTING = 8
    const val STATE_SKIPPING_TO_PREVIOUS = 9
    const val STATE_SKIPPING_TO_NEXT = 10
    const val STATE_SKIPPING_TO_QUEUE_ITEM = 11

    // PlaybackState.ACTION_*
    const val ACTION_PAUSE = 2L
    const val ACTION_PLAY = 4L
    const val ACTION_SKIP_TO_PREVIOUS = 16L
    const val ACTION_SKIP_TO_NEXT = 32L
    const val ACTION_PLAY_PAUSE = 512L
    const val ACTION_SEEK_TO = 256L

    /** What the card shows for a state, or null for "no track here" (nothing set up, or an error). */
    fun status(state: Int): PlayStatus? = when (state) {
        STATE_PLAYING, STATE_FAST_FORWARDING, STATE_REWINDING, STATE_BUFFERING, STATE_CONNECTING,
        STATE_SKIPPING_TO_PREVIOUS, STATE_SKIPPING_TO_NEXT, STATE_SKIPPING_TO_QUEUE_ITEM -> PlayStatus.PLAYING
        STATE_PAUSED -> PlayStatus.PAUSED
        STATE_STOPPED -> PlayStatus.STOPPED
        else -> null
    }

    /** How fast the position moves: the app's speed while playing, none while it waits for sound. */
    fun rate(state: Int, speed: Float): Float = when (state) {
        STATE_BUFFERING, STATE_CONNECTING, STATE_SKIPPING_TO_PREVIOUS, STATE_SKIPPING_TO_NEXT, STATE_SKIPPING_TO_QUEUE_ITEM -> 0f
        else -> speed.takeIf { it in 0.1f..8f } ?: 1f
    }

    /** An app that lists no actions at all (0) is taken to offer them all; otherwise each button is as the list says. */
    private fun offers(actions: Long, mask: Long): Boolean = actions == 0L || actions and mask != 0L

    /**
     * The card for one session. [nowElapsedMs] is SystemClock.elapsedRealtime now and [now] the same moment on
     * Ruru's clock: the position is brought forward from when the app last updated it. Null when there is no state or no words.
     */
    fun toInfo(
        packageName: String,
        meta: MetaFields?,
        playback: PlaybackFields?,
        nowElapsedMs: Long,
        now: Long,
        art: ByteArray?,
        artKey: String?,
    ): NowPlayingInfo? {
        if (meta == null || playback == null) return null
        val status = status(playback.state) ?: return null
        val title = (meta.title ?: meta.displayTitle).orEmpty().trim()
        val artist = (meta.artist ?: meta.albumArtist ?: meta.displaySubtitle).orEmpty().trim()
        if (title.isEmpty() && artist.isEmpty()) return null
        val rate = rate(playback.state, playback.speed)
        val moved = if (status == PlayStatus.PLAYING) ((nowElapsedMs - playback.updatedAtElapsedMs).coerceAtLeast(0L) * rate.toDouble()).toLong() else 0L
        // PLAYBACK_POSITION_UNKNOWN is -1.
        val position = playback.positionMs.takeIf { it >= 0 }?.let { it + moved }
        val duration = meta.durationMs.takeIf { it > 0 }
        return NowPlayingInfo(
            title = title.ifEmpty { artist },
            artist = if (title.isEmpty()) "" else artist,
            album = meta.album.orEmpty().trim(),
            genre = meta.genre.orEmpty().trim().take(120),
            art = art,
            artKey = artKey,
            status = status,
            positionMs = position?.let { p -> duration?.let { p.coerceAtMost(it) } ?: p },
            durationMs = duration,
            rate = rate,
            stampedAtMs = now,
            app = packageName,
            canPlayPause = offers(playback.actions, ACTION_PLAY or ACTION_PAUSE or ACTION_PLAY_PAUSE),
            canNext = offers(playback.actions, ACTION_SKIP_TO_NEXT),
            canPrevious = offers(playback.actions, ACTION_SKIP_TO_PREVIOUS),
            // Unlike the buttons, a seek is offered only when the app lists it: a list of nothing at all does not promise one.
            canSeek = playback.actions and ACTION_SEEK_TO != 0L && duration != null && position != null,
        )
    }

    /** Whether [flat] (the system's list of apps allowed to read notifications, colon separated component names) names [packageName]. */
    fun accessListed(flat: String?, packageName: String): Boolean =
        flat.orEmpty().split(':').any { it.substringBefore('/') == packageName }
}
