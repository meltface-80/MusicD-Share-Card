package com.musicd.sharecard

import com.musicd.sharecard.discover.GenreLookup
import com.musicd.sharecard.library.AttemptLog
import com.musicd.sharecard.spotify.Changes
import com.musicd.sharecard.spotify.Filed
import com.musicd.sharecard.spotify.Kept
import com.musicd.sharecard.spotify.LibraryFiling
import com.musicd.sharecard.spotify.LibraryShelf
import com.musicd.sharecard.spotify.SpotifyLibrary.Part
import com.musicd.sharecard.spotify.TabFile
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.URLDecoder
import java.util.concurrent.TimeUnit

/** Looking a whole library up behind the screens, once, and writing down what was found. */
class LibraryFilingTest {

    @get:Rule
    val folder = TemporaryFolder()
    private val file by lazy { File(folder.root, "music.tsv") }

    private val albums = (1..100).map { Kept("spotify:album:$it", "Album $it", "Act", "1990", 9, "") }.toMutableList()

    /** What was asked, and what is done at each question. By default there is nothing there. */
    private val asked = mutableListOf<String>()
    private var answer: () -> JSONArray = { JSONArray() }
    private var now = TimeUnit.DAYS.toMillis(20_000)
    private val pauses = mutableListOf<Long>()

    private fun genres() = GenreLookup({
        asked += URLDecoder.decode(it, "UTF-8")
        JSONObject().put("release-groups", answer())
    })
    private val changes = Changes()

    private fun filing(pause: (Long) -> Unit = { pauses += it }) =
        LibraryFiling(genres(), TabFile(file, LibraryFiling.FIELDS), changes, behind = { it() }, pause, clock = { now })

    private fun shelf(filing: LibraryFiling, behind: (() -> Unit) -> Unit = { it() }) = LibraryShelf(
        "albums", TabFile(null, LibraryShelf.FIELDS), true, changes, AttemptLog(8, "Library"),
        filed = { Filed(it, filing::of) }, behind
    ) { from, many -> Part(albums.drop(from).take(many), albums.size) }

    /** All that is read is looked up, and how many are known then. */
    private fun fileAll(filing: LibraryFiling = filing(), again: Boolean = false): Int {
        val shelf = shelf(filing).apply { open(false) }
        filing.start(shelf, again)
        assertFalse(filing.isGoingOn)
        return shelf.now.items.count { it.known != null }
    }

    private fun group(title: String, day: String, tag: String) = JSONObject().put("id", title).put("title", title)
        .put("primary-type", "Album").put("first-release-date", day)
        .put("artist-credit", JSONArray(listOf(JSONObject().put("name", "Act").put("artist", JSONObject()))))
        .put("tags", JSONArray().put(JSONObject().put("name", tag).put("count", 4)))

    @Test
    fun `forty go in one question, and there is room for others between two`() {
        assertEquals(100, fileAll())
        assertEquals(3, asked.size)
        assertEquals(3, pauses.size)
        assertEquals("nothing is asked twice", 100 to 3, fileAll() to asked.size)
    }

    @Test
    fun `whoever waits is told when it begins, after each question and at the end`() {
        var before = 0
        val told = mutableListOf<Int>()
        answer = {
            told += changes.now - before
            before = changes.now
            JSONArray()
        }
        val filing = filing()
        val shelf = shelf(filing).apply { open(false) }
        before = changes.now
        filing.start(shelf, again = false)
        assertEquals(listOf(1, 1, 1, 2), told + (changes.now - before))
    }

    @Test
    fun `a record that is there twice takes no place in the question twice`() {
        val twice = albums.flatMap { listOf(it, it.copy(uri = it.uri + "b")) }
        albums.clear()
        albums += twice
        assertEquals(200, fileAll())
        assertEquals(3, asked.size)
    }

    @Test
    fun `reissues come first, which have no date without this`() {
        albums += Kept("spotify:album:x", "Goo (Deluxe Edition)", "Act", "2005", 9, "")
        fileAll()
        assertTrue("Goo" in asked.first())
        assertEquals(1, asked.count { "Goo" in it })
    }

    @Test
    fun `what was found is still known after a start of the app, and it goes on where it was`() {
        answer = { JSONArray(listOf(group("Album 1", "1987-02-01", "shoegaze"))) }
        fileAll()
        asked.clear()
        file.appendText("half a line")
        albums += Kept("spotify:album:x", "New", "Act", "2020", 9, "")
        val filing = filing()
        val shelf = shelf(filing).apply { open(false) }
        val first = shelf.now.items.first()
        assertEquals("1987-02-01", first.released)
        assertEquals(setOf("alt", "alt:Shoegaze", "1980"), first.tokens())
        assertEquals("1990", shelf.now.items[1].released)
        fileAll(filing)
        assertEquals("only what is new", 1, asked.size)
        assertFalse("Album" in asked.single())
    }

    @Test
    fun `what nobody had a word for is asked about again after some months`() {
        answer = { JSONArray(listOf(group("Album 1", "1987", "shoegaze"))) }
        fileAll()
        asked.clear()
        now += TimeUnit.DAYS.toMillis(80)
        fileAll()
        assertEquals(0, asked.size)
        now += TimeUnit.DAYS.toMillis(20)
        fileAll()
        assertEquals(99, asked.sumOf { Regex("Album \\d+").findAll(it).count() })
    }

    @Test
    fun `when nobody answers three times it ends there, and is tried again later or when somebody asks`() {
        answer = { error("HTTP 503") }
        val filing = filing()
        assertEquals(0, fileAll(filing))
        assertEquals(3, asked.size)
        answer = { JSONArray() }
        assertEquals("not at the next touch of the screen", 0, fileAll(filing))
        assertEquals(100, fileAll(filing, again = true))

        val other = filing().also { file.delete() }
        answer = { error("HTTP 503") }
        fileAll(other)
        now += 61_000
        answer = { JSONArray() }
        assertEquals(100, fileAll(other))
    }

    @Test
    fun `one question that is not answered does not end it`() {
        answer = { if (asked.size % 3 != 0) error("HTTP 503") else JSONArray() }
        assertEquals(100, fileAll())
        assertTrue("it leaves them alone for longer then", pauses.toSet().size == 2)
    }

    @Test
    fun `it waits for the rest of a library that is still being read`() {
        lateinit var read: () -> Unit
        var turns = 0
        val filing = filing { if (++turns == 3) read() }
        val shelf = shelf(filing) { read = it }.apply { open(false) }
        filing.start(shelf, again = false)
        assertEquals(100, shelf.now.items.count { it.known != null })
        assertEquals(3, asked.size)
    }

    @Test
    fun `nothing stays of somebody who signs out while it is looked up`() {
        lateinit var shelf: LibraryShelf
        val filing = filing()
        shelf = shelf(filing).apply { open(false) }
        answer = {
            shelf.forget()
            filing.forget()
            JSONArray()
        }
        filing.start(shelf, again = false)
        assertEquals(1, asked.size)
        assertFalse(file.exists())
        assertEquals(null, filing.of(Filed(albums.first()).key))
    }
}
