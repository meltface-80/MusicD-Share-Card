package com.musicd.sharecard

import com.musicd.sharecard.genre.Genres
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Where a tag belongs among the genres Discover offers. */
class GenreTableTest {

    private fun placed(tag: String): String? =
        Genres.place(tag)?.let { listOfNotNull(it.genre.title, it.style).joinToString(" / ") }

    @Test
    fun `every style in the table is found under its own name, once`() {
        val styles = Genres.ALL.flatMap { genre -> genre.styles.map { genre to it } }
        assertEquals("a style is in two genres", styles.size, styles.map { Genres.fold(it.second) }.distinct().size)
        for ((genre, style) in styles) assertEquals("${genre.title} / $style", placed(style.lowercase()))
    }

    @Test
    fun `a genre's own name is the genre and no style`() {
        assertEquals("Jazz", placed("jazz"))
        assertEquals("Hip-Hop", placed("hip hop"))
        assertEquals("Rock", placed("rock"))
    }

    @Test
    fun `a tag the table does not name goes by its words, the narrow genre first`() {
        assertEquals("Metal", placed("atmospheric stoner metal"))
        assertEquals("Alt. & Indie", placed("coldwave revival"))
        assertEquals("Jazz", placed("instrumental jazz"))
        assertEquals("Electronic / Techno", placed("melodic techno"))
        assertEquals("Hip-Hop / Drill", placed("brooklyn drill"))
    }

    @Test
    fun `the longest style a tag contains is the one it is`() {
        assertEquals("Electronic / Minimal Techno", placed("dark minimal techno"))
    }

    @Test
    fun `and is written either way`() {
        assertEquals("Electronic / Drum and Bass", placed("drum & bass"))
        assertEquals("R&B & Soul / R&B", placed("r&b"))
        assertEquals("R&B & Soul / Rhythm & Blues", placed("rhythm and blues"))
    }

    @Test
    fun `a tag that is no kind of music has no place`() {
        for (tag in listOf("british", "2026", "seen live", "")) assertNull(tag, Genres.place(tag))
    }

    @Test
    fun `a record is filed under the genre of its most chosen tag`() {
        val okComputer = listOf("art rock" to 15, "alternative rock" to 22, "rock" to 12, "british" to 40)
        assertEquals("Alt. & Indie", Genres.parent(okComputer)?.title)
        val tied = listOf("pop" to 3, "techno" to 3, "house" to 2)
        assertEquals("of two chosen as often, the one with more behind it", "Electronic", Genres.parent(tied)?.title)
        assertNull(Genres.parent(listOf("british" to 9)))
        assertNull(Genres.parent(emptyList()))
    }

    @Test
    fun `a genre is searched for by its word, and by the styles that word would miss`() {
        val terms = Genres.searchTerms(Genres.genre("rock")!!)
        assertTrue("rock" in terms && "krautrock" in terms)
        assertTrue("\"rock\" already finds it", "hard rock" !in terms)
    }
}
