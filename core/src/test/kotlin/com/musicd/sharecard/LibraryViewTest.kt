package com.musicd.sharecard

import com.musicd.sharecard.genre.Focus
import com.musicd.sharecard.spotify.Filed
import com.musicd.sharecard.spotify.Kept
import com.musicd.sharecard.spotify.Known
import com.musicd.sharecard.spotify.LibraryView
import com.musicd.sharecard.spotify.LibraryView.Sort
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** The orders a library can be put in, and what is left of it in a focus. */
class LibraryViewTest {

    private fun kept(name: String, by: String = "Act", released: String = "1990", songs: Int = 9, saved: String = "") =
        Kept("spotify:album:$name $by", name, by, released, songs, "", saved)

    private fun filed(name: String, vararg tags: String, released: String? = null, by: String = "Act") =
        known(kept(name, by), Known(tags.toList(), released))

    private fun known(kept: Kept, known: Known) = Filed(kept) { known }

    private fun names(view: LibraryView, all: List<Filed>, beingFiled: Boolean = false) =
        view.arrange(all, beingFiled, NOW).map { it.name }

    /** The same order, both ways. */
    private fun bothWays(sort: Sort, all: List<Filed>) =
        listOf(false, true).map { names(LibraryView(sort = sort, isDown = it), all) }

    // --------------------------------------------------------------- orders

    @Test
    fun `names go by their first real word, whatever their accents and capitals`() {
        val all = listOf("The Queen Is Dead", "Ágætis byrjun", "goo", "Zuma", "A Love Supreme").map { filed(it) }
        val (up, down) = bothWays(Sort.NAME, all)
        assertEquals(listOf("Ágætis byrjun", "goo", "A Love Supreme", "The Queen Is Dead", "Zuma"), up)
        assertEquals(up.reversed(), down)
    }

    @Test
    fun `an act's records stay in the order they came out, whichever way the acts go`() {
        val all = listOf(
            filed("Disintegration", released = "1989-05-02", by = "The Cure"),
            filed("Heaven Up Here", released = "1981", by = "Echo & the Bunnymen"),
            filed("Pornography", released = "1982-05-03", by = "The Cure"),
            filed("The Top", released = "1984-04-30", by = "The Cure")
        )
        val (up, down) = bothWays(Sort.BY, all)
        assertEquals(listOf("Pornography", "The Top", "Disintegration", "Heaven Up Here"), up)
        assertEquals(listOf("Heaven Up Here", "Pornography", "The Top", "Disintegration"), down)
    }

    @Test
    fun `a reissue goes by the day of the record, and one nobody can date comes last either way`() {
        val all = listOf(
            known(kept("Iron Maiden (2015 Remaster)", released = "2015-01-01"), Known(emptyList(), "1980-04-14")),
            Filed(kept("Third", released = "2008-04-28")),
            Filed(kept("Exile On Main Street (2010 Re-Mastered)", released = "2010-05-17")),
            Filed(kept("One Hot Minute", released = "1995-09-12"))
        )
        val undated = "Exile On Main Street"
        val (up, down) = bothWays(Sort.RELEASED, all)
        assertEquals(listOf("Iron Maiden", "One Hot Minute", "Third", undated), up)
        assertEquals(listOf("Third", "One Hot Minute", "Iron Maiden", undated), down)
        assertEquals("the day of the edition is not the record's", "", all[2].released)
    }

    @Test
    fun `playlists go by how many songs are in them, and as Spotify gives them`() {
        val all = listOf("Drive" to 112, "Kitchen" to 27, "Sunday" to 48)
            .map { (name, songs) -> Filed(kept(name, songs = songs)) }
        assertEquals(
            listOf(listOf("Kitchen", "Sunday", "Drive"), listOf("Drive", "Sunday", "Kitchen")),
            bothWays(Sort.SONGS, all)
        )
        assertEquals(
            listOf(listOf("Sunday", "Kitchen", "Drive"), listOf("Drive", "Kitchen", "Sunday")),
            bothWays(Sort.ADDED, all)
        )
    }

    @Test
    fun `one shuffle is the same each time it is asked for, and the next is another`() {
        val all = (1..40).map { filed("Album $it") }
        val shuffled = names(LibraryView(sort = Sort.RANDOM, seed = 7), all)
        assertEquals(all.map { it.name }.toSet(), shuffled.toSet())
        assertNotEquals(all.map { it.name }, shuffled)
        val another = names(LibraryView(sort = Sort.RANDOM, seed = 7), listOf(filed("New")) + all)
        assertEquals("one more saved does not shuffle nothing", 41, another.size)
        assertEquals(shuffled, names(LibraryView(sort = Sort.RANDOM, seed = 7), all.reversed()))
        assertNotEquals(shuffled, names(LibraryView(sort = Sort.RANDOM, seed = 8), all))
    }

    // --------------------------------------------------------------- focus

    private val library = listOf(
        filed("Loveless", "shoegaze", released = "1991-11-04"),
        filed("Kind of Blue", "jazz", "modal jazz", released = "1959-08-17"),
        filed("Goo", "noise rock", released = "1990-06-26"),
        filed("Untagged", released = "1999"),
        Filed(kept("Unheard of", released = "2001"))
    )

    private fun focused(with: String = "", without: String = "", from: String = "", to: String = "") =
        LibraryView(Focus.parse(with, without, from, to))

    @Test
    fun `a focus keeps to its genres, its styles and its decades`() {
        assertEquals(listOf("Loveless", "Goo"), names(focused(with = "alt"), library))
        assertEquals(listOf("Loveless"), names(focused(with = "alt:Shoegaze"), library))
        assertEquals(listOf("Loveless", "Goo", "Untagged", "Unheard of"), names(focused(without = "jazz"), library))
        assertEquals(listOf("Kind of Blue"), names(focused(to = "1950"), library))
        assertEquals(listOf("Untagged"), names(focused(without = "alt", from = "1990", to = "1990"), library))
    }

    @Test
    fun `while it is being looked up, what nothing is known of waits outside a focus`() {
        val none = focused(without = "jazz")
        assertEquals(listOf("Loveless", "Goo", "Untagged"), names(none, library, beingFiled = true))
        assertEquals("without one, it is there", 5, names(LibraryView(), library, beingFiled = true).size)
    }

    @Test
    fun `what was saved in the last so many days`() {
        val all = listOf("2026-12-24T09:00:00Z", "2026-11-25T00:00:00Z", "2026-11-23T00:00:00Z", "")
            .map { Filed(kept("Saved $it", saved = it)) }
        assertEquals(2, names(LibraryView(savedWithin = 30), all).size)
        assertEquals(4, names(LibraryView(savedWithin = 0), all).size)
    }

    @Test
    fun `an album counts for its genre, its style and its decade`() {
        assertEquals(setOf("alt", "alt:Shoegaze", "1990"), library[0].tokens())
        assertEquals(setOf("1990"), library[3].tokens())
        assertEquals(setOf("2000"), library[4].tokens())
        assertEquals(emptySet<String>(), Filed(kept("Goo (Deluxe Edition)", released = "2005")).tokens())
    }

    @Test
    fun `only some views need anything looked up`() {
        val plain = listOf(LibraryView(savedWithin = 30), LibraryView(sort = Sort.NAME), LibraryView(find = "a"))
        assertTrue(plain.none { it.needsFiling })
        val others = listOf(focused(with = "jazz"), focused(from = "1980"), LibraryView(sort = Sort.RELEASED))
        assertTrue(others.all { it.needsFiling })
    }

    // -------------------------------------------------------------- search

    @Test
    fun `any part of a name or an act is found, however it is typed`() {
        val all = listOf(
            filed("MOTOMAMI +", by = "ROSALÍA"), filed("Goo", by = "Sonic Youth"), filed("Début", by = "Björk"),
            filed("Automatic for the People", by = "R.E.M."), filed("Back in Black", by = "AC/DC"),
            filed("What's Going On", by = "Marvin Gaye"), filed("Iron Maiden (2015 Remaster)", by = "Iron Maiden")
        )
        fun found(typed: String) = names(LibraryView(find = typed), all)
        val wanted = mapOf(
            "Rosalía" to "MOTOMAMI +", "rosali" to "MOTOMAMI +", "YOUTH goo" to "Goo", "bjork" to "Début",
            "debut" to "Début", "rem" to "Automatic for the People", "R.E.M." to "Automatic for the People",
            "acdc" to "Back in Black", "ac/dc" to "Back in Black", "whats going" to "What's Going On",
            "what's" to "What's Going On", "iron maiden" to "Iron Maiden"
        )
        for ((typed, name) in wanted) assertEquals("\"$typed\"", listOf(name), found(typed))
        assertEquals("nothing typed yet is everything", 7, found(" ").size)
        assertEquals(emptyList<String>(), found("goo bjork"))
    }

    private companion object {
        val NOW: Instant = Instant.parse("2026-12-24T20:00:00Z")
    }
}
