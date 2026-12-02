package io.github.langkurst.ruru.android.media

import io.github.langkurst.ruru.media.PlayStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Android's media session words (as a phone reports them, with words changed) turned into the card. */
class MediaMappingTest {
    private val spotify = MetaFields("Example Song", "Example Artist", null, "Example Album", null, null, durationMs = 213_000)
    private val allActions = MediaMapping.ACTION_PLAY or MediaMapping.ACTION_PAUSE or MediaMapping.ACTION_SKIP_TO_NEXT or MediaMapping.ACTION_SKIP_TO_PREVIOUS

    private fun playing(position: Long = 60_000, updated: Long = 10_000, speed: Float = 1f, actions: Long = allActions) =
        PlaybackFields(MediaMapping.STATE_PLAYING, position, speed, updated, actions)

    private fun info(meta: MetaFields? = spotify, pb: PlaybackFields? = playing(), nowElapsed: Long = 10_000) =
        MediaMapping.toInfo("com.example.music", meta, pb, nowElapsed, now = 5_000, art = null, artKey = null)

    @Test
    fun `a playing song gives its words, length, position and buttons`() {
        val i = assertNotNull(info())
        assertEquals("Example Song", i.title)
        assertEquals("Example Artist", i.artist)
        assertEquals("Example Album", i.album)
        assertEquals(PlayStatus.PLAYING, i.status)
        assertEquals(213_000L, i.durationMs)
        assertEquals(60_000L, i.positionMs)
        assertEquals(5_000L, i.stampedAtMs)
        assertEquals("com.example.music", i.app)
        assertTrue(i.canPlayPause && i.canNext && i.canPrevious)
    }

    @Test
    fun `the position is brought forward from when the app last set it, at its speed`() {
        assertEquals(63_000L, info(pb = playing(updated = 10_000), nowElapsed = 13_000)!!.positionMs)
        assertEquals(66_000L, info(pb = playing(updated = 10_000, speed = 2f), nowElapsed = 13_000)!!.positionMs)
        // A paused song stays where it was, whatever the clock says.
        assertEquals(60_000L, info(pb = PlaybackFields(MediaMapping.STATE_PAUSED, 60_000, 0f, 10_000, allActions), nowElapsed = 99_000)!!.positionMs)
        // Never past the end.
        assertEquals(213_000L, info(pb = playing(position = 212_000), nowElapsed = 50_000)!!.positionMs)
    }

    @Test
    fun `buffering keeps the playing button but stops the bar`() {
        val i = info(pb = PlaybackFields(MediaMapping.STATE_BUFFERING, 30_000, 1f, 10_000, allActions), nowElapsed = 20_000)!!
        assertEquals(PlayStatus.PLAYING, i.status)
        assertEquals(0f, i.rate)
        assertEquals(30_000L, i.positionMs)
    }

    @Test
    fun `each state maps to playing, paused, stopped or nothing`() {
        assertEquals(PlayStatus.PLAYING, MediaMapping.status(MediaMapping.STATE_FAST_FORWARDING))
        assertEquals(PlayStatus.PLAYING, MediaMapping.status(MediaMapping.STATE_SKIPPING_TO_NEXT))
        assertEquals(PlayStatus.PAUSED, MediaMapping.status(MediaMapping.STATE_PAUSED))
        assertEquals(PlayStatus.STOPPED, MediaMapping.status(MediaMapping.STATE_STOPPED))
        assertNull(MediaMapping.status(MediaMapping.STATE_NONE))
        assertNull(MediaMapping.status(MediaMapping.STATE_ERROR))
    }

    @Test
    fun `an unknown position or length is left out`() {
        val i = info(meta = MetaFields("Live radio", null, null, null, null, null, durationMs = -1), pb = playing(position = -1))!!
        assertNull(i.positionMs)
        assertNull(i.durationMs)
    }

    @Test
    fun `display words are used when the plain ones are missing`() {
        val i = info(meta = MetaFields(null, null, "Album Artist", null, "Display Title", "Display Sub", -1))!!
        assertEquals("Display Title", i.title)
        assertEquals("Album Artist", i.artist)
        assertEquals("Display Sub", info(meta = MetaFields("T", null, null, null, null, "Display Sub", -1))!!.artist)
    }

    @Test
    fun `no words, no state, or no session state is no card`() {
        assertNull(info(meta = MetaFields(null, null, null, null, null, null, -1)))
        assertNull(info(meta = MetaFields("  ", " ", null, null, null, null, -1)))
        assertNull(info(meta = null))
        assertNull(info(pb = null))
        assertNull(info(pb = PlaybackFields(MediaMapping.STATE_NONE, 0, 1f, 0, allActions)))
    }

    @Test
    fun `an artist alone is shown as the title`() {
        val i = info(meta = MetaFields(null, "Radio One", null, null, null, null, -1))!!
        assertEquals("Radio One", i.title)
        assertEquals("", i.artist)
    }

    @Test
    fun `a button is offered only when the app lists its action, and an app that lists none offers all`() {
        val onlyPlay = info(pb = playing(actions = MediaMapping.ACTION_PLAY))!!
        assertTrue(onlyPlay.canPlayPause)
        assertFalse(onlyPlay.canNext || onlyPlay.canPrevious)
        val toggle = info(pb = playing(actions = MediaMapping.ACTION_PLAY_PAUSE))!!
        assertTrue(toggle.canPlayPause)
        val none = info(pb = playing(actions = 0))!!
        assertTrue(none.canPlayPause && none.canNext && none.canPrevious)
        val skipsOnly = info(pb = playing(actions = MediaMapping.ACTION_SKIP_TO_NEXT))!!
        assertFalse(skipsOnly.canPlayPause)
        assertTrue(skipsOnly.canNext)
    }

    @Test
    fun `a nonsense speed is taken as normal`() {
        assertEquals(1f, info(pb = playing(speed = 0f))!!.rate)
        assertEquals(1f, info(pb = playing(speed = -2f))!!.rate)
        assertEquals(1.5f, info(pb = playing(speed = 1.5f))!!.rate)
    }

    @Test
    fun `access is listed when the system's list names Ruru's package`() {
        val list = "com.other/com.other.Listener:io.github.langkurst.ruru/io.github.langkurst.ruru.android.media.RuruMediaListenerService"
        assertTrue(MediaMapping.accessListed(list, "io.github.langkurst.ruru"))
        assertFalse(MediaMapping.accessListed(list, "io.github.langkurst"))
        assertFalse(MediaMapping.accessListed("", "io.github.langkurst.ruru"))
        assertFalse(MediaMapping.accessListed(null, "io.github.langkurst.ruru"))
    }

    @Test
    fun `scrubbing is offered only when the app lists the seek action and gives a length and position`() {
        assertTrue(info(pb = playing(actions = allActions or MediaMapping.ACTION_SEEK_TO))!!.canSeek)
        assertFalse(info()!!.canSeek, "an app that lists its actions but not a seek")
        assertFalse(info(pb = playing(actions = 0L))!!.canSeek, "a list of nothing does not promise a seek")
        assertFalse(info(meta = MetaFields("Radio", "Station", null, null, null, null, durationMs = -1L), pb = playing(actions = MediaMapping.ACTION_SEEK_TO))!!.canSeek, "no length")
        assertFalse(info(pb = playing(position = -1L, actions = MediaMapping.ACTION_SEEK_TO))!!.canSeek, "no position")
    }
}
