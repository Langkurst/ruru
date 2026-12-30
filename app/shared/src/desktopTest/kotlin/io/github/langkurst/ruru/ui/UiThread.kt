package io.github.langkurst.ruru.ui

import java.awt.EventQueue
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit

/**
 * The thread a test scene must live on. Compose tidies its list of where everything is drawn (RectManager) a moment
 * after a change, and on the desktop it always does that on Java's event thread, as in the real app. A scene on a thread
 * of its own could have the list change under it, and now and then failed with "LayoutNode … not found in RectList".
 */
internal fun uiThread(): ExecutorService = object : AbstractExecutorService() {
    @Volatile private var closed = false
    override fun execute(command: Runnable) = EventQueue.invokeLater(command)
    override fun shutdown() { closed = true }
    override fun shutdownNow(): List<Runnable> { closed = true; return emptyList() }
    override fun isShutdown() = closed
    override fun isTerminated() = closed
    override fun awaitTermination(timeout: Long, unit: TimeUnit) = closed
}
