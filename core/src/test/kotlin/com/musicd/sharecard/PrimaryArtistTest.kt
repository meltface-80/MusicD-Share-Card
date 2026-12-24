package com.musicd.sharecard

import com.musicd.sharecard.library.Normalize
import com.musicd.sharecard.meta.Reviews
import com.musicd.sharecard.meta.StreamingLinks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The first act of a long credit, and a title without its edition.
 *
 * Both are what a search box gets. Cutting too much finds nothing, or another record,
 * so the names that must stay whole are here beside the ones that are cut.
 */
class PrimaryArtistTest {

    private val fourNames = "Stan Getz / Cal Tjader / Alan Jay Lerner / Frederick Loewe"

    @Test
    fun `a slash-separated credit is cut to its first act`() {
        assertEquals("Stan Getz", Normalize.primaryArtist(fourNames))
        assertEquals("Stan Getz", Normalize.primaryArtist("Stan Getz / Cal Tjader"))
    }

    @Test
    fun `a featured act is dropped`() {
        assertEquals("Jay Z", Normalize.primaryArtist("Jay Z feat. Alicia Keys"))
        assertEquals("Jay Z", Normalize.primaryArtist("Jay Z ft Alicia Keys"))
        assertEquals("Jay Z", Normalize.primaryArtist("Jay Z Featuring Alicia Keys"))
    }

    @Test
    fun `a semicolon separates`() {
        assertEquals("Stan Getz", Normalize.primaryArtist("Stan Getz;Cal Tjader"))
    }

    @Test
    fun `a name that is not a list comes back whole`() {
        assertEquals("AC/DC", Normalize.primaryArtist("AC/DC"))
        // Each of these is one act.
        assertEquals("Nick Cave & the Bad Seeds", Normalize.primaryArtist("Nick Cave & the Bad Seeds"))
        assertEquals("Simon & Garfunkel", Normalize.primaryArtist("Simon & Garfunkel"))
        assertEquals("Earth, Wind & Fire", Normalize.primaryArtist("Earth, Wind & Fire"))
        assertEquals("Sleeping with Sirens", Normalize.primaryArtist("Sleeping with Sirens"))
        assertEquals("Aphex Twin", Normalize.primaryArtist("Aphex Twin"))
    }

    @Test
    fun `nothing in means nothing out`() {
        assertEquals("", Normalize.primaryArtist(null))
        assertEquals("", Normalize.primaryArtist("   "))
        // The whole string is better than an empty search box.
        assertEquals("/ Cal Tjader", Normalize.primaryArtist("/ Cal Tjader"))
    }

    @Test
    fun `the AllMusic artist chip searches for one act`() {
        val url = Reviews.artistUrl(fourNames)
        assertEquals("https://www.allmusic.com/search/artists/Stan%20Getz", url)
    }

    @Test
    fun `every service chip searches for one act`() {
        val links = StreamingLinks.forAlbum(fourNames, "Cal Tjader-Stan Getz Sextet")
        assertTrue("no links were built at all", links.isNotEmpty())
        for (link in links) {
            assertTrue(
                "${link.name} still carries the whole four-name credit: ${link.url}",
                !link.url.contains("Lerner") && !link.url.contains("Loewe")
            )
            assertTrue(
                "${link.name} lost the act it should search for: ${link.url}",
                link.url.contains("Stan%20Getz")
            )
        }
    }

    @Test
    fun `the AllMusic album chip searches for one act`() {
        val url = Reviews.albumUrl(fourNames, "Cal Tjader-Stan Getz Sextet")
        assertEquals(
            "https://www.allmusic.com/search/albums/" +
                "Stan%20Getz%20Cal%20Tjader-Stan%20Getz%20Sextet",
            url
        )
    }

    @Test
    fun `AC-DC keeps both halves of its name in a search`() {
        // The slash becomes a space, after the name has come through whole.
        val links = StreamingLinks.forAlbum("AC/DC", "Back in Black")
        assertTrue(
            "AC/DC lost half its name: ${links.first().url}",
            links.all { it.url.contains("AC%20DC%20Back%20in%20Black") }
        )
    }

    // --------------------------------------------- the edition on the end

    @Test
    fun `an edition on the end comes off`() {
        assertEquals("Ignition", Normalize.stripEdition("Ignition (2008 Remaster)"))
        assertEquals("Spiderland", Normalize.stripEdition("Spiderland (Remastered)"))
        assertEquals("Abbey Road", Normalize.stripEdition("Abbey Road [Super Deluxe Edition]"))
        assertEquals("Dookie", Normalize.stripEdition("Dookie (Deluxe Edition) (Remastered)"))
    }

    @Test
    fun `every way of selling a record again comes off`() {
        for (edition in listOf(
            "(2015 Remaster)", "(Limited Edition)", "[Remastered]", "(Remastered 2009)", "(Digitally Re-Mastered)",
            "(Deluxe)", "(Super Deluxe)", "(Expanded Edition)", "(Bonus Track Version)", "(40th Anniversary)",
            "(Collector's Edition)", "(Reissue)", "(Re-Issue)", "(2011 Re-Release)", "(Édition Deluxe)",
            "(Edición Especial)", "(2019 Mix)", "(2018 Remix)", "(Mono)", "[Box Set]",
            "(Legacy Edition) [2015 Remaster]", "(Limited)"
        )) assertEquals(edition, "Aja", Normalize.albumName("Aja $edition"))
        assertEquals("Aja", Normalize.albumName("Aja [24/96] (Remastered) • FLAC"))
    }

    @Test
    fun `another recording is another record`() {
        for (name in listOf(
            "Aja (Live)", "Aja (Demos)", "Aja (Remixes)", "Aja (Acoustic)", "Aja (Original Motion Picture Soundtrack)",
            "Aja (Vol. 2)", "Aja (Unlimited)", "Aja (Monologue)", "Aja (Come Clean)", "Aja (Repression)",
            "Fearless (Taylor's Version)", "Weezer (Blue Album)", "Special Edition"
        )) assertEquals(name, Normalize.albumName(name))
    }

    @Test
    fun `a bracket that is part of the name stays`() {
        assertEquals(
            "(What's the Story) Morning Glory?",
            Normalize.stripEdition("(What's the Story) Morning Glory?")
        )
        assertEquals("Red (Taylor's Version)", Normalize.stripEdition("Red (Taylor's Version)"))
        assertEquals("( )", Normalize.stripEdition("( )"))
        assertEquals("Hefty Fine", Normalize.stripEdition("Hefty Fine"))
    }

    @Test
    fun `the library's plain title still matches the suggestion's dressed-up one`() {
        // What Roon answers is compared with the title as the suggestion spells it.
        assertTrue(Normalize.namesOverlap("Ignition", "Ignition (2008 Remaster)"))
        assertTrue(Normalize.namesOverlap("Ignition (2008 Remaster)", "Ignition"))
    }
}
