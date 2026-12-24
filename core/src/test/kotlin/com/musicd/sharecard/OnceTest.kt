package com.musicd.sharecard

import com.musicd.sharecard.library.Once
import com.musicd.sharecard.library.atOnce
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Two people wanting one thing at the same time are one piece of work. */
class OnceTest {

    private val once = Once<String, Int>()
    private val done = AtomicInteger()

    /** Asks for [key] twice, the second time while the work for the first is going on. */
    private fun twice(key: String, work: () -> Int): List<Result<Int>> {
        val begun = CountDownLatch(1)
        return atOnce(listOf(
            { once.get("a") { begun.countDown(); Thread.sleep(300); work() } },
            { begun.await(5, TimeUnit.SECONDS); once.get(key) { work() } }
        ))
    }

    @Test
    fun `the second to ask waits for the first`() {
        assertEquals(listOf(1, 1), twice("a") { done.incrementAndGet() }.map { it.getOrThrow() })
        assertEquals("and nothing is kept afterwards", 2, once.get("a") { done.incrementAndGet() })
    }

    @Test
    fun `other work is not waited for`() {
        assertEquals(listOf(2, 1), twice("b") { done.incrementAndGet() }.map { it.getOrThrow() })
    }

    @Test
    fun `a failure is everybody's, as it was thrown, and is not the end`() {
        val failed = twice("a") { done.incrementAndGet(); error("busy") }
        assertTrue("$failed", failed.all { it.exceptionOrNull() is IllegalStateException })
        assertEquals(1, done.get())
        assertEquals(7, once.get("a") { 7 })
    }
}
