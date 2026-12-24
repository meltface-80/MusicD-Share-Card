package com.musicd.sharecard

import com.musicd.sharecard.device.SongWatch
import com.musicd.sharecard.spotify.LastSong
import com.musicd.sharecard.spotify.Record
import com.musicd.sharecard.spotify.SpotifyQueue.Reached
import com.musicd.sharecard.spotify.SpotifyStore
import com.musicd.sharecard.spotify.Waiting
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.Closeable

/** When this app listens to the songs, and what it does as each one starts. */
class LastSongTest {

    private var now = 1_000_000_000L
    private val waiting = Waiting(SpotifyStore.inMemory()) { now }
    private var changed: ((String) -> Unit)? = null
    private var started = 0
    private val later = mutableListOf<Pair<Long, () -> Unit>>()
    private val asked = mutableListOf<Pair<String, Boolean>>()
    private var answer = Reached.NOT_YET

    private val watch = SongWatch { app, heard ->
        assertEquals("com.spotify.music", app)
        started++
        changed = { title -> heard(SongWatch.Heard("com.spotify.music", title, playing = true)) }
        Closeable { changed = null }
    }

    private val lastSong = LastSong(watch, waiting, { ms, what -> later += ms to what }) { title, believe ->
        asked += title to believe
        if (answer == Reached.ADDED) waiting.clear()
        answer
    }

    private fun runNext(): Long = later.removeAt(0).let { (ms, what) -> what(); ms }

    private fun aRecordWaits() = waiting.add(Record("Dirty", "Sonic Youth", listOf("a")))

    @Test
    fun `it listens from the start only when something is waiting`() {
        lastSong.start()
        assertEquals(0, started)
        aRecordWaits()
        lastSong.start()
        assertEquals(1, started)
        assertTrue(lastSong.listen())
        assertEquals("one ear is enough", 1, started)
    }

    @Test
    fun `where Android says no, it says so`() {
        assertFalse(LastSong(SongWatch.NONE, waiting, { _, _ -> }) { _, _ -> answer }.listen())
    }

    @Test
    fun `a song told several times over is asked about once, by its last title`() {
        aRecordWaits()
        lastSong.listen()
        for (title in listOf("", "Goo", "Goo 5")) changed!!(title)
        assertEquals(1, later.size)
        runNext()
        assertEquals(listOf("Goo 5" to false), asked)
        changed!!("Goo 6")
        assertEquals("the next song is asked about too", 1, later.size)
    }

    @Test
    fun `it stops listening once the records are in, or let go`() {
        aRecordWaits()
        lastSong.listen()
        changed!!("x")
        answer = Reached.ADDED
        runNext()
        assertNull(changed)

        aRecordWaits()
        lastSong.listen()
        changed!!("x")
        waiting.clear()
        runNext()
        assertNull(changed)
        assertEquals(1, asked.size)
    }

    @Test
    fun `it asks four times in all, the last time to believe the answer`() {
        aRecordWaits()
        lastSong.listen()
        changed!!("x")
        answer = Reached.ASK_AGAIN
        val waits = generateSequence { if (later.isEmpty()) null else runNext() }.toList()
        assertEquals(listOf(2_000L, 5_000L, 5_000L, 5_000L), waits)
        assertEquals(listOf(false, false, false, true), asked.map { it.second })
        assertTrue("and waits for the song after", changed != null)
    }

    @Test
    fun `a record asked for last night is not added this morning`() {
        aRecordWaits()
        lastSong.listen()
        now += 7 * 60 * 60 * 1000L
        changed!!("x")
        runNext()
        assertTrue(asked.isEmpty())
    }
}
