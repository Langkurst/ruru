package io.github.langkurst.ruru.app.update

import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.time.Duration
import java.util.concurrent.CountDownLatch
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class StallGuardTest {
    /** A connection that sends [first] and then goes quiet; closing it (as the watchdog does) ends the wait with an error. */
    private class DeadConnection(first: ByteArray) : InputStream() {
        private val head = ByteArrayInputStream(first)
        private val closed = CountDownLatch(1)
        override fun read(): Int = throw UnsupportedOperationException()
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val n = head.read(b, off, len)
            if (n >= 0) return n
            closed.await()
            throw IOException("Socket closed")
        }
        override fun close() = closed.countDown()
    }

    @Test
    fun `a reply that goes quiet fails instead of waiting for ever`() {
        val started = System.nanoTime()
        val e = assertFailsWith<IOException> { readCapped(DeadConnection("{\"tag\":".toByteArray()), 1024, Duration.ofMillis(400), "https://example.test/latest") }
        val tookMs = (System.nanoTime() - started) / 1_000_000
        assertTrue("stopped answering" in e.message.orEmpty(), e.message)
        assertTrue(tookMs < 10_000, "waited $tookMs ms")
    }

    @Test
    fun `a normal reply is read whole`() {
        assertEquals("hello", String(readCapped(ByteArrayInputStream("hello".toByteArray()), 1024, Duration.ofSeconds(5), "https://example.test"), Charsets.UTF_8))
    }

    @Test
    fun `a reply over the limit is refused`() {
        val e = assertFailsWith<IOException> { readCapped(ByteArrayInputStream(ByteArray(5000)), 1000, Duration.ofSeconds(5), "https://example.test") }
        assertTrue("too large" in e.message.orEmpty())
    }
}
