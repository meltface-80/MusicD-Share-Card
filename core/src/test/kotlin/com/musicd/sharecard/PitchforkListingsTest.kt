package com.musicd.sharecard

import com.musicd.sharecard.PitchforkFixtures.indexPage
import com.musicd.sharecard.PitchforkFixtures.indexed
import com.musicd.sharecard.meta.Pitchfork
import com.musicd.sharecard.meta.PitchforkListings
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Reading Pitchfork's page of recent reviews, and its RSS feed. */
class PitchforkListingsTest {

    // ---------------------------------------------------------------- the feed

    private fun feed(vararg titleAndSlug: Pair<String, String>) = """
        <?xml version="1.0" encoding="UTF-8"?>
        <rss version="2.0"><channel>
        ${titleAndSlug.joinToString("") { (title, slug) ->
            "<item><title><![CDATA[$title]]></title>" +
                "<link>https://pitchfork.com/reviews/albums/$slug/</link></item>"
        }}
        <item><title>Some news story</title>
          <link>https://pitchfork.com/news/something/</link></item>
        </channel></rss>
    """.trimIndent()

    @Test
    fun `the feed gives a URL for every album it carries`() {
        val items = PitchforkListings.readFeed(
            feed("Sable, Fable" to "bon-iver-sable-fable", "Mezzanine" to "massive-attack-mezzanine")
        )
        assertEquals(2, items.size)
        assertEquals("Sable, Fable", items[0].album)
        assertEquals("https://pitchfork.com/reviews/albums/bon-iver-sable-fable/", items[0].url)
    }

    @Test
    fun `anything that is not an album review is left out of the feed`() {
        val items = PitchforkListings.readFeed(feed("Sable, Fable" to "bon-iver-sable-fable"))
        assertTrue(items.none { it.url.contains("/news/") })
    }

    @Test
    fun `a feed with nothing in it is not an error`() {
        assertTrue(PitchforkListings.readFeed("").isEmpty())
        assertTrue(PitchforkListings.readFeed("<rss><channel></channel></rss>").isEmpty())
    }

    @Test
    fun `a title with markup in it comes back as text`() {
        val xml = "<rss><channel><item><title>Kid A &amp; Amnesiac</title>" +
            "<link>https://pitchfork.com/reviews/albums/radiohead-kid-a-amnesiac/</link>" +
            "</item></channel></rss>"
        assertEquals("Kid A & Amnesiac", PitchforkListings.readFeed(xml)[0].album)
    }

    // --------------------------------------------------------------- the index

    private fun reviewsIn(state: String) =
        PitchforkListings.collectReviews(JSONObject(state), Pitchfork.HOST)

    @Test
    fun `the score comes out of Pitchfork's own index`() {
        val state = PitchforkListings.extractPreloadedState(PitchforkFixtures.lorelei)
        assertNotNull("the preloaded state was not found", state)
        val items = reviewsIn(state!!)
        assertEquals(1, items.size)
        assertEquals("The Singer in My Band", items[0].album)
        assertEquals("This Is Lorelei", items[0].artist)
        assertEquals(8.0, items[0].score!!, 0.001)
        assertTrue(items[0].url.endsWith("/reviews/albums/this-is-lorelei-the-singer-in-my-band/"))
    }

    @Test
    fun `a review is recognised by its shape, not by where the page put it`() {
        val buried = """<html><script>window.__PRELOADED_STATE__ = {"a":{"b":[{"c":{"d":[
            ${indexed("Post", "Björk", "bjork-post", "9.0")}
        ]}}]}};</script></html>"""
        val items = reviewsIn(PitchforkListings.extractPreloadedState(buried)!!)
        assertEquals(1, items.size)
        assertEquals(9.0, items[0].score!!, 0.001)
    }

    @Test
    fun `the preloaded state survives a brace inside a review's own text`() {
        val html = """<html><script>window.__PRELOADED_STATE__ = {"t":"a } b {","items":[
            ${indexed("Kid A", "Radiohead", "radiohead-kid-a", "10.0")}
        ]};</script></html>"""
        val state = PitchforkListings.extractPreloadedState(html)!!
        assertTrue("the scan stopped early: $state", state.endsWith("]}"))
        assertEquals(10.0, reviewsIn(state)[0].score!!, 0.001)
    }

    @Test
    fun `Best New Music comes through the index too`() {
        val html = indexPage(
            indexed("Ants From Up There", "Black Country, New Road", "x-y", "9.0", bnm = true)
        )
        assertTrue(reviewsIn(PitchforkListings.extractPreloadedState(html)!!)[0].isBestNewMusic)
    }

    @Test
    fun `a page with no preloaded state is not an error`() {
        assertNull(PitchforkListings.extractPreloadedState("<html><body>nothing</body></html>"))
        assertNull(PitchforkListings.extractPreloadedState(""))
    }
}
