package io.github.langkurst.ruru.ui.dance

import io.github.langkurst.ruru.ui.res.Res
import kotlinx.coroutines.runBlocking
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Gorbert's files, read by the app, give the goose that art's packer made. */
class GorbertTest {
    private fun file(name: String) = runBlocking { Res.readBytes("files/night/$name") }
    private val look = GorbertLook(file("gorbert-disco.look"))
    private val disco = GorbertDance(file("disco.dance"))
    private val nodOff = GorbertDance(file("nod-off.dance"))
    private val model = GorbertModel(look, 768, 768)
    private val mesh = model.mesh()
    private val bones = FloatArray(look.bones * 12)

    /** The packer's own corners at the first and the middle frame, written beside each dance and kept out of the app. */
    private fun packed(name: String): FloatArray {
        val bytes = javaClass.getResourceAsStream("/gorbert/$name.check")!!.readBytes()
        return FloatArray(bytes.size / 4).also { ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(it) }
    }

    @Test
    fun theFilesGiveTheGooseThatWasPacked() {
        assertTrue(look.triangles in 2500..4000, "${look.triangles} triangles")
        for ((name, dance) in listOf("disco" to disco, "nod-off" to nodOff)) {
            assertEquals(look.bones, dance.bones)
            val want = packed(name)
            assertEquals(look.corners * 3 * 2, want.size)
            var furthest = 0f
            for ((slot, frame) in listOf(0, dance.frames / 2).withIndex()) {
                dance.pose(frame.toFloat(), bones); model.draw(bones, 100f, mesh)
                for (i in 0 until look.corners * 3) furthest = maxOf(furthest, abs(model.placeOf(i) - want[slot * look.corners * 3 + i]))
            }
            assertTrue(furthest < .002f, "$name is $furthest from the packer's")
        }
    }

    @Test
    fun theDanceJoinsAndNothingJumpsBetweenFrames() {
        assertTrue(disco.loops && !nodOff.loops)
        val before = FloatArray(look.corners * 3)
        var step = 0f; var join = 0f
        for (i in 0..disco.frames * 4) {
            disco.pose(i / 4f, bones); model.draw(bones, 100f, mesh)
            if (i > 0) for (c in before.indices) { val d = abs(model.placeOf(c) - before[c]); if (i > disco.frames * 4 - 4) join = maxOf(join, d) else step = maxOf(step, d) }
            for (c in before.indices) { val v = model.placeOf(c); assertTrue(v.isFinite() && abs(v) < 4.2f, "corner out of reach at frame ${i / 4f}"); before[c] = v }
        }
        assertTrue(join <= step * 1.05f, "the join moves $join, the rest at most $step")
    }

    @Test
    fun everyFrameIsAListThePainterCanDraw() {
        for (at in listOf(0f, 17.5f, 96f, 191.9f)) {
            disco.pose(at, bones); model.draw(bones, 120f, mesh)
            // His own points come first, then two more for each soft edge, which fade to nothing.
            val soft = mesh.vertices - look.points
            assertTrue(soft in 200..6000 && soft % 2 == 0, "$soft points of soft edge at frame $at")
            assertTrue(mesh.indices - soft * 3 in 2000 * 3..look.triangles * 3, "${(mesh.indices - soft * 3) / 3} triangles face us at frame $at")
            for (i in 0 until mesh.indices) assertTrue((mesh.index[i].toInt() and 0xFFFF) < mesh.vertices)
            for (p in 0 until mesh.vertices) {
                assertTrue(mesh.uv[p * 2] in 0f..768f && mesh.uv[p * 2 + 1] in 0f..768f)
                assertEquals(if (p < look.points) 0xFF else 0, mesh.color[p] ushr 24)
                assertTrue(mesh.pos[p * 2].isFinite() && mesh.pos[p * 2 + 1].isFinite())
            }
        }
        // He stands on the floor, about 3.2 units tall, and the top of his head is above the dial's middle.
        nodOff.pose(0f, bones); model.draw(bones, 100f, mesh)
        var top = 0f; var bottom = 0f
        for (p in 0 until look.points) { top = minOf(top, mesh.pos[p * 2 + 1]); bottom = maxOf(bottom, mesh.pos[p * 2 + 1]) }
        assertTrue(top in -360f..-280f, "top of the head at $top")
        assertTrue(bottom in -20f..30f, "feet at $bottom")
        assertTrue(abs(model.lean) < .3f && model.lift < .2f, "standing: lean ${model.lean}, lift ${model.lift}")
    }

    @Test
    fun inAutoHeMostlyStandsAndDancesNowAndThen() {
        val before = FloatArray(look.corners * 3)
        /** The furthest any corner moves in a sixtieth of a second over [seconds], and how many of those frames he danced. */
        fun watch(seconds: Int, act: Act): Pair<Float, Int> {
            val dancer = GorbertDancer(disco, nodOff); var furthest = 0f; var dancing = 0
            repeat(60 * seconds) { frame ->
                dancer.step(1 / 60f, act)
                if (dancer.move == GorbertDancer.DANCE) dancing++
                model.draw(dancer.pose, 100f, mesh)
                for (c in before.indices) { val v = model.placeOf(c); if (frame > 30) furthest = maxOf(furthest, abs(v - before[c])); before[c] = v }
            }
            return furthest to dancing
        }
        val (whole, _) = watch(20, Act(music = true, dance = "disco", full = true))
        val (auto, dancing) = watch(60, Act(music = true, dance = "disco"))
        assertTrue(dancing > 0 && dancing < 60 * 60 / 4, "$dancing of ${60 * 60}")
        // Starting and stopping melt into standing: nothing moves further in one frame than it does in the dance itself.
        assertTrue(auto <= whole * 1.1f, "a corner moves $auto in one frame, in the dance itself $whole")
        // A fast dance is done at half its beat, so he never has to rush.
        assertTrue(TEMPO.keys == DANCES.toSet() && TEMPO.values.all { it in 60..200 })
    }

    @Test
    fun heStandsDancesToMusicAndNodsOffOnce() {
        val dancer = GorbertDancer(disco, nodOff)
        val standing = FloatArray(look.bones * 12).also { nodOff.pose(0f, it) }
        fun run(seconds: Float, act: Act) { var t = 0f; while (t < seconds) { dancer.step(1 / 60f, act); t += 1 / 60f } }
        fun far(from: FloatArray) = dancer.pose.indices.maxOf { abs(dancer.pose[it] - from[it]) }
        run(2f, Act()); assertEquals(GorbertDancer.STAND, dancer.move); assertTrue(far(standing) < 1e-4f)
        // Music with no dance to go by: he stands, as the old goose listened.
        run(2f, Act(music = true)); assertEquals(GorbertDancer.STAND, dancer.move)
        run(3f, Act(music = true, dance = DANCES.first(), full = true)); assertEquals(GorbertDancer.DANCE, dancer.move); assertTrue(far(standing) > .05f)
        // Asleep: the nod-off plays once and he stays as its last frame.
        val last = FloatArray(look.bones * 12).also { nodOff.pose(nodOff.frames - 1f, it) }
        run(nodOff.frames / nodOff.fps + 1f, Act(asleep = true)); assertEquals(GorbertDancer.ASLEEP, dancer.move); assertTrue(far(last) < 1e-4f)
        run(5f, Act(asleep = true)); assertTrue(far(last) < 1e-4f)
        // One move melts into the next: no bone jumps from one frame to the next.
        val before = dancer.pose.copyOf()
        dancer.step(1 / 60f, Act()); assertTrue(far(before) < .2f, "waking jumps ${far(before)}")
        // Opened on someone already asleep, or with reduced motion: asleep at once, not nodding off again.
        val late = GorbertDancer(disco, nodOff); late.still(Act(asleep = true))
        assertTrue(late.pose.indices.maxOf { abs(late.pose[it] - last[it]) } < 1e-4f)
    }}
