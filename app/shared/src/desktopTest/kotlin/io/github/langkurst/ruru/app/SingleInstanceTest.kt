package io.github.langkurst.ruru.app

import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SingleInstanceTest {
    private val dir = Files.createTempDirectory("ruru-single-instance-test")

    @Test
    fun `the first copy claims the lock and a second copy does not`() {
        val first = SingleInstance(dir)
        val second = SingleInstance(dir)
        try {
            assertTrue(first.claim {}, "the first copy should be the only one")
            assertFalse(second.claim {}, "a second copy should be told another is running")
        } finally {
            second.release()
            first.release()
        }
    }

    @Test
    fun `a second copy asking to be shown reaches the first`() {
        val first = SingleInstance(dir)
        val shown = CountDownLatch(1)
        try {
            assertTrue(first.claim { shown.countDown() })
            SingleInstance(dir).askToShow()
            assertTrue(shown.await(15, TimeUnit.SECONDS), "the first copy was not asked to show its window")
        } finally {
            first.release()
        }
    }

    @Test
    fun `every later launch is answered, not only the first`() {
        val first = SingleInstance(dir)
        val shown = CountDownLatch(2)
        try {
            assertTrue(first.claim { shown.countDown() })
            SingleInstance(dir).askToShow()
            Thread.sleep(400)
            SingleInstance(dir).askToShow()
            assertTrue(shown.await(15, TimeUnit.SECONDS), "only ${2 - shown.count} of 2 launches were answered")
        } finally {
            first.release()
        }
    }

    @Test
    fun `once the first copy has gone another can start`() {
        val first = SingleInstance(dir)
        assertTrue(first.claim {})
        first.release()
        val next = SingleInstance(dir)
        try {
            assertTrue(next.claim {}, "the lock should be free after the first copy let it go")
        } finally {
            next.release()
        }
    }

    @Test
    fun `a request left behind before the start is cleared and not acted on`() {
        SingleInstance(dir).askToShow()
        val shown = CountDownLatch(1)
        val first = SingleInstance(dir)
        try {
            assertTrue(first.claim { shown.countDown() })
            assertFalse(shown.await(800, TimeUnit.MILLISECONDS), "a stale request opened the window")
            assertEquals(listOf("lock"), dir.listDirectoryEntries().map { it.name })
        } finally {
            first.release()
        }
    }

    @Test
    fun `the lock folder is a per-user folder that is not the temporary folder`() {
        val none: (String) -> String? = { null }
        assertEquals(Path.of("C:/Users/a/AppData/Local", "Ruru"), SingleInstance.defaultDir("Windows 11", "C:/Users/a") { if (it == "LOCALAPPDATA") "C:/Users/a/AppData/Local" else null })
        assertEquals(Path.of("C:/Users/a", "AppData", "Local", "Ruru"), SingleInstance.defaultDir("Windows 11", "C:/Users/a", none))
        assertEquals(Path.of("/Users/a", "Library", "Application Support", "Ruru"), SingleInstance.defaultDir("Mac OS X", "/Users/a", none))
        assertEquals(Path.of("/run/user/1000", "ruru"), SingleInstance.defaultDir("Linux", "/home/a") { if (it == "XDG_RUNTIME_DIR") "/run/user/1000" else null })
        assertEquals(Path.of("/home/a", ".local", "state", "ruru"), SingleInstance.defaultDir("Linux", "/home/a", none))
        val tmp = System.getProperty("java.io.tmpdir")
        assertFalse(SingleInstance.defaultDir().startsWith(Path.of(tmp)), "the lock must not live in the temporary folder")
    }

    @Test
    fun `a second launch hands what it was opened with to the first copy`() {
        val first = SingleInstance(dir)
        val got = java.util.concurrent.LinkedBlockingQueue<List<String>>()
        try {
            assertTrue(first.claimWithArguments { got.put(it) })
            SingleInstance(dir).askToShow(listOf("C:\\Users\\x\\Warm.ruru-eq", "ruru://eq/import?code=RURU-EQ1:abc"))
            assertEquals(listOf("C:\\Users\\x\\Warm.ruru-eq", "ruru://eq/import?code=RURU-EQ1:abc"), got.poll(15, TimeUnit.SECONDS))
            // A plain launch still just asks to be shown, with nothing in hand.
            SingleInstance(dir).askToShow()
            assertEquals(emptyList(), got.poll(15, TimeUnit.SECONDS))
        } finally {
            first.release()
        }
    }

    @Test
    fun `what a launch hands over is kept short and to single lines`() {
        val first = SingleInstance(dir)
        val got = java.util.concurrent.LinkedBlockingQueue<List<String>>()
        try {
            assertTrue(first.claimWithArguments { got.put(it) })
            val many = List(20) { "file$it.ruru-eq" }
            SingleInstance(dir).askToShow(listOf("two\nlines", "", "  ", "x".repeat(SingleInstance.MAX_ARGUMENT_LENGTH + 500)) + many)
            val received = got.poll(15, TimeUnit.SECONDS)!!
            assertEquals(SingleInstance.MAX_ARGUMENTS, received.size)
            assertEquals(SingleInstance.MAX_ARGUMENT_LENGTH, received[0].length, "a line that is too long is cut")
            assertTrue(received.none { '\n' in it })
            assertEquals(emptyList(), dir.toFile().listFiles { f -> f.name.startsWith("pending-") }!!.toList(), "no half-written request is left")
        } finally {
            first.release()
        }
    }
}
