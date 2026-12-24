package com.musicd.sharecard

import com.musicd.sharecard.source.HouseSearch
import com.musicd.sharecard.source.Playing
import com.musicd.sharecard.source.Source
import com.musicd.sharecard.source.ZoneRef
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Who waits for a search of the house, and how seldom there is one. */
class HouseSearchTest {

    private class House(
        override val name: String = "Sonos",
        private val asking: () -> Unit = {},
        private val searching: () -> Unit = {}
    ) : Source {
        val asked = AtomicInteger()
        val searches = AtomicInteger()
        val pressed = ArrayList<Boolean>()
        override fun zones(): List<ZoneRef> = emptyList()
        override fun nowPlaying(zoneId: String?): Playing? = null
        override fun askKnown() {
            asked.incrementAndGet()
            asking()
        }
        override fun search(pressed: Boolean) {
            searches.incrementAndGet()
            synchronized(this.pressed) { this.pressed += pressed }
            searching()
        }
    }

    private var now = 1_000_000L
    private val hold = CountDownLatch(1)
    private val open = ArrayList<HouseSearch>()

    private fun search(vararg sources: Source) = HouseSearch(sources.toList()) { now }.also { open += it }

    @After
    fun stop() {
        hold.countDown()
        open.forEach { it.stop() }
    }

    private fun secondsFor(body: () -> Unit): Long {
        val from = System.nanoTime()
        body()
        return TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - from)
    }

    private fun held(): () -> Unit = { hold.await(20, TimeUnit.SECONDS) }

    @Test
    fun `a search that found nothing is an answer, and is not repeated until it is old`() {
        val house = House()
        val search = search(house)
        repeat(3) { search.finish() }
        assertEquals("the house was searched once for each question", 1, house.searches.get())

        now += 59_000
        search.ready()
        search.finish()
        assertEquals(1, house.searches.get())

        now += 1_000
        search.finish()
        assertEquals("an old answer is looked into again", 2, house.searches.get())
    }

    @Test
    fun `Refresh always looks, and says that it was pressed`() {
        val house = House()
        val search = search(house)
        search.finish()
        search.begin()
        search.finish()
        assertEquals(listOf(false, true), house.pressed)
    }

    @Test
    fun `a question waits for the devices known and not for the search`() {
        val house = House(searching = held())
        val search = search(house)
        assertTrue("it waited for the search", secondsFor { search.ready() } < 1)
        assertEquals(1, house.asked.get())
        assertTrue("the search must still be going", search.isGoing)

        hold.countDown()
        search.finish()
        assertFalse(search.isGoing)
    }

    @Test
    fun `Refresh during a search joins it`() {
        val house = House(searching = held())
        val search = search(house)
        search.ready()
        search.begin()
        hold.countDown()
        search.finish()
        assertEquals(1, house.searches.get())
    }

    @Test
    fun `every source is searched at the same time`() {
        // Each of them arrives before any may leave, which one after another cannot do.
        val together = CountDownLatch(3)
        val met = AtomicInteger()
        val meet = {
            together.countDown()
            if (together.await(5, TimeUnit.SECONDS)) met.incrementAndGet()
            Unit
        }
        search(House("a", searching = meet), House("b", searching = meet), House("c", searching = meet)).finish()
        assertEquals(3, met.get())
    }

    @Test
    fun `a source that breaks holds up nobody`() {
        val house = House()
        val broken = House("Broken", asking = { throw NoClassDefFoundError("x") }, searching = { error("no") })
        val search = search(broken, house)
        search.finish()
        assertFalse(search.isGoing)
        assertEquals(1, house.searches.get())
        assertEquals("what it could not ask it can still search for", 1, broken.searches.get())
    }

    @Test
    fun `a device that never answers is given up on, and the rest are not`() {
        val house = House()
        val search = search(House("Gone", asking = held()), house)
        assertTrue("waited too long", secondsFor { search.ready() } < 10)
        assertTrue(search.isGoing)
    }

    @Test
    fun `after it has been stopped nobody is left waiting`() {
        val search = search(House())
        search.stop()
        search.finish()
        assertFalse(search.isGoing)
    }
}
