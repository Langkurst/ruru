package io.github.langkurst.ruru.ui.dance

import io.github.langkurst.ruru.ui.res.Res
import kotlinx.coroutines.runBlocking
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The dances as the app reads them, and the model's lists: every pose must fit in the room set aside for it. */
class RuruDancesTest {
    private val dances = RuruDances(runBlocking { Res.readBytes("files/night/ruru.bin") })

    @Test
    fun everyDanceIsThereAndLoopsWithoutAJump() {
        assertEquals(33, dances.all.size)
        val a = FloatArray(Joint.COUNT); val b = FloatArray(Joint.COUNT)
        for (d in dances.all.values) {
            d.pose(d.beats - .001f, a); d.pose(d.beats.toFloat(), b)
            for (i in a.indices) {
                var gap = abs(a[i] - b[i])
                if (i == Joint.YAW) gap = abs(gap - 360 * kotlin.math.round(gap / 360))
                assertTrue(gap < 1f, "${d.id} joint $i jumps by $gap where it starts again")
            }
        }
    }

    @Test
    fun everyPoseFitsInItsLists() {
        val p = FloatArray(Joint.COUNT)
        for (coat in Coat.entries) {
            val model = RuruModel(dances.light, coat, 64); val mesh = model.mesh()
            for (d in dances.all.values) {
                var beat = 0f
                while (beat < d.beats) {
                    d.pose(beat, p); model.step(p, .016f); model.draw(p, 300f, 500f, 100f, mesh)
                    assertTrue(mesh.vertices > 5_000 && mesh.vertices < 65_536)
                    for (i in 0 until mesh.vertices * 2) assertTrue(mesh.pos[i].isFinite(), "${d.id} at $beat")
                    beat += .5f
                }
            }
        }
    }

    @Test
    fun genresAreReadTheWayPlayersWriteThem() {
        val said = mapOf(
            "Drum & Bass" to "dnb", "Drum and Bass" to "dnb", "DnB" to "dnb", "Jungle" to "dnb", "Hardstyle" to "hardstyle", "Melbourne Shuffle" to "shuffle",
            "Hip-Hop/Rap" to "hiphop", "R&B/Soul" to "rnb", "Rap" to "hiphop", "Trap" to "trap", "Tech House" to "house", "Techno" to "techno",
            "Alternative" to "rock", "Indie Pop" to "rock", "K-Pop" to "kpop", "Pop" to "pop", "Heavy Metal" to "metal", "Post-Punk" to "punk",
            "Dance" to "edm", "Electronic" to "edm", "UK Garage" to "garage", "Lo-Fi Beats" to "lofi", "Classical" to "classical", "Latin" to "salsa",
            "Reggaeton" to "reggaeton", "Reggae" to "reggae", "Ska" to "ska", "Country" to "country", "Dubstep" to "dubstep", "Celtic" to "irish",
        )
        for ((words, dance) in said) assertEquals(dance, danceForGenre(words), words)
        for (nothing in listOf("", " ", "Podcast", "Other")) assertNull(danceForGenre(nothing), nothing)
    }

    @Test
    fun aSongWithoutAGenreKeepsItsDance() {
        for (song in listOf("a|b|c|d", "", "x")) { assertEquals(danceForSong(song), danceForSong(song)); assertNotNull(dances.all[danceForSong(song)]) }
        for (id in EVERYDAY) assertNotNull(dances.all[id], id)
    }

    @Test
    fun oneDanceMeltsIntoTheNext() {
        val d = RuruDancer(dances, kotlin.random.Random(1))
        var before = FloatArray(0)
        val acts = listOf(Act("shuffle"), Act("metal"), Act(null), Act("hardstyle", calm = true), Act(asleep = true), Act("disco", aware = true))
        for (act in acts) repeat(90) {
            d.step(1 / 60f, act)
            if (before.isNotEmpty()) for (j in intArrayOf(Joint.RX, Joint.HOP, Joint.LEG)) assertTrue(abs(d.pose[j] - before[j]) < .16f, "joint $j jumps at $act")
            before = d.pose.copyOf()
        }
    }

    @Test
    fun aSlowDeviceGetsLessFurThenFewerFramesThenAStillRuru() {
        val keeper = PaceKeeper()
        fun run(shown: Float, seconds: Float) { var t = 0f; while (t < seconds) { keeper.frame(1 / shown, keeper.pace.fps); t += 1 / shown } }
        run(58f, 20f); assertEquals(Pace.Best, keeper.pace)
        run(24f, 3f); assertEquals(Pace.Lighter, keeper.pace)
        run(24f, 3f); assertEquals(Pace.Easy, keeper.pace)
        run(24f, 20f); assertEquals(Pace.Easy, keeper.pace)
        run(12f, 3f); assertEquals(Pace.Slow, keeper.pace)
        run(12f, 20f); assertTrue(!keeper.tooSlow)
        run(5f, 3.2f); assertTrue(keeper.tooSlow)
    }

    @Test
    fun oneBadMomentOrAHiddenWindowChangesNothing() {
        val keeper = PaceKeeper()
        repeat(5) { repeat(90) { keeper.frame(1 / 60f, 60) }; repeat(20) { keeper.frame(1 / 20f, 60) }; repeat(120) { keeper.frame(1 / 60f, 60) }; keeper.frame(40f, 60) }
        assertEquals(Pace.Best, keeper.pace)
    }

    @Test
    fun aPressGoesThroughEveryDance() {
        assertEquals(dances.all.keys - RuruDancer.IDLE, DANCES.toSet())
        assertEquals(32, generateSequence("pop") { nextDance(it) }.take(32).toSet().size)
    }

    @Test
    fun theSwitchesAreOnUntilTurnedOffAndAreRemembered() {
        val store = io.github.langkurst.ruru.app.settings.MemorySettingsStore()
        val moves = RuruMoves(store)
        assertTrue(moves.dance && moves.idle)
        moves.dance = false
        assertTrue(!RuruMoves(store).dance && RuruMoves(store).idle)
    }
}
