package com.musicd.sharecard

import com.musicd.sharecard.library.asTheyCome
import com.musicd.sharecard.library.atOnce
import com.musicd.sharecard.library.interleave
import com.musicd.sharecard.meta.RateGate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Asking several places together, and putting their answers in one row. */
class AtOnceTest {

    @Test
    fun `jobs run side by side and answer in their own order`() {
        val both = CountDownLatch(2)
        val meet = { both.countDown(); both.await(5, TimeUnit.SECONDS) }
        val answers = atOnce(listOf({ "one ${meet()}" }, { "two ${meet()}" }))
        assertEquals(listOf("one true", "two true"), answers.map { it.getOrNull() })
    }

    @Test
    fun `one that throws leaves the others alone, whatever it throws`() {
        val answers = atOnce(listOf({ "one" }, { throw NoClassDefFoundError("gone") }, { "three" }))
        assertEquals(listOf("one", null, "three"), answers.map { it.getOrNull() })
        assertTrue(answers[1].exceptionOrNull() is NoClassDefFoundError)
        assertTrue(atOnce(emptyList<() -> String>()).isEmpty())
    }

    @Test
    fun `answers are handed over as they come, the first of them together`() {
        val late = CountDownLatch(1)
        val come = ArrayList<List<Pair<Int, String?>>>()
        val jobs = listOf(
            { late.await(5, TimeUnit.SECONDS); "slow" }, { Thread.sleep(50); "quick" }, { error("no") }, { "at once" }
        )
        asTheyCome(jobs, gatherMs = 400) { some ->
            come += some.map { (at, answer) -> at to answer.getOrNull() }
            late.countDown()
        }
        assertEquals(listOf(listOf(1 to "quick", 2 to null, 3 to "at once"), listOf(0 to "slow")), come)
        asTheyCome(emptyList<() -> String>(), gatherMs = 400) { error("there is nothing to hand over") }
    }

    @Test
    fun `nobody is waited for when all are there`() {
        val from = System.nanoTime()
        asTheyCome(listOf({ 1 }, { 2 }), gatherMs = 20_000) { assertEquals(2, it.size) }
        assertTrue(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - from) < 10_000)
    }

    @Test
    fun `a gate that spaces out the starts does not wait for the answers`() {
        val gate = RateGate(40, paced = true)
        val inside = CountDownLatch(2)
        val started = System.nanoTime()
        val met = atOnce(List(2) { { gate.start { inside.countDown(); inside.await(5, TimeUnit.SECONDS) } } })
        assertTrue("both were under way together", met.all { it.getOrNull() == true })
        assertTrue("and did not start together", TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started) >= 39)
    }

    @Test
    fun `lists take turns, and a short one drops out`() {
        assertEquals(listOf(1, 10, 2, 20, 3), interleave(listOf(listOf(1, 2, 3), emptyList(), listOf(10, 20))))
        assertTrue(interleave(emptyList<List<Int>>()).isEmpty())
    }
}
