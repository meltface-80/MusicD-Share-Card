package com.musicd.sharecard

import com.musicd.sharecard.genre.Focus
import com.musicd.sharecard.genre.Genres
import com.musicd.sharecard.genre.Years
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The decades Discover may be kept to. */
class YearsTest {

    @Test
    fun `from the first year of one decade to the last of the other`() {
        val years = Years.parse("1980", "2010")
        assertEquals(
            listOf(false, true, true, true, false),
            listOf("1979-12-31", "1980", "1999-05-01", "2019-12-31", "2020-01-01").map(years::admit)
        )
        assertTrue(Years.parse("1980", null).admit("2026-09-14"))
        assertTrue(Years.parse(null, "1980").admit("1959"))
        assertFalse(Years.parse(null, "1980").admit("1990"))
    }

    @Test
    fun `a record nobody can date is left out, but only when somebody asked for years`() {
        for (unknown in listOf(null, "", "????")) {
            assertFalse(Years.parse("1980", null).admit(unknown))
            assertTrue(Years.ANY.admit(unknown))
        }
    }

    @Test
    fun `the ends are read in either order, and what is no decade is an open end`() {
        assertEquals(Years(1980, 2010), Years.parse("2010", "1980"))
        assertEquals(Years.ANY, Years.parse("0", "1985"))
        assertEquals(Years.ANY, Years.parse("the eighties", null))
    }

    @Test
    fun `there are decades up to this one`() {
        assertEquals(listOf(1950, 1960, 1970, 1980, 1990, 2000, 2010, 2020), Years.upTo(2026))
        assertEquals(2030, Years.upTo(2030).last())
        assertEquals(listOf(2010, 2020), Years.parse("2010", null).decades(2026))
        assertTrue(Years.ANY.decades(2026).isEmpty())
    }

    @Test
    fun `years are a focus, and another one than the same genres without them`() {
        val dated = Focus.parse("jazz", null, "1980", "2010")
        assertFalse(Focus.parse(null, null, "1980", null).isEmpty)
        assertEquals(4, listOf(
            dated, Focus.parse("jazz", null), Focus.parse("jazz", null, "1980"), Focus.parse("jazz", null, null, "2010")
        ).map { it.key }.distinct().size)
    }

    @Test
    fun `years with no genre are every genre's but the ones left out`() {
        val focus = Focus.parse(null, "metal", "1980", null)
        val metal = Genres.genre("metal")!!.styles.toSet()
        val first = focus.styles().take(Genres.ALL.size - 1)
        assertEquals(Genres.ALL.size - 1, first.mapNotNull { Genres.place(it)?.genre }.distinct().size)
        assertTrue(focus.styles().none { it in metal })
        assertEquals("Hard Bop", focus.nameFor(listOf("hard bop")))
    }
}
