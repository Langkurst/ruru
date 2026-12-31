package io.github.langkurst.ruru.ui.dance

import io.github.langkurst.ruru.app.eq.LibraryTags
import io.github.langkurst.ruru.app.settings.MemorySettingsStore
import io.github.langkurst.ruru.ui.res.Res
import kotlinx.coroutines.runBlocking
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The goose: its dances loop, its lists have room, its head stays out of it, and it goes away when told to. */
class GooseTest {
    private val model = GooseModel(runBlocking { Res.readBytes("files/night/goose.bin") })
    private val all = GOOSE_DANCES + LISTEN

    @Test
    fun everyDanceLoopsWithoutAJump() {
        val a = FloatArray(Pose.COUNT); val b = FloatArray(Pose.COUNT)
        for (d in all) {
            d.pose(d.beats - .002f, a); d.pose(0f, b)
            for (i in a.indices) assertTrue(abs(a[i] - b[i]) < .05f, "${d.id} place $i jumps from ${a[i]} to ${b[i]} where it starts again")
        }
    }

    @Test
    fun nothingTeleportsDuringADance() {
        val a = FloatArray(Pose.COUNT); val b = FloatArray(Pose.COUNT)
        for (d in all) {
            d.pose(0f, a)
            for (n in 1..d.beats * 100) {
                d.pose(n / 100f, b)
                for (i in a.indices) assertTrue(abs(a[i] - b[i]) < .14f, "${d.id} place $i jumps at beat ${n / 100f}")
                b.copyInto(a)
            }
        }
    }

    @Test
    fun theFaceHasNothingToDoWithIt() {
        val p = FloatArray(Pose.COUNT)
        for (d in all) for (n in 0..d.beats * 8) {
            d.pose(n / 8f, p)
            for (i in Pose.HEAD_X..Pose.HEAD_TURN) assertEquals(0f, p[i], "${d.id} moves the head")
        }
    }

    @Test
    fun everyPoseFitsInItsLists() {
        val p = FloatArray(Pose.COUNT); val mesh = model.mesh()
        assertTrue(model.triangles in 2_500..4_000)
        for (d in all) for (n in 0 until d.beats * 4) {
            d.pose(n / 4f, p); model.draw(p, 100f, mesh)
            assertTrue(mesh.indices in 3_000..mesh.index.size && mesh.vertices * 2 <= mesh.pos.size)
            for (i in 0 until mesh.vertices * 2) assertTrue(mesh.pos[i].isFinite() && abs(mesh.pos[i]) < 420f, "${d.id} at ${n / 4f}")
        }
    }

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

    @Test
    fun inAutoItMostlyListens() {
        val d = GooseDancer(); var moves = 0; var frames = 0
        repeat(60 * 90) { d.step(1 / 60f, Act(music = true, dance = "disco")); frames++; if (d.move == "disco") moves++ }
        assertTrue(moves > 0 && moves < frames / 4, "$moves of $frames")
        d.step(1 / 60f, Act(music = true)); assertEquals(LISTEN.id, d.move)
        d.step(1 / 60f, Act(music = true, dance = "metal", full = true)); assertEquals("metal", d.move)
        d.step(1 / 60f, Act(asleep = true)); assertEquals(GooseDancer.ASLEEP, d.move)
    }

    @Test
    fun oneMoveMeltsIntoTheNext() {
        val d = GooseDancer(); var before = FloatArray(0)
        val acts = listOf(Act(true, "house", true), Act(true, "metal", true), Act(), Act(true, "hardstyle", true, calm = true), Act(asleep = true), Act(true, "disco", true, aware = true), Act(true))
        for (act in acts) repeat(90) {
            d.step(1 / 60f, act)
            if (before.isNotEmpty()) for (i in before.indices) assertTrue(abs(d.pose[i] - before[i]) < .34f, "place $i jumps at $act")
            before = d.pose.copyOf()
        }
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
        assertEquals(GOOSE_DANCES.map { it.id }.toSet(), DANCES.toSet())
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
