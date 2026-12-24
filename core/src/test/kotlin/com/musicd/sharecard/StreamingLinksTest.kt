package com.musicd.sharecard

import com.musicd.sharecard.meta.StreamingLinks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

/**
 * The links out to the streaming services: their encoding, storefront and shape.
 * Which app answers which host can only be seen on a phone.
 */
class StreamingLinksTest {

    private fun urls(artist: String?, album: String, locale: Locale = Locale.UK) =
        StreamingLinks.forAlbum(artist, album, locale).associate { it.service to it.url }

    @Test
    fun `every service is offered, in one order, for one record`() {
        assertEquals(
            listOf("qobuz", "tidal", "spotify", "apple", "amazon", "deezer", "bandcamp"),
            StreamingLinks.forAlbum("TOOL", "Ænima").map { it.service }
        )
        assertEquals(
            listOf(
                "Qobuz", "TIDAL", "Spotify", "Apple Music", "Amazon Music", "Deezer", "Bandcamp"
            ),
            StreamingLinks.forAlbum("TOOL", "Ænima").map { it.name }
        )
    }

    @Test
    fun `nothing is linked when there is nothing to search for`() {
        assertNull(StreamingLinks.searchQuery(null, ""))
        assertNull(StreamingLinks.searchQuery("   ", "  "))
        assertTrue(StreamingLinks.forAlbum(null, "").isEmpty())
        assertTrue(StreamingLinks.forAlbum(null, "Spirit of Eden").isNotEmpty())
    }

    @Test
    fun `a space is percent-encoded and never a plus`() {
        // Some of the services have the query in the path, where a plus is a plus.
        val q = StreamingLinks.searchQuery("Sigur Rós", "Ágætis byrjun")!!
        assertFalse("a plus would be searched for literally in a path", q.contains("+"))
        assertTrue(q.contains("%20"))

        for ((service, url) in urls("Sigur Rós", "Ágætis byrjun")) {
            assertFalse("$service must not carry a raw space", url.contains(" "))
            assertFalse("$service must not carry a form-encoded space", url.contains("+"))
        }
    }

    @Test
    fun `a slash is spent as a space rather than encoded`() {
        // As %2F it becomes two path segments at Qobuz, which then finds nothing.
        val q = StreamingLinks.searchQuery("AC/DC", "Back in Black")!!
        assertEquals("AC%20DC%20Back%20in%20Black", q)
        assertFalse(q.contains("%2F", ignoreCase = true))
        assertEquals("AC%20DC", StreamingLinks.searchQuery("AC\\DC", "")!!)
    }

    @Test
    fun `the characters that break a URL are encoded`() {
        val q = StreamingLinks.searchQuery("Godspeed You! Black Emperor", "F#A#∞")!!
        assertFalse("a bare # would truncate every one of these URLs", q.contains("#"))
        assertFalse(StreamingLinks.searchQuery("Q&A", "R&B")!!.contains("&"))
    }

    @Test
    fun `the Qobuz storefront is one Qobuz actually sells in`() {
        // An unknown storefront is a 404 at Qobuz.
        assertEquals("gb-en", StreamingLinks.storefront(Locale.UK))
        assertEquals("fr-fr", StreamingLinks.storefront(Locale.FRANCE))
        assertEquals("jp-ja", StreamingLinks.storefront(Locale.JAPAN))
        // There is no be-en, but Qobuz does sell in Belgium.
        assertEquals("be-fr", StreamingLinks.storefront(Locale.forLanguageTag("en-BE")))
        // Not sold there, and a device that does not say where it is.
        assertEquals("us-en", StreamingLinks.storefront(Locale.forLanguageTag("en-ZW")))
        assertEquals("us-en", StreamingLinks.storefront(Locale.forLanguageTag("en")))
    }

    @Test
    fun `Qobuz is linked on the host that reaches a browser`() {
        // The app claims every path on open.qobuz.com and has no screen for a search.
        val qobuz = urls("TOOL", "Ænima")["qobuz"]!!
        assertFalse(qobuz.contains("open.qobuz.com"))
        assertTrue(qobuz.startsWith("https://www.qobuz.com/gb-en/search/?q="))
    }

    @Test
    fun `every link is https`() {
        for ((service, url) in urls("Talk Talk", "Laughing Stock")) {
            assertTrue("$service is not https: $url", url.startsWith("https://"))
        }
    }

    @Test
    fun `each service gets the query where that service expects it`() {
        val links = urls("Talk Talk", "Laughing Stock")
        val q = "Talk%20Talk%20Laughing%20Stock"
        assertEquals("https://www.qobuz.com/gb-en/search/?q=$q", links["qobuz"])
        assertEquals("https://tidal.com/search?q=$q", links["tidal"])
        assertEquals("https://open.spotify.com/search/$q", links["spotify"])
        assertEquals("https://music.apple.com/search?term=$q", links["apple"])
        assertEquals("https://music.amazon.com/search/$q", links["amazon"])
        assertEquals("https://www.deezer.com/search/$q", links["deezer"])
        assertEquals("https://bandcamp.com/search?q=$q&item_type=a", links["bandcamp"])
    }

    @Test
    fun `the settings list and the link row name the same services`() {
        // One is the switches in the settings and the other is the row under the card.
        val offered = StreamingLinks.services().map { it.service }
        val drawn = StreamingLinks.forAlbum("Slint", "Spiderland").map { it.service }
        assertEquals(offered, drawn)
    }
}
