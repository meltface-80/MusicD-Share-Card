package com.musicd.sharecard

import com.musicd.sharecard.genre.Focus
import com.musicd.sharecard.genre.Genres
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What a choice of genres lets on to Discover, and what it keeps off. */
class FocusTest {

    private fun focus(with: String = "", without: String = "") = Focus.parse(with, without)

    private fun Focus.takes(vararg tags: String) = admits(tags.toList())

    @Test
    fun `no choice lets everything in`() {
        assertTrue(Focus.NONE.takes("jazz"))
        assertTrue(Focus.NONE.takes())
    }

    @Test
    fun `a genre asked for brings all its styles and nothing else`() {
        val jazz = focus(with = "jazz")
        assertTrue(jazz.takes("jazz"))
        assertTrue(jazz.takes("hard bop"))
        assertFalse(jazz.takes("techno"))
    }

    @Test
    fun `a style can be left out of a genre that is asked for`() {
        val alt = focus(with = "alt", without = "alt:Emo")
        assertTrue(alt.takes("shoegaze"))
        assertFalse(alt.takes("indie rock", "emo"))
    }

    @Test
    fun `a style can be asked for without its genre`() {
        val shoegaze = focus(with = "alt:Shoegaze")
        assertTrue(shoegaze.takes("shoegaze", "indie rock"))
        assertFalse(shoegaze.takes("indie rock"))
    }

    @Test
    fun `a genre left out keeps a record away whatever else it is`() {
        val focus = focus(with = "jazz", without = "metal")
        assertFalse(focus.takes("jazz", "black metal"))
        assertTrue(focus.takes("jazz", "blues"))
    }

    @Test
    fun `a style asked for is the exception to its own genre, and to no other`() {
        val focus = focus(with = "alt:Shoegaze", without = "alt,metal")
        assertTrue(focus.takes("shoegaze", "indie rock"))
        assertFalse(focus.takes("indie rock"))
        assertFalse(focus.takes("shoegaze", "black metal"))
    }

    @Test
    fun `a genre beside one of its own styles says nothing more`() {
        assertTrue(focus(with = "alt:Shoegaze", without = "").takes("shoegaze"))
        assertEquals("Hard Bop", focus(with = "jazz").nameFor(listOf("jazz", "hard bop")))
        assertEquals("Jazz", focus(with = "jazz").nameFor(listOf("jazz")))
    }

    @Test
    fun `an untagged record is not what was asked for, and is not what was refused`() {
        assertFalse(focus(with = "jazz").takes())
        assertFalse(focus(with = "jazz").takes("british"))
        assertTrue(focus(without = "metal").takes())
    }

    @Test
    fun `names are read as the table spells them, and strange ones passed over`() {
        assertEquals(
            setOf("jazz", "alt:Shoegaze"),
            focus(with = "jazz,alt:shoegaze,polka,alt:Yodelling,").with
        )
        assertTrue(Focus.parse(null, null).isEmpty)
    }

    @Test
    fun `the same choices are the same focus in any order`() {
        assertEquals(focus(with = "jazz,blues").key, focus(with = "blues,jazz").key)
        assertTrue(focus(with = "jazz").key != focus(without = "jazz").key)
    }

    @Test
    fun `each choice gives a style in turn, and a genre gives all it was not told to leave out`() {
        val styles = focus(with = "blues,alt:Shoegaze", without = "blues:Boogie-Woogie").styles()
        assertEquals(listOf("Shoegaze", "Acoustic Blues", "British Blues"), styles.take(3))
        assertEquals("eleven of the twelve, and the one", 12, styles.size)
    }

    @Test
    fun `leaving genres out is asking for all the others, less what else was left out`() {
        val styles = focus(without = "jazz,rock,alt:Emo").styles()
        for (genre in Genres.ALL) for (style in genre.styles) {
            val wanted = genre.key != "jazz" && genre.key != "rock" && style != "Emo"
            if (wanted) assertTrue(style, style in styles)
        }
        assertFalse("Emo" in styles)
        assertTrue("nothing chosen is nothing to look for", Focus.NONE.styles().isEmpty())
    }

    @Test
    fun `turn by turn every style of every genre comes first`() {
        for (genre in Genres.ALL) {
            val focus = focus(with = genre.key)
            assertEquals(genre.styles.toSet(), genre.styles.indices.map { focus.styles(it).first() }.toSet())
        }
    }
}
