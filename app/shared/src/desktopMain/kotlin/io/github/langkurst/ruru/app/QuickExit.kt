package io.github.langkurst.ruru.app

/**
 * Closing Ruru without waiting on anything that can hang. The tidy-up (closing the headset link, saving, giving up the
 * single-copy claim) gets [limitMs] on its own thread; then the process exits at once, and if even that stalls (a
 * shutdown hook, a native library) [haltAfterMs] later the process is ended outright. The installer waits for Ruru to be
 * gone, so a slow close here is a slow update.
 */
class QuickExit(
    /** True where Ruru has no shutdown hooks of its own (Windows): end the process at once instead of letting Compose and AWT wind down, which took 0.6 s. */
    private val skipHooks: Boolean = false,
    private val limitMs: Long = 1_000,
    private val haltAfterMs: Long = 2_000,
    private val exit: (Int) -> Unit,
    private val halt: (Int) -> Unit,
    private val log: (String) -> Unit = {},
) {
    /** Runs [tidy], waits for it at most [limitMs], then exits. Returns only if [exit] does (a test). */
    fun now(tidy: () -> Unit) {
        val started = System.nanoTime()
        val worker = Thread({ runCatching(tidy); runCatching { java.util.prefs.Preferences.userRoot().flush() } }, "ruru-quit").apply { isDaemon = true; start() }
        worker.join(limitMs)
        val timedOut = worker.isAlive
        log("Tidy-up ${if (timedOut) "still running after ${limitMs} ms, leaving it" else "done in ${(System.nanoTime() - started) / 1_000_000} ms"}")
        if (skipHooks) {
            halt(0)
            exit(0) // only reached when halt is a stand-in (a test)
            return
        }
        Thread({
            try {
                Thread.sleep(haltAfterMs)
            } catch (_: InterruptedException) {
            }
            halt(0)
        }, "ruru-halt").apply { isDaemon = true; start() }
        exit(0)
    }
}
