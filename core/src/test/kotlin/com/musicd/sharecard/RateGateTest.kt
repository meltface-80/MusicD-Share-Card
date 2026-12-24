package com.musicd.sharecard

import com.musicd.sharecard.meta.RateGate
import org.junit.Assert.assertTrue
import org.junit.Test

/** Some of the hosts asked block a client that asks too often. */
class RateGateTest {

    @Test
    fun `a second request waits until the interval has passed`() {
        val gate = RateGate(INTERVAL_MS, paced = true)
        var first = 0L
        gate.run { first = System.nanoTime() }
        val waited = gate.run { System.nanoTime() - first } / 1_000_000
        // A little less, because the interval is counted in whole milliseconds.
        assertTrue("only $waited ms", waited >= INTERVAL_MS - 2)
    }

    @Test
    fun `a host that counts in a while takes a burst at once, and no more than that`() {
        val gate = RateGate(INTERVAL_MS, paced = true, burst = 3)
        val from = System.nanoTime()
        val at = List(5) { gate.start { (System.nanoTime() - from) / 1_000_000 } }
        assertTrue("$at", at[2] < INTERVAL_MS)
        assertTrue("$at", at[3] >= 3 * INTERVAL_MS - 2 && at[4] < 4 * INTERVAL_MS + 100)
    }

    private companion object {
        const val INTERVAL_MS = 60L
    }
}
