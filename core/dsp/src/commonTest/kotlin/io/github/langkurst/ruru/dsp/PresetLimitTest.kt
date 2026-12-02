package io.github.langkurst.ruru.dsp

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The most saved profiles one device keeps (50), and which one goes when it is full. */
class PresetLimitTest {
    private val sound = ProEqState(enabled = true, bands = listOf(ParametricBand(1000.0, 3.0, 1.0)))
    private val autoEq = "Preamp: -1.0 dB\nFilter 1: ON PK Fc 1000 Hz Gain 2.0 dB Q 1.00\n"

    /** A store with [n] saved presets "p1".."pn", the first saved being the one used longest ago. */
    private fun filled(n: Int): PresetStore {
        var s = PresetStore()
        for (i in 1..n) s = s.saveNew("p$i", sound).first.let { saved -> saved.touch("user-$i", i.toLong()) }
        return s
    }

    @Test
    fun `fifty is the limit and built-in presets do not count`() {
        assertEquals(50, PresetStore.MAX_SAVED)
        val empty = PresetStore()
        assertTrue(ProEqPreset.builtIn.isNotEmpty())
        assertEquals(0, empty.count)
        assertFalse(empty.isFull)
        assertEquals(49, filled(49).count)
        assertFalse(filled(49).isFull)
        assertTrue(filled(50).isFull)
        assertEquals(50, filled(50).count)
    }

    @Test
    fun `the preset used longest ago is the one that goes`() {
        val s = filled(50)
        assertEquals("p1", s.leastRecentlyUsed()?.name)
        // Playing p1 makes p2 the oldest.
        val played = s.touch("user-1", 1_000)
        assertEquals("p2", played.leastRecentlyUsed()?.name)
        assertNull(PresetStore().leastRecentlyUsed())
    }

    @Test
    fun `equal times go in the order they were saved`() {
        var s = PresetStore()
        repeat(3) { s = s.saveNew("same$it", sound).first }
        assertEquals("same0", s.leastRecentlyUsed()?.name)
    }

    @Test
    fun `saving into a full store drops the oldest and stays at fifty`() {
        val (next, added) = filled(50).saveNew("fresh", sound)
        assertEquals(50, next.count)
        assertEquals("fresh", added.name)
        assertTrue(next.saved.none { it.name == "p1" })
        assertTrue(next.saved.any { it.name == "p2" })
    }

    @Test
    fun `importing into a full store drops the oldest and stays at fifty`() {
        val (viaAutoEq, _) = filled(50).importAutoEq(autoEq, "from a file")
        assertEquals(50, viaAutoEq.count)
        assertTrue(viaAutoEq.saved.none { it.name == "p1" })
        val profile = EqProfile.fromState(sound, 0.0, "shared", null, null, null)
        val (viaProfile, _) = filled(50).importProfile(profile)
        assertEquals(50, viaProfile.count)
        assertTrue(viaProfile.saved.none { it.name == "p1" })
        assertTrue(viaProfile.saved.any { it.name == "shared" })
    }

    @Test
    fun `a store with room just grows`() {
        val (next, _) = filled(10).saveNew("eleventh", sound)
        assertEquals(11, next.count)
        assertEquals(10, filled(10).withRoom().count)
    }

    @Test
    fun `making room forgets the headset that used the dropped preset`() {
        val s = filled(50).withPresetFor("My Headphones", "user-1")
        val room = s.withRoom()
        assertEquals(49, room.count)
        assertNull(room.presetIdFor("My Headphones"))
    }

    @Test
    fun `touching a built-in or an unknown id changes nothing`() {
        val s = filled(3)
        assertEquals(s, s.touch(BuiltInPresets.QC_ULTRA_ID, 99))
        assertEquals(s, s.touch("nope", 99))
    }

    @Test
    fun `when it was last used survives saving and reading, and old saves read as never`() {
        val s = filled(3).touch("user-2", 12_345)
        val back = PresetStore.decode(s.encode())
        assertEquals(12_345L, back.saved.first { it.id == "user-2" }.lastUsed)
        val old = """{"saved":[{"id":"user-1","name":"old","bands":[]}]}"""
        assertEquals(0L, PresetStore.decode(old).saved.single().lastUsed)
    }

    @Test
    fun `fifty saved profiles fit in the settings store`() {
        // About 1 KB each: the whole list stays well under what the settings store takes.
        assertTrue(filled(50).encode().length < 100_000)
    }
}
