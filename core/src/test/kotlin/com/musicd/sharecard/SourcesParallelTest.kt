package com.musicd.sharecard

import com.musicd.sharecard.source.PlayState
import com.musicd.sharecard.source.Playing
import com.musicd.sharecard.source.Room
import com.musicd.sharecard.source.Source
import com.musicd.sharecard.source.Sources
import com.musicd.sharecard.source.ZoneRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Test

/**
 * The sources are asked at once, and each one still answers one question at a
 * time.
 *
 * Nothing here is timed. Every source must arrive before any of them may leave,
 * which is immediate in parallel and impossible one after another.
 */
class SourcesParallelTest {

    /**
     * A source whose rooms each wait until every source has been reached, and
     * which counts how many of them were being asked at the same moment.
     */
    private class Fake(
        override val name: String,
        private val zoneCount: Int,
        private val arrived: CountDownLatch,
        private val release: CountDownLatch,
        private val insideThisSource: AtomicInteger = AtomicInteger(0),
        private val maxInsideThisSource: AtomicInteger = AtomicInteger(0)
    ) : Source {

        val peakConcurrency: Int get() = maxInsideThisSource.get()

        override fun zones(): List<ZoneRef> = (1..zoneCount).map {
            ZoneRef(name, ZoneRef.idFor(name, "z$it"), "$name $it")
        }

        override fun nowPlaying(zoneId: String?): Playing? {
            val now = insideThisSource.incrementAndGet()
            maxInsideThisSource.updateAndGet { high -> maxOf(high, now) }
            try {
                arrived.countDown()
                // A time-out must answer nothing. Answering anyway would let
                // sources asked one after another pass, only slower.
                if (!release.await(2, TimeUnit.SECONDS)) return null
                val raw = zoneId ?: "z1"
                return Playing(
                    source = name,
                    zoneId = ZoneRef.idFor(name, raw),
                    zoneName = "$name ${raw.removePrefix("z")}",
                    album = "Album $name$raw",
                    artist = "Artist $name",
                    state = PlayState.PAUSED
                )
            } finally {
                insideThisSource.decrementAndGet()
            }
        }
    }

    private fun household(zoneCounts: List<Int>): Pair<Sources, List<Fake>> {
        val arrived = CountDownLatch(zoneCounts.size)
        val release = CountDownLatch(1)
        // Freed the moment the last source arrives.
        val watcher = Thread {
            if (arrived.await(4, TimeUnit.SECONDS)) release.countDown()
        }
        watcher.isDaemon = true
        watcher.start()
        val fakes = zoneCounts.mapIndexed { i, count ->
            Fake("Src$i", count, arrived, release)
        }
        return Sources(fakes) to fakes
    }

    @Test
    fun `every source is asked at once`() {
        val (sources, fakes) = household(listOf(1, 3, 2))
        val rooms: List<Room> = sources.rooms()
        assertEquals("all six rooms answered", 6, rooms.size)
        assertTrue("every room has an answer", rooms.all { it.playing != null })
        assertEquals("all three sources were reached", 3, fakes.size)
        sources.stop()
    }

    @Test
    fun `the ladder asks its sources at once too`() {
        val (sources, _) = household(listOf(1, 3, 2))
        val playing = sources.nowPlaying(null)
        assertTrue("the ladder answered", playing != null)
        sources.stop()
    }

    @Test
    fun `one source is never asked twice at the same time`() {
        // [Household] keeps its rooms and its sweep time with no lock, so two
        // questions at once could each start a sweep of the house.
        val (sources, fakes) = household(listOf(3, 3, 3))
        sources.rooms()
        for (fake in fakes) {
            assertEquals(
                "${fake.name} was asked ${fake.peakConcurrency} times at once",
                1,
                fake.peakConcurrency
            )
        }
        sources.stop()
    }

    @Test
    fun `a tie is still broken by the source order, not by which answered first`() {
        // Source order is the last tie-break. Nothing reads arrival order today,
        // so this and the next test guard against a change that starts to.
        val arrived = CountDownLatch(2)
        val release = CountDownLatch(1)
        Thread { if (arrived.await(4, TimeUnit.SECONDS)) release.countDown() }
            .apply { isDaemon = true }.start()

        // The second one answers first.
        val slow = object : Source {
            override val name = "First"
            override fun zones() = listOf(ZoneRef(name, ZoneRef.idFor(name, "z"), "Room"))
            override fun nowPlaying(zoneId: String?): Playing {
                arrived.countDown()
                release.await(2, TimeUnit.SECONDS)
                Thread.sleep(80)
                return Playing(name, ZoneRef.idFor(name, "z"), "Room", "Album", "Artist",
                    state = PlayState.PLAYING)
            }
        }
        val quick = object : Source {
            override val name = "Second"
            override fun zones() = listOf(ZoneRef(name, ZoneRef.idFor(name, "z"), "Other"))
            override fun nowPlaying(zoneId: String?): Playing {
                arrived.countDown()
                release.await(2, TimeUnit.SECONDS)
                return Playing(name, ZoneRef.idFor(name, "z"), "Other", "Album", "Artist",
                    state = PlayState.PLAYING)
            }
        }
        val sources = Sources(listOf(slow, quick))
        assertEquals("First", sources.nowPlaying(null)?.source)
        sources.stop()
    }

    @Test
    fun `the answers keep the order the zones were listed in`() {
        val (sources, _) = household(listOf(2, 2))
        val rooms = sources.rooms()
        assertEquals(
            listOf("Src0 1", "Src0 2", "Src1 1", "Src1 2"),
            rooms.map { it.zone.name }
        )
        assertEquals(
            listOf("Src0 1", "Src0 2", "Src1 1", "Src1 2"),
            rooms.map { it.playing?.zoneName }
        )
        sources.stop()
    }
}
