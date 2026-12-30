package io.github.langkurst.ruru.ui

import io.github.langkurst.ruru.app.Phase
import io.github.langkurst.ruru.core.ListeningMode
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** The owl's motion spec (docs/DESIGN.md, "Wubwob the owl") as numbers: each mood and each reaction at chosen times. No drawing here. */
class OwlPoseTest {
    private fun near(expected: Float, actual: Float, tol: Float = 0.002f, what: String = "") =
        assertTrue(abs(expected - actual) <= tol, "$what expected $expected but was $actual")

    private val moods = OwlMood.entries
    private val reactions = OwlReaction.entries

    @Test
    fun `awake is open eyed with brows at minus 4 and the headphones on`() {
        val p = owlPose(OwlMood.Awake, 0)
        assertEquals(1f, p.eyesOpen); assertEquals(0f, p.eyesClosed)
        assertEquals(-4f, p.browLeft); assertEquals(-4f, p.browRight)
        assertEquals(1f, p.headphones); assertEquals(0f, p.lidRight)
    }

    @Test
    fun `blinks come 3800 to 5200 ms apart and take 110 to close and 140 to open`() {
        val starts = (0 until 40).map { blinkStartMs(it) }
        assertEquals(blinkGapMs(0).toLong(), starts[0], "the first blink comes one gap after the start")
        for (n in 1 until starts.size) {
            val gap = starts[n] - starts[n - 1]
            assertTrue(gap in 3800L..5200L, "gap $n was $gap")
        }
        assertTrue((0 until 64).map { blinkGapMs(it) }.toSet().size > 3, "the gaps vary, so the blink does not tick")
        for (s in starts) {
            near(0f, blinkAt(s), what = "start")
            near(1f, blinkAt(s + 110), what = "shut")
            near(0.5f, blinkAt(s + 55), what = "closing")
            near(0.5f, blinkAt(s + 110 + 70), what = "opening")
            near(0f, blinkAt(s + 250), what = "open again")
        }
        assertEquals(0f, blinkAt(0)); assertEquals(0f, blinkAt(starts[0] - 1))
        assertEquals(1f, owlPose(OwlMood.Awake, starts[3] + 110).blink)
        assertEquals(0f, owlPose(OwlMood.Awake, starts[3] + 1000).blink)
    }

    @Test
    fun `shut-eyed moods never blink and a hand-asked blink shuts open eyes`() {
        val s = blinkStartMs(2)
        for (m in listOf(OwlMood.Quiet, OwlMood.Sleeping, OwlMood.Asleep)) assertEquals(0f, owlPose(m, s + 110).blink, "$m")
        assertEquals(1f, owlPose(OwlMood.Awake, 100, forcedBlinkMs = 110).blink)
        assertEquals(0f, owlPose(OwlMood.Awake, 100, forcedBlinkMs = 400).blink)
    }

    @Test
    fun `quiet has shut eyes, brows at 2 and breathes up to 1_02 over 3200`() {
        val p = owlPose(OwlMood.Quiet, 0)
        assertEquals(1f, p.eyesClosed); assertEquals(0f, p.eyesOpen); assertEquals(2f, p.browLeft)
        near(1f, p.squashY, what = "start")
        near(1.02f, owlPose(OwlMood.Quiet, 3200).squashY, what = "top of the breath")
        near(1.01f, owlPose(OwlMood.Quiet, 1600).squashY, what = "half way")
        near(1f, owlPose(OwlMood.Quiet, 6400).squashY, what = "back down")
    }

    @Test
    fun `aware looks 0, -1, 0, plus 1 with holds of 1400 and moves of 260`() {
        near(0f, owlPose(OwlMood.Aware, 0).gazeX, what = "t=0")
        near(0f, owlPose(OwlMood.Aware, 1400).gazeX, what = "end of the first hold")
        near(-1f, owlPose(OwlMood.Aware, 2000).gazeX, what = "looking left")
        near(-1f, owlPose(OwlMood.Aware, 1660).gazeX, what = "arrived left")
        near(0f, owlPose(OwlMood.Aware, 4000).gazeX, what = "back to the middle")
        near(1f, owlPose(OwlMood.Aware, 5500).gazeX, what = "looking right")
        val mid = owlPose(OwlMood.Aware, 1400 + 60).gazeX
        assertTrue(mid < -0.3f && mid > -1f, "ease-out is well on its way 60 ms into the move: $mid")
        // The right brow lifts 6 while looking right, and only then.
        near(-6f, owlPose(OwlMood.Aware, 5500).browRight, what = "brow while looking right")
        near(0f, owlPose(OwlMood.Aware, 2000).browRight, what = "brow while looking left")
        val p = owlPose(OwlMood.Aware, 2000)
        assertEquals(-14f, p.browLeft); assertEquals(1f, p.lidRight); assertEquals(0f, p.lidLeft)
    }

    @Test
    fun `immersion bobs at 100 bpm with a tilt that swings between minus 3 and plus 3`() {
        val a = owlPose(OwlMood.Immersion, 0)
        near(0f, a.bodyY, what = "bodyY on the beat"); near(-3f, a.tilt, 0.01f, "tilt on beat 0"); near(1f, a.dotAlpha)
        val b = owlPose(OwlMood.Immersion, 300)
        near(-0.03f, b.bodyY, what = "top of the bob"); near(0.6f, b.dotAlpha, what = "dots pulse down")
        val c = owlPose(OwlMood.Immersion, 600)
        near(0f, c.bodyY, what = "bodyY back"); near(3f, c.tilt, 0.01f, "tilt on beat 1"); near(1f, c.dotAlpha)
        near(-3f, owlPose(OwlMood.Immersion, 1200).tilt, 0.01f, "tilt on beat 2")
        assertEquals(0.3f, b.lidLeft); assertEquals(0.3f, b.lidRight); assertEquals(1f, b.eyesOpen)
    }

    @Test
    fun `sleeping has the headphones off, shut eyes, breathing over 4000 and z marks that rise and fade`() {
        val p = owlPose(OwlMood.Sleeping, 0)
        assertEquals(0f, p.headphones); assertEquals(1f, p.eyesClosed)
        near(1.02f, owlPose(OwlMood.Sleeping, 4000).squashY, what = "breath")
        assertEquals(listOf(0f, 0.5f), p.zAges)
        assertEquals(listOf(0f, 0.5f), owlPose(OwlMood.Sleeping, 2400).zAges, "a new z every 2400")
        near(0.25f, owlPose(OwlMood.Sleeping, 1200).zAges[0], what = "rising")
        // A z lives for two periods: 4800 ms in all.
        near(1f, owlPose(OwlMood.Sleeping, 2399).zAges[1], 0.001f)
    }

    @Test
    fun `asleep keeps the headphones on and otherwise sleeps like sleeping`() {
        val a = owlPose(OwlMood.Asleep, 1234)
        val s = owlPose(OwlMood.Sleeping, 1234)
        assertEquals(1f, a.headphones)
        assertEquals(s.copy(headphones = 1f), a)
    }

    @Test
    fun `searching sweeps the gaze from -1 to 1 over 1600 with a tilt of minus 5 to plus 5`() {
        near(-1f, owlPose(OwlMood.Searching, 0).gazeX); near(-5f, owlPose(OwlMood.Searching, 0).tilt, 0.01f)
        near(0f, owlPose(OwlMood.Searching, 800).gazeX); near(0f, owlPose(OwlMood.Searching, 800).tilt, 0.01f)
        near(1f, owlPose(OwlMood.Searching, 1600).gazeX); near(5f, owlPose(OwlMood.Searching, 1600).tilt, 0.01f)
        near(-1f, owlPose(OwlMood.Searching, 3200).gazeX)
    }

    @Test
    fun `hop rises in 90 ms, lands with a squash of 0_92 and 1_05 for 120 ms, springs, and ends`() {
        val base = owlPose(OwlMood.Awake, 10_000)
        near(0f, owlPose(OwlMood.Awake, 10_000, OwlReaction.Hop, 0).bodyY - base.bodyY, what = "start")
        assertTrue(owlPose(OwlMood.Awake, 10_000, OwlReaction.Hop, 45).bodyY < -0.03f, "on its way up")
        near(-0.14f, owlPose(OwlMood.Awake, 10_000, OwlReaction.Hop, 90).bodyY, what = "top")
        val landing = owlPose(OwlMood.Awake, 10_000, OwlReaction.Hop, 150)
        near(0.92f, landing.squashY, what = "squash y"); near(1.05f, landing.squashX, what = "squash x")
        near(1f, owlPose(OwlMood.Awake, 10_000, OwlReaction.Hop, 215).squashY, 0.01f, "squash over after 120 ms")
        assertTrue((90L..700L step 5).any { owlPose(OwlMood.Awake, 10_000, OwlReaction.Hop, it).bodyY > 0.002f }, "the spring overshoots below the ground line")
        assertTrue(abs(owlPose(OwlMood.Awake, 10_000, OwlReaction.Hop, 650).bodyY) < 0.001f, "settled before it ends")
    }

    @Test
    fun `squint is happy eyes at 70 percent height with blush 0_6 for 600 ms`() {
        val p = owlPose(OwlMood.Awake, 10_000, OwlReaction.Squint, 300)
        assertEquals(1f, p.eyesHappy); assertEquals(0f, p.eyesOpen); near(0.7f, p.happyHeight); near(0.6f, p.blush)
        assertEquals(0f, owlPose(OwlMood.Awake, 10_000, OwlReaction.Squint, 0).eyesHappy, "starts from the mood")
        val half = owlPose(OwlMood.Awake, 10_000, OwlReaction.Squint, 90).eyesHappy
        assertTrue(half > 0.1f && half < 0.9f, "the eyes cross over in 180 ms: $half")
        assertTrue(owlPose(OwlMood.Awake, 10_000, OwlReaction.Squint, 599).eyesHappy < 0.1f, "and cross back at the end")
    }

    @Test
    fun `nod tilts 0, 6, 0, 4, 0 over 520 ms`() {
        fun tilt(rt: Long) = owlPose(OwlMood.Awake, 10_000, OwlReaction.Nod, rt).tilt
        near(0f, tilt(0), 0.01f); near(6f, tilt(130), 0.01f); near(0f, tilt(260), 0.01f); near(4f, tilt(390), 0.01f); near(0f, tilt(519), 0.05f)
    }

    @Test
    fun `every reaction ends and the owl is back in its mood`() {
        for (m in moods) for (r in reactions) {
            val t = 20_000L
            assertEquals(owlPose(m, t), owlPose(m, t, r, r.durationMs.toLong()), "$m after $r")
            assertEquals(owlPose(m, t), owlPose(m, t, r, r.durationMs + 1_000L), "$m long after $r")
            assertEquals(owlPose(m, t), owlPose(m, t, r, -5), "$m before $r began")
        }
        assertNotEquals(owlPose(OwlMood.Awake, 20_000), owlPose(OwlMood.Awake, 20_000, OwlReaction.Nod, 130), "a nod changes the pose while it runs")
    }

    @Test
    fun `reduced motion is the still pose and ignores reactions and blinks`() {
        for (m in moods) for (t in listOf(0L, 777L, 5_000L, 123_456L)) {
            assertEquals(stillPose(m), owlPose(m, t, reducedMotion = true), "$m at $t")
            for (r in reactions) assertEquals(stillPose(m), owlPose(m, t, r, 100, reducedMotion = true, forcedBlinkMs = 10), "$m $r at $t")
        }
        assertEquals(0f, owlPose(OwlMood.Awake, blinkStartMs(0) + 110, reducedMotion = true).blink)
    }

    @Test
    fun `a change of mood crosses over in 180 ms`() {
        val a = stillPose(OwlMood.Awake); val b = stillPose(OwlMood.Quiet)
        assertEquals(a, blendPoses(a, b, 0f)); assertEquals(b, blendPoses(a, b, 1f))
        near(0.5f, blendPoses(a, b, 0.5f).eyesOpen, what = "half way")
        near(0f, moodCrossing(0)); near(1f, moodCrossing(180)); near(1f, moodCrossing(400)); near(0.5f, moodCrossing(90))
    }

    @Test
    fun `an owl that says it holds still draws one picture until the time it gave`() {
        for (mood in OwlMood.entries) {
            var t = 0L
            var rested = 0L
            while (t < 60_000) {
                val still = moodStillForMs(mood, t)
                if (still <= 0L) { t += 7; continue }
                val now = owlPose(mood, t)
                for (later in longArrayOf(1, still / 2, still - 1)) if (later in 1 until still) assertEquals(now, owlPose(mood, t + later), "$mood at $t, $later ms on")
                rested += still
                t += still
            }
            if (mood == OwlMood.Awake) assertTrue(rested > 55_000, "a plain owl rested only $rested of 60000 ms")
        }
    }

    // ---- which mood the app shows

    private fun mode(i: Int, name: String, preset: Boolean = true) = ListeningMode(i, name, preset, isEditable = !preset, isConfigured = true)
    private val modes = listOf(mode(0, "Quiet"), mode(1, "Aware"), mode(2, "Immersion"), mode(3, "Cinema"), mode(4, "Quiet", preset = false))

    @Test
    fun `the device owl follows the phase and the listening mode`() {
        assertEquals(OwlMood.Searching, owlMoodFor(Phase.Starting, emptyList(), null))
        assertEquals(OwlMood.Searching, owlMoodFor(Phase.Connecting("QC"), emptyList(), null))
        assertEquals(OwlMood.Sleeping, owlMoodFor(Phase.NoHeadset(null), emptyList(), null))
        assertEquals(OwlMood.Sleeping, owlMoodFor(Phase.Unsupported, emptyList(), null))
        assertEquals(OwlMood.Quiet, owlMoodFor(Phase.Connected, modes, 0))
        assertEquals(OwlMood.Aware, owlMoodFor(Phase.Connected, modes, 1))
        assertEquals(OwlMood.Immersion, owlMoodFor(Phase.Connected, modes, 2))
        assertEquals(OwlMood.Awake, owlMoodFor(Phase.Connected, modes, 3), "any other mode is the plain owl")
        assertEquals(OwlMood.Awake, owlMoodFor(Phase.Connected, modes, 4), "a custom mode called Quiet is not Quiet")
        assertEquals(OwlMood.Awake, owlMoodFor(Phase.Connected, modes, null))
    }

    @Test
    fun quietRestsBetweenStepsOfItsBreath() {
        val clock = OwlClock(OwlMood.Quiet)
        clock.time = 5_000
        assertEquals(BREATH_STEP_MS, clock.restMs())
        // At the size by the headphones' name (34 dp, drawn at up to twice that) no step may show: well under a pixel.
        for (t in 0L..12_000L step 40) {
            val a = owlPose(OwlMood.Quiet, t).squashY
            val b = owlPose(OwlMood.Quiet, t + BREATH_STEP_MS).squashY
            assertTrue(kotlin.math.abs(a - b) * 68f < .15f, "step at $t")
        }
        clock.start(OwlReaction.Hop)
        assertEquals(0L, clock.restMs())
    }
}
