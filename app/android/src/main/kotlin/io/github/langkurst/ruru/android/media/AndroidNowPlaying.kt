package io.github.langkurst.ruru.android.media

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.provider.Settings
import io.github.langkurst.ruru.link.LogRing
import io.github.langkurst.ruru.media.MediaAction
import io.github.langkurst.ruru.media.NowPlayingAvailability
import io.github.langkurst.ruru.media.NowPlayingClock
import io.github.langkurst.ruru.media.NowPlayingInfo
import io.github.langkurst.ruru.media.NowPlayingMath
import io.github.langkurst.ruru.media.NowPlayingSource
import io.github.langkurst.ruru.media.PlayStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.ByteArrayOutputStream

/**
 * What is playing on this phone, from Android's active media sessions (Spotify, YouTube Music, a browser, a
 * podcast app). Android shows these to an app only once the person has allowed "notification access" for it, so
 * until then [availability] is NeedsAccess and the card stays hidden; Ruru reads no notifications, it only
 * uses that switch to list the sessions. It listens for changes (nothing polls) on a thread of its own and hands
 * the buttons straight to the playing app.
 */
class AndroidNowPlaying(private val context: Context) : NowPlayingSource {
    private val infoFlow = MutableStateFlow<NowPlayingInfo?>(null)
    private val availabilityFlow = MutableStateFlow(NowPlayingAvailability.Ready)
    override val info: StateFlow<NowPlayingInfo?> = infoFlow.asStateFlow()
    override val availability: StateFlow<NowPlayingAvailability> = availabilityFlow.asStateFlow()

    private val component = ComponentName(context, RuruMediaListenerService::class.java)
    private val manager: MediaSessionManager? = context.getSystemService(MediaSessionManager::class.java)
    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var listening = false
    private val controllers = LinkedHashMap<MediaSession.Token, Watched>()

    @Volatile
    private var shown: MediaController? = null

    // The cover of the track on show: scaled and compressed once per track.
    private var coverTrack: String? = null
    private var cover: ByteArray? = null

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { list -> onSessions(list.orEmpty()) }

    private inner class Watched(val controller: MediaController) {
        val callback = object : MediaController.Callback() {
            override fun onPlaybackStateChanged(state: PlaybackState?) = changed()
            override fun onMetadataChanged(metadata: MediaMetadata?) = changed()
            override fun onSessionDestroyed() = changed()
        }
    }

    private val recompute = Runnable { publish() }

    private fun changed() {
        // A song change sends several callbacks together; they become one redraw.
        handler?.let {
            it.removeCallbacks(recompute)
            it.postDelayed(recompute, 60)
        }
    }

    /** True when the person has allowed notification access for Ruru. */
    fun accessAllowed(): Boolean =
        MediaMapping.accessListed(Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners"), context.packageName)

    private var wanted = false

    override fun start() {
        wanted = true
        recheck()
    }

    /** Looks again at whether access is allowed (the person may have just allowed it) and starts or stops listening. */
    fun recheck() {
        if (!wanted) return
        if (manager == null) {
            availabilityFlow.value = NowPlayingAvailability.NotPossible
            return
        }
        if (!accessAllowed()) {
            stopListening()
            availabilityFlow.value = NowPlayingAvailability.NeedsAccess
            return
        }
        availabilityFlow.value = NowPlayingAvailability.Ready
        startListening()
    }

    private fun startListening() {
        if (listening) return
        val m = manager ?: return
        val t = HandlerThread("ruru-media").also { it.start() }
        val h = Handler(t.looper)
        thread = t
        handler = h
        try {
            m.addOnActiveSessionsChangedListener(sessionsListener, component, h)
            listening = true
            h.post { onSessions(m.getActiveSessions(component)) }
        } catch (e: SecurityException) {
            // Access was taken away between the check and the call.
            LogRing.add('W', TAG, "No notification access: ${e.message}".take(200))
            t.quitSafely()
            thread = null
            handler = null
            availabilityFlow.value = NowPlayingAvailability.NeedsAccess
        }
    }

    private fun stopListening() {
        if (!listening) return
        listening = false
        runCatching { manager?.removeOnActiveSessionsChangedListener(sessionsListener) }
        val h = handler
        val t = thread
        h?.removeCallbacksAndMessages(null)
        h?.post {
            controllers.values.forEach { runCatching { it.controller.unregisterCallback(it.callback) } }
            controllers.clear()
            shown = null
            coverTrack = null
            cover = null
            t?.quitSafely()
        }
        thread = null
        handler = null
        infoFlow.value = null
    }

    override fun stop() {
        wanted = false
        stopListening()
    }

    override fun requestAccess() {
        val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    /** Runs on the media thread. */
    private fun onSessions(list: List<MediaController>) {
        val tokens = list.map { it.sessionToken }.toSet()
        for ((token, w) in controllers.entries.toList()) {
            if (token !in tokens) {
                runCatching { w.controller.unregisterCallback(w.callback) }
                controllers.remove(token)
            }
        }
        for (c in list) {
            if (c.sessionToken in controllers) continue
            val w = Watched(c)
            runCatching { c.registerCallback(w.callback, handler) }
            controllers[c.sessionToken] = w
        }
        publish()
    }

    private fun infoOf(c: MediaController, withArt: Boolean): NowPlayingInfo? {
        val md = c.metadata
        val pb = c.playbackState
        val meta = md?.let {
            MetaFields(
                title = it.getString(MediaMetadata.METADATA_KEY_TITLE),
                artist = it.getString(MediaMetadata.METADATA_KEY_ARTIST),
                albumArtist = it.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST),
                album = it.getString(MediaMetadata.METADATA_KEY_ALBUM),
                displayTitle = it.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE),
                displaySubtitle = it.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE),
                durationMs = if (it.containsKey(MediaMetadata.METADATA_KEY_DURATION)) it.getLong(MediaMetadata.METADATA_KEY_DURATION) else -1L,
                genre = it.getString(MediaMetadata.METADATA_KEY_GENRE),
            )
        }
        val playback = pb?.let { PlaybackFields(it.state, it.position, it.playbackSpeed, it.lastPositionUpdateTime, it.actions) }
        val elapsed = SystemClock.elapsedRealtime()
        val plain = MediaMapping.toInfo(c.packageName, meta, playback, elapsed, NowPlayingClock.nowMs(), null, null) ?: return null
        if (!withArt) return plain
        val art = coverOf(plain.trackKey, md) ?: return plain
        return MediaMapping.toInfo(c.packageName, meta, playback, elapsed, NowPlayingClock.nowMs(), art, plain.trackKey + "|art")
    }

    private fun coverOf(track: String, md: MediaMetadata?): ByteArray? {
        if (track == coverTrack && cover != null) return cover
        val bitmap = md?.let {
            it.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: it.getBitmap(MediaMetadata.METADATA_KEY_ART) ?: it.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        }
        coverTrack = track
        cover = bitmap?.let { scaledPng(it) }
        return cover
    }

    private fun scaledPng(source: Bitmap): ByteArray? = try {
        val longest = maxOf(source.width, source.height)
        val scale = if (longest > MAX_ART_PX) MAX_ART_PX.toFloat() / longest else 1f
        val small = if (scale < 1f) {
            Bitmap.createScaledBitmap(source, (source.width * scale).toInt().coerceAtLeast(1), (source.height * scale).toInt().coerceAtLeast(1), true)
        } else {
            source
        }
        val out = ByteArrayOutputStream()
        small.compress(Bitmap.CompressFormat.PNG, 100, out)
        if (small !== source) small.recycle()
        out.toByteArray()
    } catch (_: Exception) {
        null
    }

    private fun publish() {
        // Android lists the most relevant session first: the one playing, else the first with a track.
        val list = controllers.values.map { it.controller }
        val chosen = list.firstOrNull { infoOf(it, withArt = false)?.status == PlayStatus.PLAYING }
            ?: list.firstOrNull { infoOf(it, withArt = false) != null }
        shown = chosen
        val next = chosen?.let { infoOf(it, withArt = true) }
        if (next == null) {
            coverTrack = null
            cover = null
        }
        infoFlow.value = next
    }

    override fun control(action: MediaAction): Boolean {
        val c = shown ?: return false
        val now = infoFlow.value ?: return false
        val allowed = when (action) {
            MediaAction.PLAY, MediaAction.PAUSE -> now.canPlayPause
            MediaAction.NEXT -> now.canNext
            MediaAction.PREVIOUS -> now.canPrevious
        }
        if (!allowed) return false
        return try {
            val t = c.transportControls
            when (action) {
                MediaAction.PLAY -> t.play()
                MediaAction.PAUSE -> t.pause()
                MediaAction.NEXT -> t.skipToNext()
                MediaAction.PREVIOUS -> t.skipToPrevious()
            }
            if (action == MediaAction.PLAY || action == MediaAction.PAUSE) {
                // Shown at once; the app's own state change confirms.
                val at = NowPlayingClock.nowMs()
                infoFlow.value = now.copy(
                    status = if (action == MediaAction.PLAY) PlayStatus.PLAYING else PlayStatus.PAUSED,
                    positionMs = NowPlayingMath.positionAt(now, at),
                    stampedAtMs = at,
                )
            }
            true
        } catch (e: Exception) {
            LogRing.add('W', TAG, "$action failed: ${e.message}".take(200))
            false
        }
    }

    override fun seek(positionMs: Long): Boolean {
        val c = shown ?: return false
        val now = infoFlow.value ?: return false
        if (!now.canSeek) return false
        val target = positionMs.coerceIn(0L, now.durationMs ?: return false)
        return try {
            c.transportControls.seekTo(target)
            // Shown at once; the app's own state change confirms.
            infoFlow.value = now.copy(positionMs = target, stampedAtMs = NowPlayingClock.nowMs())
            true
        } catch (e: Exception) {
            LogRing.add('W', TAG, "seek failed: ${e.message}".take(200))
            false
        }
    }

    private companion object {
        const val TAG = "Android-Media"
        const val MAX_ART_PX = 256
    }
}
