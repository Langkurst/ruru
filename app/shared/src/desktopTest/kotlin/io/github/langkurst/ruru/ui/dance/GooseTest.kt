package io.github.langkurst.ruru.ui.dance

import io.github.langkurst.ruru.app.eq.LibraryTags
import io.github.langkurst.ruru.app.settings.MemorySettingsStore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The goose: which dance fits which music, how often it is drawn, and that it goes away when told to. Gorbert himself is in GorbertTest. */
class GooseTest {
    @Test
    fun genresAreReadTheWayPlayersWriteThem() {
        val said = mapOf(
            "Drum & Bass" to "dnb", "Drum and Bass" to "dnb", "DnB" to "dnb", "Jungle" to "dnb", "Hardstyle" to "hardstyle", "Hip-Hop/Rap" to "hiphop", "Rap" to "hiphop",
            "Trap" to "hiphop", "Tech House" to "house", "Techno" to "house", "Trance" to "house", "K-Pop" to "pop", "Pop" to "pop", "Heavy Metal" to "metal", "Dance" to "pop",
            "UK Garage" to "house", "Lo-Fi Beats" to "lofi", "Nu-Disco" to "disco", "Funk" to "disco",
            "Hard Rock" to "metal", "EDM" to "house", "Electronic" to "house", "Electronica" to "house", "Amapiano" to "house", "R&B/Soul" to "hiphop", "RnB" to "hiphop",
        )
        for ((words, dance) in said) assertEquals(dance, danceForGenre(words), words)
        for (listens in listOf("", " ", "Podcast", "Classical", "Jazz", "Country", "Dubstep", "Rock", "Reggaeton", "R", "Other")) assertNull(danceForGenre(listens), listens)
    }

    /** Plays the loop in LiveGoose against a frame clock of [clock] Hz: frames drawn and frames asked for in ten seconds. */
    private fun gate(clock: Int, fps: Int): Pair<Int, Int> {
        val gate = FrameGate(); val tick = 1.0 / clock
        var time = 0.0; var last = 0.0; var drawn = 0; var asked = 0
        while (time < 10.0) {
            time = (kotlin.math.floor(time / tick + 1e-6) + 1) * tick; asked++
            if (!gate.due((time - last).toFloat(), fps)) continue
            last = time; drawn++
            time += gate.restMs(fps) / 1000.0
        }
        return drawn to asked
    }

    @Test
    fun aFastFrameClockIsOnlyAskedForTheFramesTheScreenShows() {
        for ((clock, fps) in listOf(240 to 60, 240 to 240, 240 to 144, 144 to 60, 120 to 60, 60 to 60, 240 to 30, 60 to 30, 144 to 144)) {
            val (drawn, asked) = gate(clock, fps)
            assertTrue(drawn >= fps * 10 - 10, "$clock Hz clock, $fps wanted: $drawn drawn in ten seconds")
            assertTrue(drawn < fps * 10 * 1.9, "$clock Hz clock, $fps wanted: $drawn drawn in ten seconds")
            assertTrue(asked <= drawn * 1.05 + 5, "$clock Hz clock, $fps wanted: $asked asked for, $drawn drawn")
        }
    }

    @Test
    fun aSlowStartDoesNotLeaveAQuickDeviceAskingTooSoon() {
        // Measured on a quick computer with low hardware mode on: about three drawings of the window for each step of the goose. The first
        // frames of a page come late, and the wait for a frame that was due used to include the frames this loop had asked for too soon.
        for ((clock, fps) in listOf(240 to 30, 240 to 60, 240 to 15, 120 to 30)) {
            val gate = FrameGate(); val tick = 1.0 / clock
            var time = 0.0; var last = 0.0; var steps = 0; var drawn = 0; var asked = 0
            while (time < 12.0) {
                time += gate.restMs(fps) / 1000.0
                val from = time
                var first = true
                do {
                    time = if (steps < 12) time + .02 else (kotlin.math.floor(time / tick + 1e-6) + 1) * tick
                    if (time >= 2.0) asked++
                    if (first) gate.came((time - from).toFloat())
                    first = false
                } while (!gate.due((time - last).toFloat(), fps))
                last = time; steps++
                if (time >= 2.0) drawn++
            }
            assertTrue(drawn >= fps * 10 - 10, "$clock Hz clock, $fps wanted: $drawn drawn in ten seconds")
            assertTrue(asked <= drawn * 1.05 + 5, "$clock Hz clock, $fps wanted: $asked asked for, $drawn drawn")
        }
    }

    @Test
    fun aSlowDeviceGetsFewerFramesThenAStillGoose() {
        val keeper = PaceKeeper()
        fun run(shown: Float, seconds: Float) { var t = 0f; while (t < seconds) { keeper.frame(1 / shown, keeper.pace.fps); t += 1 / shown } }
        run(240f, 20f); run(58f, 20f); assertEquals(Pace.Best, keeper.pace)
        run(24f, 3f); assertEquals(Pace.Easy, keeper.pace)
        run(24f, 20f); assertEquals(Pace.Easy, keeper.pace)
        run(12f, 3f); assertEquals(Pace.Slow, keeper.pace)
        run(12f, 20f); assertTrue(!keeper.tooSlow)
        run(5f, 3.2f); assertTrue(keeper.tooSlow)
    }

    @Test
    fun aDeviceThatIsSlowToBringAFrameIsAskedSooner() {
        // Measured without a graphics card: a frame comes about 23 ms after it is asked for, though the clock once ticked at 60.
        for ((fps, least) in listOf(30 to 27, 15 to 14)) {
            val gate = FrameGate(); gate.due(1 / 60f, fps)
            var t = 0f; var last = 0f; var drawn = 0
            while (t < 10f) {
                t += gate.restMs(fps) / 1000f
                do { t += .023f; gate.came(.023f) } while (!gate.due(t - last, fps))
                last = t; drawn++
            }
            assertTrue(drawn in least * 10..fps * 11, "$fps wanted: ${drawn / 10f} a second")
        }
    }

    @Test
    fun lowHardwareModeCanBeForcedOnOrOff() {
        var low = LowHardware.On
        val keeper = PaceKeeper { low }
        fun run(shown: Float, seconds: Float) { var t = 0f; while (t < seconds) { keeper.frame(1 / shown, keeper.pace.fps); t += 1 / shown } }
        run(60f, 5f); assertEquals(Pace.Easy, keeper.pace); assertEquals(Pace.Slow.fps, keeper.idleFps); assertTrue(!keeper.slowed)
        low = LowHardware.Off
        run(8f, 20f); assertEquals(Pace.Best, keeper.pace); assertTrue(!keeper.tooSlow)
        low = LowHardware.Auto
        assertEquals(Pace.Best, keeper.pace); run(24f, 3f); assertEquals(Pace.Easy, keeper.pace); assertTrue(keeper.slowed)
        run(5f, 7f); assertTrue(keeper.tooSlow)
        low = LowHardware.Off; assertTrue(!keeper.tooSlow, "someone who turns it off gets the dance back")
        val store = MemorySettingsStore()
        assertEquals(LowHardware.Auto, GooseChoice(store).low)
        GooseChoice(store).low = LowHardware.On; assertEquals(LowHardware.On, GooseChoice(store).low)
    }

    @Test
    fun oneBadMomentOrAHiddenWindowChangesNothing() {
        val keeper = PaceKeeper()
        repeat(5) { repeat(90) { keeper.frame(1 / 60f, 60) }; repeat(20) { keeper.frame(1 / 20f, 60) }; repeat(120) { keeper.frame(1 / 60f, 60) }; keeper.frame(40f, 60) }
        assertEquals(Pace.Best, keeper.pace)
    }

    @Test
    fun aPressGoesThroughEveryDance() {
        assertEquals(TEMPO.keys, DANCES.toSet())
        assertEquals(DANCES.toSet(), LibraryTags.MUSIC.keys, "the library's kinds of music are the goose's dances")
        assertEquals(DANCES.size, generateSequence("pop") { nextDance(it) }.take(DANCES.size).toSet().size)
        assertTrue(DANCES.containsAll(EVERYDAY))
    }

    @Test
    fun theModeIsAutoUntilChangedAndIsRemembered() {
        val store = MemorySettingsStore()
        assertEquals(GooseMode.Auto, GooseChoice(store).mode)
        GooseChoice(store).mode = GooseMode.Off
        assertEquals(GooseMode.Off, GooseChoice(store).mode)
        assertNull(GooseChoice(store).music)
        GooseChoice(store).music = "metal"
        assertEquals("metal", GooseChoice(store).music)
        GooseChoice(store).music = null
        assertNull(GooseChoice(store).music)
    }
}
