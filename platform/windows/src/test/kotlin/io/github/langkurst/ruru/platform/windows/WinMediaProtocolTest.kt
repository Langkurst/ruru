package io.github.langkurst.ruru.platform.windows

import io.github.langkurst.ruru.media.MediaAction
import io.github.langkurst.ruru.media.PlayStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Lines as ruru-media-win.exe wrote them on a real PC (words changed), and the odd ones it could write. */
class WinMediaProtocolTest {
    private val spotifyPaused = """{"v":1,"state":"paused","app":"Spotify.exe","title":"Example Song","artist":"Example Artist","album":"Example Album","art":"C:\\Users\\someone\\AppData\\Local\\Temp\\ruru-media-art-46544-1.img","rate":1.000,"canPlayPause":true,"canNext":true,"canPrev":true,"pos":86565,"dur":548571}"""
    private val none = """{"v":1,"state":"none"}"""

    private fun track(line: String) = assertIs<WinMediaProtocol.Line.Track>(WinMediaProtocol.parse(line))

    @Test
    fun `a recorded line from Spotify gives every field`() {
        val t = track(spotifyPaused)
        assertEquals(PlayStatus.PAUSED, t.status)
        assertEquals("Spotify.exe", t.app)
        assertEquals("Example Song", t.title)
        assertEquals("Example Artist", t.artist)
        assertEquals("Example Album", t.album)
        assertEquals("""C:\Users\someone\AppData\Local\Temp\ruru-media-art-46544-1.img""", t.artPath)
        assertEquals(1f, t.rate)
        assertTrue(t.canPlayPause && t.canNext && t.canPrevious)
        assertEquals(86_565L, t.positionMs)
        assertEquals(548_571L, t.durationMs)
    }

    @Test
    fun `nothing playing`() {
        assertEquals(WinMediaProtocol.Line.Nothing, WinMediaProtocol.parse(none))
    }

    @Test
    fun `a browser tab with no cover, no length and no skip buttons`() {
        val t = track("""{"v":1,"state":"playing","app":"chrome.exe","title":"A talk","artist":"","album":"","art":null,"rate":1.000,"canPlayPause":true,"canNext":false,"canPrev":false,"pos":null,"dur":null}""")
        assertEquals(PlayStatus.PLAYING, t.status)
        assertNull(t.artPath)
        assertNull(t.positionMs)
        assertNull(t.durationMs)
        assertFalse(t.canNext || t.canPrevious)
    }

    @Test
    fun `quotes, backslashes and unicode in the words come through`() {
        val t = track("""{"v":1,"state":"playing","app":"a","title":"Say \"hi\" \\ caf\u00e9 \u30c6\u30b9\u30c8","artist":"B","album":"","art":null,"rate":1.0,"canPlayPause":true,"canNext":true,"canPrev":true,"pos":0,"dur":1000}""")
        assertEquals("Say \"hi\" \\ café テスト", t.title)
        assertEquals(0L, t.positionMs)
    }

    @Test
    fun `a stopped session with no words is nothing, and a title alone is enough`() {
        assertEquals(WinMediaProtocol.Line.Nothing, WinMediaProtocol.parse("""{"v":1,"state":"stopped","app":"x","title":"","artist":"","album":"","art":null,"rate":1.0,"canPlayPause":false,"canNext":false,"canPrev":false,"pos":null,"dur":null}"""))
        assertEquals(PlayStatus.STOPPED, track("""{"v":1,"state":"stopped","app":"x","title":"Only a title","artist":"","album":"","art":null,"rate":1.0,"canPlayPause":true,"canNext":false,"canPrev":false,"pos":null,"dur":null}""").status)
    }

    @Test
    fun `an odd rate or position is dropped, not believed`() {
        val t = track("""{"v":1,"state":"playing","app":"x","title":"T","artist":"","album":"","art":null,"rate":0.0,"canPlayPause":true,"canNext":true,"canPrev":true,"pos":-4,"dur":0}""")
        assertEquals(1f, t.rate)
        assertNull(t.positionMs)
        assertNull(t.durationMs)
    }

    @Test
    fun `an error line, a newer version and noise`() {
        assertEquals(WinMediaProtocol.Line.Failure("no session"), WinMediaProtocol.parse("""{"v":1,"state":"error","message":"no session"}"""))
        assertEquals(WinMediaProtocol.Line.Unknown, WinMediaProtocol.parse("""{"v":2,"state":"playing","title":"T"}"""))
        assertEquals(WinMediaProtocol.Line.Unknown, WinMediaProtocol.parse("selftest OK"))
        assertEquals(WinMediaProtocol.Line.Unknown, WinMediaProtocol.parse(""))
        assertEquals(WinMediaProtocol.Line.Unknown, WinMediaProtocol.parse("[1,2]"))
        assertEquals(WinMediaProtocol.Line.Unknown, WinMediaProtocol.parse("""{"v":1,"state":"surprise"}"""))
    }

    @Test
    fun `the buttons are the helper's four words`() {
        assertEquals(listOf("play", "pause", "next", "previous"), MediaAction.entries.map(WinMediaProtocol::command))
    }

    @Test
    fun `a track becomes the card's data, with the picture only when there is one`() {
        val t = track(spotifyPaused)
        val withArt = WinMediaProtocol.toInfo(t, byteArrayOf(1, 2, 3), now = 5_000)
        assertEquals("Example Song", withArt.title)
        assertEquals(5_000L, withArt.stampedAtMs)
        assertEquals(86_565L, withArt.positionMs)
        assertTrue(withArt.artKey != null)
        val noArt = WinMediaProtocol.toInfo(t, null, now = 6_000)
        assertNull(noArt.artKey)
        assertEquals(withArt.trackKey, noArt.trackKey)
    }

    @Test
    fun `seeking is a line with whole milliseconds, never below zero`() {
        assertEquals("seek 83500", WinMediaProtocol.seekCommand(83_500))
        assertEquals("seek 0", WinMediaProtocol.seekCommand(-20))
    }

    @Test
    fun `an app that says it can seek, and has a length and a position, can be scrubbed`() {
        val seekable = track("""{"v":1,"state":"playing","app":"Spotify.exe","title":"T","artist":"A","album":"","genre":"Drum & Bass","art":null,"rate":1.0,"canPlayPause":true,"canNext":true,"canPrev":true,"canSeek":true,"pos":1000,"dur":200000}""")
        assertTrue(seekable.canSeek)
        assertTrue(WinMediaProtocol.toInfo(seekable, null, 0).canSeek)
        assertEquals("Drum & Bass", WinMediaProtocol.toInfo(seekable, null, 0).genre)
        assertEquals("", track(spotifyPaused).genre, "an older helper, or an app that does not say")
        // An older helper says nothing, and a live stream has no length: both cannot be scrubbed.
        assertFalse(track(spotifyPaused).canSeek)
        assertFalse(WinMediaProtocol.toInfo(track(spotifyPaused), null, 0).canSeek)
        val live = track("""{"v":1,"state":"playing","app":"x","title":"T","artist":"A","album":"","art":null,"rate":1.0,"canPlayPause":true,"canNext":false,"canPrev":false,"canSeek":true,"pos":null,"dur":null}""")
        assertTrue(live.canSeek)
        assertFalse(WinMediaProtocol.toInfo(live, null, 0).canSeek, "no length, nothing to drag along")
    }

    @Test
    fun `a track with only an artist shows the artist as its title`() {
        val t = track("""{"v":1,"state":"playing","app":"x","title":"","artist":"Radio One","album":"","art":null,"rate":1.0,"canPlayPause":true,"canNext":false,"canPrev":false,"pos":null,"dur":null}""")
        val info = WinMediaProtocol.toInfo(t, null, 0)
        assertEquals("Radio One", info.title)
        assertEquals("", info.artist)
    }
}
