package com.musicd.sharecard

import com.musicd.sharecard.roon.RoonSearch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What is typed into Roon's search box for a record.
 *
 * A suggestion carries the name of whichever pressing Deezer sells, and a library
 * seldom has the record under that name.
 */
class RoonSearchTest {

    // ------------------------------------------------------------- one search

    @Test
    fun `the edition a service tacked on does not go into Roon's search`() {
        assertEquals(
            "The Offspring Ignition",
            RoonSearch.input("Ignition (2008 Remaster)", "The Offspring")
        )
        assertEquals(
            "Slint Spiderland",
            RoonSearch.input("Spiderland [Remastered]", "Slint")
        )
    }

    @Test
    fun `only the first credited act goes into Roon's search`() {
        assertEquals(
            "Stan Getz Cal Tjader-Stan Getz Sextet",
            RoonSearch.input(
                "Cal Tjader-Stan Getz Sextet",
                "Stan Getz / Cal Tjader / Alan Jay Lerner / Frederick Loewe"
            )
        )
    }

    @Test
    fun `a plain record goes in exactly as it is`() {
        assertEquals(
            "Bloodhound Gang Hefty Fine",
            RoonSearch.input("Hefty Fine", "Bloodhound Gang")
        )
        // A bracket that is part of the name is not an edition.
        assertEquals(
            "Oasis (What's the Story) Morning Glory?",
            RoonSearch.input("(What's the Story) Morning Glory?", "Oasis")
        )
        assertEquals("Hefty Fine", RoonSearch.input("Hefty Fine", ""))
    }

    // ------------------------------------------------- the searches, in order

    @Test
    fun `the ladder asks the most specific form first`() {
        val q = RoonSearch.queries("Rattle And Hum", "U2")
        assertEquals("U2 Rattle And Hum", q.first())
        assertTrue("the album alone is worth asking: an artist is extra words to fail on",
            q.contains("Rattle And Hum"))
    }

    @Test
    fun `a stripped edition is asked before the spelling the suggestion used`() {
        val q = RoonSearch.queries("Ignition (2008 Remaster)", "The Offspring")
        assertEquals(
            listOf(
                "The Offspring Ignition",
                "Ignition",
                "The Offspring Ignition (2008 Remaster)",
                "Ignition (2008 Remaster)"
            ),
            q
        )
    }

    @Test
    fun `a plain record costs exactly one search`() {
        // Nothing to strip, so there are only the two forms, and a record that is in
        // the library is found by the first.
        assertEquals(listOf("Bloodhound Gang Hefty Fine", "Hefty Fine"),
            RoonSearch.queries("Hefty Fine", "Bloodhound Gang"))
    }

    @Test
    fun `no artist still searches for the record`() {
        assertEquals(listOf("Hefty Fine"), RoonSearch.queries("Hefty Fine", ""))
    }
}
