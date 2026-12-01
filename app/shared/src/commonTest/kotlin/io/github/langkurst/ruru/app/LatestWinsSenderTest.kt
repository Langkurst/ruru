package io.github.langkurst.ruru.app

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The slider sender on a virtual clock: each write takes [writeMs] of virtual time. */
class LatestWinsSenderTest {
    private class Rig(scope: CoroutineScope, private val writeMs: Long, private val clock: () -> Long) {
        val sent = mutableListOf<Pair<Int, Long>>() // value, virtual time it was written
        var inFlight = 0
        var mostInFlight = 0
        var busyCount = 0
        val failures = mutableListOf<Throwable>()
        var failOn: Int? = null
        val sender = LatestWinsSender<Int>(
            scope,
            onBusyChange = { busyCount += if (it) 1 else -1 },
            onFailure = { failures += it },
        ) { v ->
            inFlight++
            mostInFlight = maxOf(mostInFlight, inFlight)
            sent += v to clock()
            try {
                delay(writeMs)
                if (v == failOn) error("headphones said no to $v")
            } finally {
                inFlight--
            }
        }
    }

    private fun TestScope.rig(writeMs: Long = 100) = Rig(CoroutineScope(StandardTestDispatcher(testScheduler)), writeMs) { currentTime }

    @Test
    fun `the first value is written at once, not after a pause`() = runTest {
        val r = rig()
        r.sender.submit(5)
        advanceTimeBy(1)
        assertEquals(listOf(5 to 0L), r.sent)
    }

    @Test
    fun `a drag is sent in order, never more than one write at a time, and the last value always arrives`() = runTest {
        val r = rig(writeMs = 100)
        // The finger moves every 20 ms from 1 to 30: far faster than the headphones answer.
        for (v in 1..30) {
            r.sender.submit(v)
            advanceTimeBy(20)
        }
        advanceTimeBy(1_000)
        val values = r.sent.map { it.first }
        assertEquals(30, values.last(), "the last value was sent")
        assertEquals(values.sorted(), values, "values went out in the order they were chosen")
        assertEquals(values.distinct(), values, "no value twice")
        assertEquals(1, r.mostInFlight, "at most one write in flight")
        assertTrue(values.size < 30, "values in between were skipped, not queued: $values")
        assertEquals(1, values.first(), "the first change went out at once")
    }

    @Test
    fun `newer values overwrite one pending slot while a write is in flight`() = runTest {
        val r = rig(writeMs = 100)
        r.sender.submit(1)
        advanceTimeBy(10)
        for (v in 2..9) r.sender.submit(v)
        advanceTimeBy(1_000)
        assertEquals(listOf(1, 9), r.sent.map { it.first })
        assertEquals(listOf(0L, 100L), r.sent.map { it.second }, "the pending value went out the moment the write finished")
    }

    @Test
    fun `nothing is written once the value stops changing`() = runTest {
        val r = rig()
        r.sender.submit(4)
        r.sender.submit(6)
        advanceTimeBy(5_000)
        val count = r.sent.size
        advanceTimeBy(60_000)
        assertEquals(count, r.sent.size)
        assertFalse(r.sender.busy)
        assertEquals(0, r.busyCount, "the screen is told the writing is over")
    }

    @Test
    fun `a value after a quiet spell is written at once again`() = runTest {
        val r = rig(writeMs = 50)
        r.sender.submit(1)
        advanceTimeBy(1_000)
        r.sender.submit(2)
        advanceTimeBy(1)
        assertEquals(listOf(1 to 0L, 2 to 1_000L), r.sent)
    }

    @Test
    fun `a refused write is reported and the next value still goes out`() = runTest {
        val r = rig(writeMs = 10)
        r.failOn = 1
        r.sender.submit(1)
        advanceTimeBy(5)
        r.sender.submit(2)
        advanceTimeBy(1_000)
        assertEquals(listOf(1, 2), r.sent.map { it.first })
        assertEquals(1, r.failures.size)
        assertEquals(0, r.busyCount)
    }

    @Test
    fun `the screen is told busy while a drag is on its way and idle after`() = runTest {
        val r = rig(writeMs = 100)
        r.sender.submit(1)
        advanceTimeBy(1)
        assertEquals(1, r.busyCount)
        r.sender.submit(2)
        advanceTimeBy(1_000)
        assertEquals(0, r.busyCount)
    }
}
