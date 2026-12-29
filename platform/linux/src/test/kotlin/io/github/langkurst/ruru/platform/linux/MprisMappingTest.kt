package io.github.langkurst.ruru.platform.linux

import io.github.langkurst.ruru.media.MediaAction
import io.github.langkurst.ruru.media.NowPlayingAvailability
import io.github.langkurst.ruru.media.PlayStatus
import org.freedesktop.dbus.types.UInt64
import org.freedesktop.dbus.types.Variant
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Property maps as the MPRIS players on a Linux desktop send them (words changed), and the choice between players. */
class MprisMappingTest {
    private fun state(bus: String, props: Map<String, Any?>, position: Long? = null, at: Long = 1_000) = MprisState(bus, props, position, at)

    // Spotify's shape: artists as a list, length as a 64-bit number, the cover as a web address.
    private val spotify = mapOf(
        "PlaybackStatus" to "Playing",
        "Rate" to 1.0,
        "CanPlay" to true, "CanPause" to true, "CanGoNext" to true, "CanGoPrevious" to true,
        "Metadata" to mapOf(
            "mpris:trackid" to "/com/spotify/track/abc",
            "mpris:length" to 210_500_000L,
            "mpris:artUrl" to "https://i.scdn.co/image/abcdef",
            "xesam:title" to "Example Song",
            "xesam:artist" to listOf("First Artist", "Second Artist"),
            "xesam:album" to "Example Album",
            "xesam:genre" to listOf("Drum & Bass", "Jungle"),
        ),
    )

    // VLC's shape: the length is unsigned, the artist is a plain string, the cover is a file.
    private val vlc = mapOf(
        "PlaybackStatus" to "Paused",
        "Rate" to 1.0,
        "CanPlay" to true, "CanPause" to true, "CanGoNext" to false, "CanGoPrevious" to false,
        "Metadata" to mapOf(
            "mpris:length" to UInt64(185_000_000L),
            "mpris:artUrl" to "file:///tmp/vlc%20art/cover.jpg",
            "xesam:title" to "Another Song",
            "xesam:artist" to "Single Artist",
        ),
    )

    @Test
    fun `Spotify's properties become the card`() {
        val info = assertNotNull(MprisMapping.toInfo(state("org.mpris.MediaPlayer2.spotify", spotify, position = 65_250_000), null, null))
        assertEquals("Example Song", info.title)
        assertEquals("First Artist, Second Artist", info.artist)
        assertEquals("Example Album", info.album)
        assertEquals("Drum & Bass, Jungle", info.genre)
        assertEquals(PlayStatus.PLAYING, info.status)
        assertEquals(210_500L, info.durationMs)
        assertEquals(65_250L, info.positionMs)
        assertEquals(1_000L, info.stampedAtMs)
        assertEquals("spotify", info.app)
        assertTrue(info.canPlayPause && info.canNext && info.canPrevious)
    }

    @Test
    fun `VLC's properties, with unsigned length, text artist and no skip`() {
        val info = assertNotNull(MprisMapping.toInfo(state("org.mpris.MediaPlayer2.vlc.instance4521", vlc), null, null))
        assertEquals("Another Song", info.title)
        assertEquals("Single Artist", info.artist)
        assertEquals("", info.album)
        assertEquals(PlayStatus.PAUSED, info.status)
        assertEquals(185_000L, info.durationMs)
        assertNull(info.positionMs)
        assertEquals("vlc", info.app)
        assertFalse(info.canNext || info.canPrevious)
    }

    @Test
    fun `no title and no artist is no track, and an unknown status is ignored`() {
        assertNull(MprisMapping.toInfo(state("b", mapOf("PlaybackStatus" to "Stopped", "Metadata" to emptyMap<String, Any?>())), null, null))
        assertNull(MprisMapping.toInfo(state("b", mapOf("PlaybackStatus" to "Buffering", "Metadata" to mapOf("xesam:title" to "T"))), null, null))
        assertNull(MprisMapping.toInfo(state("b", emptyMap()), null, null))
    }

    @Test
    fun `an artist alone is shown as the title`() {
        val info = assertNotNull(MprisMapping.toInfo(state("b", mapOf("PlaybackStatus" to "Playing", "Metadata" to mapOf("xesam:artist" to listOf("Radio One")))), null, null))
        assertEquals("Radio One", info.title)
        assertEquals("", info.artist)
    }

    @Test
    fun `a missing length, a nonsense rate and a negative position are dropped`() {
        val odd = mapOf("PlaybackStatus" to "Playing", "Rate" to 0.0, "Metadata" to mapOf("xesam:title" to "T", "mpris:length" to 0L))
        val info = assertNotNull(MprisMapping.toInfo(state("b", odd, position = -5), null, null))
        assertNull(info.durationMs)
        assertNull(info.positionMs)
        assertEquals(1f, info.rate)
        assertEquals(0.5f, assertNotNull(MprisMapping.toInfo(state("b", odd + ("Rate" to 0.5)), null, null)).rate)
    }

    @Test
    fun `a player with no can-flags is assumed able, as the standard says they default to`() {
        val info = assertNotNull(MprisMapping.toInfo(state("b", mapOf("PlaybackStatus" to "Playing", "Metadata" to mapOf("xesam:title" to "T"))), null, null))
        assertTrue(info.canPlayPause && info.canNext && info.canPrevious)
    }

    @Test
    fun `dbus variants and lists come out as plain values`() {
        val wrapped = mapOf("Metadata" to Variant(mapOf("xesam:title" to Variant("T"), "xesam:artist" to Variant(arrayOf("A", "B"))), "a{sv}"), "Rate" to Variant(1.0))
        @Suppress("UNCHECKED_CAST")
        val plain = unwrapAll(wrapped as Map<String, Variant<*>>)
        val meta = plain["Metadata"] as Map<*, *>
        assertEquals("T", meta["xesam:title"])
        assertEquals(listOf("A", "B"), meta["xesam:artist"])
        assertEquals(1.0, plain["Rate"])
    }

    @Test
    fun `only a file address is read for a cover`() {
        assertEquals(File("/tmp/vlc art/cover.jpg"), MprisMapping.artFile("file:///tmp/vlc%20art/cover.jpg"))
        assertNull(MprisMapping.artFile("https://i.scdn.co/image/abcdef"))
        assertNull(MprisMapping.artFile("http://example.com/a.png"))
        assertNull(MprisMapping.artFile(""))
        assertNull(MprisMapping.artFile(null))
        assertNull(MprisMapping.artFile("not a url at all"))
    }

    @Test
    fun `the player shown is the one playing, else the last one touched`() {
        val a = state("org.mpris.MediaPlayer2.a", spotify)
        val b = state("org.mpris.MediaPlayer2.b", vlc)
        val states = mapOf(a.bus to a, b.bus to b)
        assertEquals(a.bus, MprisMapping.pick(states, lastPlaying = null, lastTouched = b.bus), "playing beats touched")
        val bothPlaying = mapOf(a.bus to a, b.bus to state(b.bus, vlc + ("PlaybackStatus" to "Playing")))
        assertEquals(b.bus, MprisMapping.pick(bothPlaying, lastPlaying = b.bus, lastTouched = a.bus))
        val nonePlaying = mapOf(a.bus to state(a.bus, spotify + ("PlaybackStatus" to "Paused")), b.bus to b)
        assertEquals(b.bus, MprisMapping.pick(nonePlaying, lastPlaying = null, lastTouched = b.bus))
        assertEquals(a.bus, MprisMapping.pick(nonePlaying, lastPlaying = null, lastTouched = null), "first with a track")
        assertNull(MprisMapping.pick(emptyMap(), null, null))
        assertNull(MprisMapping.pick(mapOf("x" to state("x", mapOf("PlaybackStatus" to "Stopped"))), null, "x"))
    }

    // ---- the source, with a fake bus ----

    private class FakeBus : MprisBus {
        val states = LinkedHashMap<String, MprisState>()
        val sent = ArrayList<Pair<String, MediaAction>>()
        val positions = ArrayList<Triple<String, String, Long>>()
        var listener: ((MprisEvent) -> Unit)? = null
        var failListen = false
        override fun players() = states.keys.toList()
        override fun read(bus: String) = states[bus]
        override fun send(bus: String, action: MediaAction) {
            sent += bus to action
        }

        override fun setPosition(bus: String, trackId: String, positionUs: Long) {
            positions += Triple(bus, trackId, positionUs)
        }

        override fun listen(onEvent: (MprisEvent) -> Unit): AutoCloseable {
            if (failListen) throw java.io.IOException("no bus")
            listener = onEvent
            return AutoCloseable { listener = null }
        }
    }

    @Test
    fun `the source shows what plays, follows signals and sends the buttons to that player`() {
        val bus = FakeBus()
        val a = "org.mpris.MediaPlayer2.spotify"
        bus.states[a] = state(a, spotify + ("PlaybackStatus" to "Paused"))
        val source = LinuxNowPlaying(bus)
        source.start()
        assertEquals(PlayStatus.PAUSED, source.info.value?.status)

        bus.states[a] = state(a, spotify)
        bus.listener!!(MprisEvent.PlayerChanged(a))
        assertEquals(PlayStatus.PLAYING, source.info.value?.status)

        assertTrue(source.control(MediaAction.NEXT))
        assertEquals(listOf(a to MediaAction.NEXT), bus.sent)
        assertTrue(source.control(MediaAction.PAUSE))
        assertEquals(PlayStatus.PAUSED, source.info.value?.status, "shown at once")

        bus.states.remove(a)
        bus.listener!!(MprisEvent.PlayersChanged)
        assertNull(source.info.value)
        assertFalse(source.control(MediaAction.PLAY), "nothing to send it to")
    }

    @Test
    fun `seeking needs CanSeek, a length and a track id, and names the track in SetPosition`() {
        val seekable = spotify + ("CanSeek" to true)
        assertTrue(assertNotNull(MprisMapping.toInfo(state("org.mpris.MediaPlayer2.spotify", seekable), null, null)).canSeek)
        assertFalse(assertNotNull(MprisMapping.toInfo(state("org.mpris.MediaPlayer2.spotify", spotify), null, null)).canSeek, "the player did not say it can seek")
        assertFalse(assertNotNull(MprisMapping.toInfo(state("org.mpris.MediaPlayer2.vlc", vlc + ("CanSeek" to true)), null, null)).canSeek, "VLC's metadata above has no track id")
        assertEquals("/com/spotify/track/abc", MprisMapping.trackId(mapOf("mpris:trackid" to "/com/spotify/track/abc")))
        assertNull(MprisMapping.trackId(mapOf("mpris:trackid" to MprisMapping.NO_TRACK)))
        assertNull(MprisMapping.trackId(emptyMap()))

        val bus = FakeBus()
        val a = "org.mpris.MediaPlayer2.spotify"
        bus.states[a] = state(a, seekable)
        val source = LinuxNowPlaying(bus)
        source.start()
        assertTrue(source.seek(90_000))
        assertEquals(listOf(Triple(a, "/com/spotify/track/abc", 90_000_000L)), bus.positions, "microseconds, with the track's id")
        assertEquals(90_000L, source.info.value?.positionMs, "shown at once")
        assertTrue(source.seek(999_999_999))
        assertEquals(210_500_000L, bus.positions.last().third, "kept inside the track")
    }

    @Test
    fun `a player that cannot seek is not sent a position`() {
        val bus = FakeBus()
        val a = "org.mpris.MediaPlayer2.spotify"
        bus.states[a] = state(a, spotify)
        val source = LinuxNowPlaying(bus)
        source.start()
        assertFalse(source.seek(10_000))
        assertTrue(bus.positions.isEmpty())
    }

    @Test
    fun `a button the player does not offer is not sent`() {
        val bus = FakeBus()
        val v = "org.mpris.MediaPlayer2.vlc"
        bus.states[v] = state(v, vlc)
        val source = LinuxNowPlaying(bus)
        source.start()
        assertFalse(source.control(MediaAction.NEXT))
        assertTrue(bus.sent.isEmpty())
    }

    @Test
    fun `no session bus means not possible, not a crash`() {
        val bus = FakeBus().also { it.failListen = true }
        val source = LinuxNowPlaying(bus)
        source.start()
        assertEquals(NowPlayingAvailability.NotPossible, source.availability.value)
        assertNull(source.info.value)
    }

    @Test
    fun `stopping lets go of the bus and clears the card`() {
        val bus = FakeBus()
        val a = "org.mpris.MediaPlayer2.spotify"
        bus.states[a] = state(a, spotify)
        val source = LinuxNowPlaying(bus)
        source.start()
        assertNotNull(source.info.value)
        source.stop()
        assertNull(bus.listener)
        assertNull(source.info.value)
    }
}
