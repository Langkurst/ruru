package io.github.langkurst.ruru.ui.dance

import io.github.langkurst.ruru.ui.res.Res
import androidx.compose.ui.graphics.asComposeCanvas
import kotlinx.coroutines.runBlocking
import org.jetbrains.compose.resources.decodeToImageBitmap
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Surface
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
    private val standing = GorbertDance(file("standing.dance"))
    private val listening = GorbertDance(file("listening.dance"))
    private val sleeping = GorbertDance(file("sleeping.dance"))
    private val moves = GorbertMoves(standing, listening, disco, nodOff, sleeping)
    private val named = listOf("disco" to disco, "nod-off" to nodOff, "standing" to standing, "listening" to listening, "sleeping" to sleeping)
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
        assertTrue(look.triangles in 2500..8500, "${look.triangles} triangles")
        for ((name, dance) in named) {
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

    /** A triangle's corner is a 16 bit number, so his points and the soft edges together must stay under 65,536 in every frame. */
    @Test
    fun aFrameWithItsSoftEdgesFitsTheList() {
        var most = 0
        for ((_, dance) in named) for (i in 0 until dance.frames) {
            dance.pose(i.toFloat(), bones); model.draw(bones, 100f, mesh)
            most = maxOf(most, mesh.vertices)
            assertTrue(mesh.indices % 3 == 0 && mesh.indices <= mesh.index.size)
        }
        assertTrue(most < 65536 && most > look.points, "$most points")
    }

    /** Made at twice the size and shown at half, he stands in the same place as when he is made at the size on show. */
    @Test
    fun twiceTheSizeShownAtHalfLandsWhereTheSmallOneDoes() {
        val picture = file("gorbert.webp").decodeToImageBitmap()
        val pixels = IntArray(picture.width * picture.height); picture.readPixels(pixels)
        val painter = meshPainter(pixels, picture.width, picture.height)
        assertTrue(painter.doubles)
        val model = GorbertModel(look, picture.width, picture.height); val list = model.mesh()
        /** Left, top, right and bottom of what was painted, and how many dots are not fully solid or clear. */
        fun painted(twice: Boolean): IntArray {
            val surface = Surface.makeRasterN32Premul(300, 400)
            surface.canvas.translate(150f, 368f)
            disco.pose(40f, bones); model.draw(bones, if (twice) 190f else 95f, list, fine = false)
            if (twice) surface.canvas.scale(.5f, .5f)
            painter.paint(surface.canvas.asComposeCanvas(), list, if (twice) .5f else 1f)
            val map = Bitmap().also { it.allocN32Pixels(300, 400); surface.readPixels(it, 0, 0) }
            val box = intArrayOf(300, 400, 0, 0, 0)
            for (y in 0 until 400) for (x in 0 until 300) {
                val a = map.getColor(x, y) ushr 24
                if (a > 127) { box[0] = minOf(box[0], x); box[1] = minOf(box[1], y); box[2] = maxOf(box[2], x); box[3] = maxOf(box[3], y) }
                if (a in 8..247) box[4]++
            }
            return box
        }
        val small = painted(false); val twice = painted(true)
        for (i in 0..3) assertTrue(abs(small[i] - twice[i]) <= 2, "side $i is at ${small[i]} small and ${twice[i]} made twice the size")
        assertTrue(small[2] - small[0] in 150..290 && small[3] - small[1] in 250..390, "he is ${small[2] - small[0]} by ${small[3] - small[1]}")
        // Shrinking smooths the edges inside him too, so more dots end up between solid and clear.
        assertTrue(twice[4] > small[4], "${twice[4]} soft dots made twice the size, ${small[4]} small")
    }

    @Test
    fun aCutOutPictureGetsASoftRimAndSolidDotsStayAsTheyWere() {
        val solid = 0xFF204060.toInt()
        // Three by three with the middle column solid.
        val cut = IntArray(9) { if (it % 3 == 1) solid else 0x00FFFFFF }
        val soft = softRim(cut, 3, 3)
        for (i in cut.indices) if (cut[i] ushr 24 == 255) assertEquals(cut[i], soft[i])
        val rim = soft[3]
        assertTrue((rim ushr 24) in 60..200, "the rim is ${rim ushr 24} solid")
        assertEquals(solid and 0xFFFFFF, rim and 0xFFFFFF)
        // A picture that already has half tones is not touched.
        val half = intArrayOf(0x80FFFFFF.toInt(), 0, solid, 0)
        assertTrue(softRim(half, 2, 2) === half)
    }

    @Test
    fun everyLoopJoinsAndNothingJumpsBetweenFrames() {
        assertTrue(!nodOff.loops)
        val before = FloatArray(look.corners * 3)
        for ((name, dance) in named) {
            var step = 0f; var join = 0f
            for (i in 0..dance.frames * 4) {
                dance.pose(i / 4f, bones); model.draw(bones, 100f, mesh)
                if (i > 0) for (c in before.indices) { val d = abs(model.placeOf(c) - before[c]); if (i > dance.frames * 4 - 4) join = maxOf(join, d) else step = maxOf(step, d) }
                for (c in before.indices) { val v = model.placeOf(c); assertTrue(v.isFinite() && abs(v) < 4.2f, "$name: corner out of reach at frame ${i / 4f}"); before[c] = v }
            }
            if (dance.loops) assertTrue(join <= step * 1.05f, "$name: the join moves $join, the rest at most $step") else assertTrue(dance === nodOff)
        }
        // Standing, nodding off, then sleeping: he gets from each to the next without any part of him moving faster than it does in the nod itself.
        fun furthest(seconds: Float, next: (Float) -> Unit): Float {
            var most = 0f
            repeat((seconds * 60).toInt()) { frame ->
                next(frame / 60f); model.draw(bones, 100f, mesh)
                for (c in before.indices) { val v = model.placeOf(c); if (frame > 0) most = maxOf(most, abs(v - before[c])); before[c] = v }
            }
            return most
        }
        val off = nodOff.frames / nodOff.fps
        val nod = furthest(off) { nodOff.pose(it * nodOff.fps, bones) }
        val dancer = GorbertDancer(moves); dancer.step(1f, Act())
        val whole = furthest(off + 3f) { dancer.step(1 / 60f, Act(asleep = true)); dancer.pose.copyInto(bones) }
        assertTrue(whole <= nod * 1.25f, "going to sleep a corner moves $whole in one frame, in the nod itself $nod")
    }

    @Test
    fun everyFrameIsAListThePainterCanDraw() {
        for (at in listOf(0f, 17.5f, 96f, 191.9f)) {
            disco.pose(at, bones); model.draw(bones, 120f, mesh)
            // His own points come first, then two more for each soft edge, which fade to nothing.
            val soft = mesh.vertices - look.points
            assertTrue(soft in 200..look.triangles * 3 && soft % 2 == 0, "$soft points of soft edge at frame $at")
            // A slow device gets the outline's soft edge only, which is far fewer.
            val plain = model.mesh().also { model.draw(bones, 120f, it, fine = false) }
            assertTrue(plain.vertices - look.points in 200 until soft / 2, "${plain.vertices - look.points} points of soft edge on a slow device, $soft on a quick one")
            model.draw(bones, 120f, mesh)
            assertTrue(mesh.indices - soft * 3 in 2000 * 3..look.triangles * 3, "${(mesh.indices - soft * 3) / 3} triangles face us at frame $at")
            for (i in 0 until mesh.indices) assertTrue((mesh.index[i].toInt() and 0xFFFF) < mesh.vertices)
            for (p in 0 until mesh.vertices) {
                assertTrue(mesh.uv[p * 2] in 0f..768f && mesh.uv[p * 2 + 1] in 0f..768f)
                assertEquals(if (p < look.points) 0xFF else 0, mesh.color[p] ushr 24)
                assertTrue(mesh.pos[p * 2].isFinite() && mesh.pos[p * 2 + 1].isFinite())
            }
        }
        // He stands on the floor, about 3.2 units tall, and the top of his head is above the dial's middle.
        standing.pose(0f, bones); model.draw(bones, 100f, mesh)
        var top = 0f; var bottom = 0f
        for (p in 0 until look.points) { top = minOf(top, mesh.pos[p * 2 + 1]); bottom = maxOf(bottom, mesh.pos[p * 2 + 1]) }
        assertTrue(top in -360f..-280f, "top of the head at $top")
        assertTrue(bottom in -20f..30f, "feet at $bottom")
        assertTrue(abs(model.lean) < .3f && model.lift < .2f, "standing: lean ${model.lean}, lift ${model.lift}")
    }

    @Test
    fun inAutoHeMostlyListensAndDancesNowAndThen() {
        val before = FloatArray(look.corners * 3)
        /** The furthest any corner moves in a sixtieth of a second over [seconds], and how many of those frames he danced. */
        fun watch(seconds: Int, act: Act): Pair<Float, Int> {
            val dancer = GorbertDancer(moves); var furthest = 0f; var dancing = 0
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
        // Starting and stopping melt into listening: nothing moves further in one frame than it does in the dance itself.
        assertTrue(auto <= whole * 1.1f, "a corner moves $auto in one frame, in the dance itself $whole")
        // A fast dance is done at half its beat, so he never has to rush.
        assertTrue(TEMPO.keys == DANCES.toSet() && TEMPO.values.all { it in 60..200 })
    }

    @Test
    fun heStandsListensDancesAndNodsOffOnce() {
        val dancer = GorbertDancer(moves)
        fun run(seconds: Float, act: Act) { repeat((seconds * 60).toInt()) { dancer.step(1 / 60f, act) } }
        fun far(from: FloatArray) = dancer.pose.indices.maxOf { abs(dancer.pose[it] - from[it]) }
        fun at(dance: GorbertDance, frame: Float) = FloatArray(look.bones * 12).also { dance.pose(frame, it) }
        // No music: the standing loop, by the clock.
        run(2f, Act()); assertEquals(GorbertDancer.STAND, dancer.move); assertTrue(far(at(standing, 2f * standing.fps)) < .01f)
        // Music with no dance to go by: he listens, as the old goose did.
        run(2f, Act(music = true)); assertEquals(GorbertDancer.LISTEN, dancer.move); assertTrue(far(at(listening, 2f * 2 * 12)) < .01f)
        run(3f, Act(music = true, dance = DANCES.first(), full = true)); assertEquals(GorbertDancer.DANCE, dancer.move)
        // Away: the nod-off plays once, then he sleeps, and goes on sleeping.
        val off = nodOff.frames / nodOff.fps
        run(1f, Act(asleep = true)); assertEquals(GorbertDancer.ASLEEP, dancer.move); assertTrue(far(at(nodOff, 1f * nodOff.fps)) < .02f, "a second in, he is a second into the nod")
        run(off - 1f + 2f, Act(asleep = true)); assertEquals(GorbertDancer.ASLEEP, dancer.move); assertTrue(far(at(sleeping, 2f * sleeping.fps)) < .02f)
        run(sleeping.frames / sleeping.fps, Act(asleep = true)); assertTrue(far(at(sleeping, 2f * sleeping.fps)) < .02f, "a whole loop later he is where he was")
        // One move melts into the next: he starts from the pose he was in.
        val before = dancer.pose.copyOf()
        dancer.step(1 / 60f, Act()); assertEquals(GorbertDancer.STAND, dancer.move); assertTrue(far(before) < .05f, "waking jumps ${far(before)}")
        run(GorbertDancer.MELT, Act()); assertTrue(far(at(standing, (GorbertDancer.MELT + 1 / 60f) * standing.fps)) < .02f, "the change is over after ${GorbertDancer.MELT} s")
        // Opened on someone already away, or with reduced motion: asleep at once, not nodding off again. Otherwise standing still.
        val late = GorbertDancer(moves); late.still(Act(asleep = true))
        assertTrue(late.pose.indices.maxOf { abs(late.pose[it] - at(sleeping, 0f)[it]) } < 1e-4f)
        late.still(Act(music = true, dance = "disco", full = true))
        assertTrue(late.pose.indices.maxOf { abs(late.pose[it] - at(standing, 0f)[it]) } < 1e-4f)
    }
}
