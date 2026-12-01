package io.github.langkurst.ruru.sleep.sound

import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals

class AtomicMapTest {
    @Test
    fun `adds from many threads at once all stay`() {
        repeat(20) {
            val map = AtomicMap<Int>()
            val threads = 8
            val each = 200
            val go = CountDownLatch(1)
            val workers = (0 until threads).map { t ->
                thread {
                    go.await()
                    for (i in 0 until each) map.put("$t-$i", i)
                }
            }
            go.countDown()
            workers.forEach { it.join() }
            assertEquals(threads * each, map.snapshot().size)
        }
    }

    @Test
    fun `get and containsKey read what was put`() {
        val map = AtomicMap<String>()
        map.put("a", "x")
        assertEquals("x", map["a"])
        assertEquals(true, map.containsKey("a"))
        assertEquals(null, map["b"])
    }
}
