package com.musicd.sharecard

import com.musicd.sharecard.discover.Editorial
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What the review feeds give: an artist, an album and a link for each record, and
 * nothing of the review itself. The feed is in its documented shape.
 */
class EditorialTest {

    private val nme = Editorial.FEEDS.first { it.name == "NME" }

    // -------------------------------------------------------- the headline

    @Test
    fun `NME quotes the album and dashes it off the artist`() {
        val record = "Wolf Alice" to "The Clearing"
        assertEquals(record, Editorial.split("Wolf Alice – ‘The Clearing’ review: a fine return"))
        assertEquals(record, Editorial.split("Wolf Alice - 'The Clearing' review"))
    }

    @Test
    fun `a headline that names no record is skipped rather than guessed at`() {
        // A wrong guess would put another record's sleeve under the review.
        assertNull(Editorial.split("Best albums of the year so far"))
        assertNull(Editorial.split("'Nothing before it' review"))
        assertNull(Editorial.split(""))
    }

    // ------------------------------------------------------------- the feed

    private val feed = """
        <rss><channel>
          <item>
            <title><![CDATA[Slint – ‘Spiderland’ review: still unmatched]]></title>
            <link>https://www.nme.com/reviews/album/slint-spiderland/?utm=x</link>
            <description><![CDATA[<p>Three paragraphs of somebody's writing.</p>]]></description>
            <media:content url="https://www.nme.com/wp-content/cover.jpg" />
          </item>
          <item>
            <title>The ‘50 best albums’ of the decade</title>
            <link>https://www.nme.com/features/lists/50-best/</link>
          </item>
          <item>
            <title>Low – ‘Things We Lost in the Fire’ review: a quiet triumph</title>
            <link>https://www.nme.com/reviews/album/low-things-we-lost/</link>
          </item>
        </channel></rss>
    """.trimIndent()

    @Test
    fun `only the album reviews are taken, by their own link`() {
        val rows = Editorial.parse(feed, nme)
        assertEquals(listOf("Spiderland", "Things We Lost in the Fire"), rows.map { it.album })
        assertEquals(listOf("Slint", "Low"), rows.map { it.artist })
        assertTrue(
            "a publisher putting a feature in a review feed is ordinary, and the " +
                "link's own path is what tells them apart",
            rows.none { it.album.contains("best albums") }
        )
    }

    @Test
    fun `the tracking query is not part of the link`() {
        assertEquals(
            "https://www.nme.com/reviews/album/slint-spiderland/",
            Editorial.parse(feed, nme).first().url
        )
    }

    @Test
    fun `not one word of the article is kept`() {
        val rows = Editorial.parse(feed, nme)
        val everything = rows.joinToString(" ") { "${it.artist} ${it.album} ${it.source} ${it.url}" }
        assertTrue(
            "the feed's description reached a field it should never reach",
            !everything.contains("paragraphs") && !everything.contains("somebody's writing")
        )
    }

    @Test
    fun `the publisher is named on every record it supplied`() {
        assertTrue(Editorial.parse(feed, nme).all { it.source == "NME" })
    }

    // ------------------------------------------------------------ the sleeve

    @Test
    fun `a sleeve is taken from wherever the feed puts one`() {
        assertEquals(
            "https://www.nme.com/wp-content/cover.jpg",
            Editorial.parse(feed, nme).first().art
        )
        assertEquals(
            "https://x/thumb.jpg",
            Editorial.imageIn("""<media:thumbnail url="https://x/thumb.jpg" />""")
        )
        assertEquals(
            "https://x/enc.jpg",
            Editorial.imageIn("""<enclosure url="https://x/enc.jpg" type="image/jpeg" />""")
        )
    }

    @Test
    fun `a record with no sleeve is still a record`() {
        assertNull(Editorial.parse(feed, nme)[1].art)
        assertEquals(2, Editorial.parse(feed, nme).size)
    }

    @Test
    fun `an http image is refused, because this page is served over https too`() {
        assertNull(Editorial.imageIn("""<media:content url="http://x/insecure.jpg" />"""))
    }

    @Test
    fun `nothing readable at all is an empty list, never a throw`() {
        assertTrue(Editorial.parse("", nme).isEmpty())
        assertTrue(Editorial.parse("<rss><channel></channel></rss>", nme).isEmpty())
        assertTrue(Editorial.parse("not xml at all", nme).isEmpty())
    }

    @Test
    fun `every feed is an album-review feed`() {
        // A feed that mixes in features and lists has headlines that name no record.
        assertTrue(Editorial.FEEDS.isNotEmpty())
        assertTrue(Editorial.FEEDS.all { it.url.startsWith("https://") })
        assertTrue(Editorial.FEEDS.all { it.mustContain.isNotBlank() })
    }

    // ------------------------------------------------------------- the shelf

    @Test
    fun `the feeds are read once an hour, not once a visit`() {
        val seen = ArrayList<String>()
        val press = Editorial(
            http = okhttp3.OkHttpClient(),
            userAgent = "test",
            fetchText = { url -> seen.add(url); feed }
        )
        assertEquals(2, press.recent().size)
        val first = seen.size
        assertTrue("the first read has to actually ask", first >= Editorial.FEEDS.size)
        press.recent()
        press.recent()
        assertEquals("and no read after it may ask again", first, seen.size)

        press.forget()
        press.recent()
        assertTrue("Refresh forces, like every other source here", seen.size > first)
    }
}
