package com.musicd.sharecard

import com.musicd.sharecard.library.AttemptLog
import com.musicd.sharecard.spotify.Changes
import com.musicd.sharecard.spotify.Filed
import com.musicd.sharecard.spotify.Kept
import com.musicd.sharecard.spotify.LibraryShelf
import com.musicd.sharecard.spotify.SpotifyLibrary.Part
import com.musicd.sharecard.spotify.SpotifyRefused
import com.musicd.sharecard.spotify.TabFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Collections

/** A library of many thousands: read once, kept, and from then on only looked through for changes. */
class LibraryShelfTest {

    @get:Rule
    val folder = TemporaryFolder()
    private val file by lazy { File(folder.root, "library/albums.tsv") }

    /** What Spotify has, the last saved first, and what it was asked: from which place, and how many. */
    private val theirs = (1230 downTo 1).map(::album).toMutableList()
    private val asked = Collections.synchronizedList(mutableListOf<Pair<Int, Int>>())

    /** What goes wrong at a place, and what else happens there. */
    private var trouble: (Int) -> SpotifyRefused? = { null }
    private var meanwhile: (Int) -> Unit = {}
    private var uncounted = 0

    private val changes = Changes()
    private var now = 1_000_000L
    private var pauses = 0

    /** The name of one act has what else parts the fields of a line. */
    private fun album(n: Int): Kept {
        val by = if (n == 1) "Act\t1" else "Act $n"
        return Kept("spotify:album:$n", "Album $n", by, "1990-06-26", n, "https://x.example/$n", "2026-$n")
    }

    private fun shelf(isNewestFirst: Boolean = true, behind: (() -> Unit) -> Unit = { it() }) = LibraryShelf(
        "albums", TabFile(file, LibraryShelf.FIELDS), isNewestFirst, changes, AttemptLog(8, "Library"),
        filed = { Filed(it) }, behind, pause = { pauses++ }, clock = { now }
    ) { from, many ->
        asked += from to many
        meanwhile(from)
        trouble(from)?.let { throw it }
        Part(theirs.drop(from).take(many), theirs.size + uncounted)
    }

    private fun LibraryShelf.uris() = now.items.map { it.kept.uri }

    /** Another start of the app, and what it then has and had to ask. */
    private fun startAgain(): Pair<LibraryShelf, Int> {
        asked.clear()
        val shelf = shelf().apply { open(false) }
        assertEquals(theirs.map { it.uri }, shelf.uris())
        assertTrue(shelf.now.isWhole)
        return shelf to asked.size
    }

    // --------------------------------------------------- reading all of it

    @Test
    fun `all of it is read, in its order, and shown as it comes`() {
        val seen = mutableListOf<Int>()
        lateinit var shelf: LibraryShelf
        shelf = shelf()
        meanwhile = { if (it % 300 == 50) seen += shelf.now.items.size }
        shelf.open(false)
        assertEquals(theirs.map { it.uri }, shelf.uris())
        assertEquals("fifty at a time", (0..1200 step 50).toList(), asked.map { it.first }.sorted())
        assertEquals("the first ones are there at once", listOf(50, 350, 650, 950), seen)
        assertFalse(shelf.now.isReading)
    }

    @Test
    fun `it is not read again within the hour, unless somebody asks`() {
        val shelf = shelf().apply { open(false) }
        asked.clear()
        now += 59 * 60_000
        shelf.open(false)
        assertEquals(0, asked.size)
        shelf.open(true)
        assertEquals("the top, and whether the last is where it was", listOf(0 to 50, 1229 to 1), asked)
        now += 61 * 60_000
        shelf.open(false)
        assertEquals(4, asked.size)
        shelf.doubt()
        shelf.open(false)
        assertEquals("when something was saved here", 6, asked.size)
    }

    @Test
    fun `a second look while it is being read does not begin again`() {
        lateinit var shelf: LibraryShelf
        shelf = shelf()
        meanwhile = { if (it == 600) shelf.open(true) }
        shelf.open(false)
        assertEquals(25, asked.size)
    }

    // ------------------------------------------- what is kept on the phone

    @Test
    fun `the next start has it at once, and asks two questions`() {
        shelf().open(false)
        lateinit var next: LibraryShelf
        var atOnce = 0
        meanwhile = { from -> if (from == 0) atOnce = next.now.items.size }
        asked.clear()
        next = shelf()
        next.open(false)
        assertEquals("before Spotify has said anything", 1230, atOnce)
        assertEquals(2, asked.size)
        val (kept, read) = theirs.last() to next.now.items.last().kept
        assertEquals("all of it is as it was", kept.copy(by = "Act 1"), read)
    }

    @Test
    fun `what was saved since is put in front`() {
        shelf().open(false)
        theirs.addAll(0, (1240 downTo 1231).map(::album))
        assertEquals(2, startAgain().second)
        assertEquals("and is kept as well", 2, startAgain().second)
    }

    @Test
    fun `what was taken out is found, wherever it was, without reading all of it`() {
        shelf().open(false)
        for (n in listOf(1230, 1200, 700, 2)) theirs.removeAll { it.uri == "spotify:album:$n" }
        theirs.add(0, album(1300))
        val questions = startAgain().second
        assertTrue("$questions questions", questions in 10..50)
        assertEquals(2, startAgain().second)
        theirs.removeAt(theirs.lastIndex)
        startAgain()
    }

    @Test
    fun `what is gone from the top takes no looking for`() {
        shelf().open(false)
        repeat(20) { theirs.removeAt(3) }
        theirs.add(0, album(1300))
        assertEquals(2, startAgain().second)
    }

    @Test
    fun `when too much has changed it is read anew`() {
        shelf().open(false)
        theirs.addAll(0, (1300 downTo 1231).map(::album))
        startAgain()
        theirs.removeAll { it.uri.endsWith("7") }
        startAgain()
        theirs.shuffle()
        startAgain()
        theirs.clear()
        startAgain()
        assertEquals("not a line is left over", "", file.readText())
    }

    @Test
    fun `an app that was stopped half way goes on from there`() {
        trouble = { if (it >= 600) error("stopped") else null }
        shelf().open(false)
        trouble = { null }
        file.appendText("spotify:album:half a li")
        val questions = startAgain().second
        assertEquals("the top, the last one, and the 13 parts that were missing", 15, questions)
        assertEquals("the damaged line is not in the way any more", 2, startAgain().second)
    }

    @Test
    fun `a file that cannot be kept takes nothing away`() {
        folder.newFile("library")
        val shelf = shelf().apply { open(false) }
        assertEquals(1230, shelf.now.items.size)
        assertNull(shelf.now.trouble)
    }

    // --------------------------------------------------- what may go wrong

    @Test
    fun `one that Spotify does not give keeps its place`() {
        theirs[60] = Kept("", "", "", "", 0, "")
        val shelf = shelf().apply { open(false) }
        assertEquals(theirs.map { it.uri }, shelf.uris())
    }

    @Test
    fun `when Spotify counts more than it gives, that is all there is`() {
        uncounted = 10
        val shelf = shelf().apply { open(false) }
        assertTrue(shelf.now.isWhole)
        assertEquals(1230, shelf.now.total)
    }

    @Test
    fun `a question that goes wrong for a moment is asked again`() {
        var times = 0
        trouble = { if (it == 400 && times++ < 2) SpotifyRefused("busy", isPassing = true) else null }
        val shelf = shelf().apply { open(false) }
        assertEquals(1230, shelf.now.items.size)
        assertEquals(2, pauses)
    }

    @Test
    fun `one that is refused is not, and what came until then stays`() {
        trouble = { if (it == 400) SpotifyRefused("Asked too often.") else null }
        val shelf = shelf().apply { open(false) }
        assertEquals(1, asked.count { it.first == 400 })
        assertEquals(400, shelf.now.items.size)
        assertEquals("Asked too often.", shelf.now.trouble)
        assertEquals(1230, shelf.now.total)
        trouble = { null }
        asked.clear()
        shelf.open(false)
        assertEquals("the next touch of the screen does not ask again", 0, asked.size)
        shelf.open(true)
        assertEquals(theirs.map { it.uri }, shelf.uris())
        assertEquals("nothing is read twice", 0, asked.count { it.first in 50..350 })
        assertNull(shelf.now.trouble)
    }

    @Test
    fun `after a minute it is tried again`() {
        trouble = { SpotifyRefused("Asked too often.") }
        val shelf = shelf().apply { open(false) }
        trouble = { null }
        now += 61_000
        shelf.open(false)
        assertEquals(1230, shelf.now.items.size)
    }

    @Test
    fun `what was there stays until there is as much of the new`() {
        val shelf = shelf().apply { open(false) }
        theirs.shuffle()
        var fewest = 1230
        meanwhile = { fewest = minOf(fewest, shelf.now.items.size) }
        shelf.open(true)
        assertEquals(1230, fewest)
        assertEquals(theirs.map { it.uri }, shelf.uris())
    }

    @Test
    fun `nothing stays of somebody who signs out while it is read`() {
        for (at in listOf(0, 600)) {
            asked.clear()
            val shelf = shelf()
            meanwhile = { if (it == at) shelf.forget() }
            shelf.open(false)
            assertEquals(0, shelf.now.items.size)
            assertFalse(file.exists())
            assertTrue("the rest is not asked for", asked.none { it.first > at + 100 })
            meanwhile = {}
            shelf.open(false)
            assertEquals("whoever signs in next has theirs read", 1230, shelf.now.items.size)
            shelf.forget()
            shelf.open(false)
            assertEquals(1230, shelf.now.items.size)
            shelf.forget()
        }
    }

    @Test
    fun `what comes in no order that tells of changes is read anew each time`() {
        val shelf = shelf(isNewestFirst = false).apply { open(false) }
        theirs.removeAt(1000)
        asked.clear()
        shelf.open(true)
        assertEquals(theirs.map { it.uri }, shelf.uris())
        assertEquals(25, asked.size)
    }
}
