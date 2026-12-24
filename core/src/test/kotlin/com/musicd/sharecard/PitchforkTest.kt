package com.musicd.sharecard

import com.musicd.sharecard.PitchforkFixtures.FEED
import com.musicd.sharecard.PitchforkFixtures.INDEX
import com.musicd.sharecard.PitchforkFixtures.client
import com.musicd.sharecard.PitchforkFixtures.indexPage
import com.musicd.sharecard.PitchforkFixtures.indexed
import com.musicd.sharecard.PitchforkFixtures.page
import com.musicd.sharecard.PitchforkFixtures.withPitchfork
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A whole lookup against a server standing in for Pitchfork: which places are asked and
 * in what order, what the diagnostics say about it, and what is kept afterwards.
 */
class PitchforkTest {

    // --------------------------------------------------------------- the order

    @Test
    fun `a review Pitchfork filed under another slug is found through the feed`() {
        // The names make /bon-iver-sable-fable/ and the review is at another address.
        val realPath = "/reviews/albums/bon-iver-sable-fable-2025/"
        withPitchfork(emptyMap()) { fake, host ->
            fake.pages = mapOf(
                FEED to """<rss><channel><item><title><![CDATA[Sable, Fable]]></title>
                    <link>$host$realPath</link></item></channel></rss>""",
                realPath to page("\"8.6\"")
            )
            val review = client(host).reviewFor("Sable, Fable", "Bon Iver")
            assertNotNull("the feed should have found it", review)
            assertEquals(8.6, review!!.score!!, 0.001)
            assertTrue(review.url.endsWith(realPath))
        }
    }

    @Test
    fun `an album too old for the index falls through to its own review page`() {
        val path = "/reviews/albums/slint-spiderland/"
        withPitchfork(mapOf(path to page("\"10.0\""))) { fake, host ->
            val review = client(host).reviewFor("Spiderland", "Slint")
            assertNotNull(review)
            assertEquals(10.0, review!!.score!!, 0.001)
            // The feed is not asked, because the page had the score.
            assertEquals(listOf(INDEX, path), fake.asked)
        }
    }

    @Test
    fun `the edition is stripped before the feed is ever asked, index first`() {
        val path = "/reviews/albums/bjork-post/"
        withPitchfork(mapOf(path to page("\"9.0\""))) { fake, host ->
            val review = client(host).reviewFor("Post (Deluxe Edition)", "Björk")
            assertNotNull("the edition suffix should not have hidden it", review)
            assertEquals(9.0, review!!.score!!, 0.001)
            assertEquals(
                listOf(INDEX, "/reviews/albums/bjork-post-deluxe-edition/", path),
                fake.asked
            )
        }
    }

    @Test
    fun `a record nobody reviewed costs three tries and then stops`() {
        withPitchfork(mapOf(FEED to "<rss><channel></channel></rss>")) { fake, host ->
            val pf = client(host)
            assertNull(pf.reviewFor("Nonexistent Album Xyzzy", "Zzzz"))
            val before = fake.asked.size
            assertNull(pf.reviewFor("Nonexistent Album Xyzzy", "Zzzz"))
            assertEquals("a cached miss must not be re-fetched", before, fake.asked.size)
            assertTrue(pf.attempts().isNotEmpty())
        }
    }

    @Test
    fun `the index is consulted before the review page is ever fetched`() {
        withPitchfork(mapOf(INDEX to PitchforkFixtures.lorelei)) { fake, host ->
            val review = client(host).reviewFor("The Singer in My Band", "This Is Lorelei")
            assertNotNull("the index should have answered it", review)
            assertEquals(8.0, review!!.score!!, 0.001)
            assertTrue(review.url.endsWith("/reviews/albums/this-is-lorelei-the-singer-in-my-band/"))
            assertEquals("one request, and it was the index", listOf(INDEX), fake.asked)
        }
    }

    @Test
    fun `the index is not allowed to answer for a different artist`() {
        val other = indexPage(indexed("Mezzanine", "Somebody Else", "somebody-else-mezzanine", "6.0"))
        withPitchfork(mapOf(INDEX to other)) { _, host ->
            assertNull(client(host).reviewFor("Mezzanine", "Massive Attack"))
        }
    }

    // ----------------------------------------------- why the index did not answer

    /** What the diagnostics say after asking for [title] with [index] as the index page. */
    private fun notesFor(index: String?, title: String = "Dreamstate"): List<String> {
        val pages = if (index == null) emptyMap() else mapOf(INDEX to index)
        return withPitchfork(pages) { _, host ->
            val pf = client(host)
            pf.reviewFor(title, "Kelly Lee Owens")
            pf.attempts()
        }
    }

    @Test
    fun `an unreadable index and a record not in it never read the same`() {
        val unreachable = notesFor(index = null).joinToString("\n")
        val missing = notesFor(
            indexPage(indexed("Something Else", "Another Act", "another-act-something-else", "7.1"))
        ).joinToString("\n")

        assertTrue("a broken index must say so", unreachable.contains("could not be fetched"))
        assertFalse(
            "a broken index must not claim the record is simply absent",
            unreachable.contains("has no \"Dreamstate\"")
        )
        assertTrue("a healthy index that lacks it must say that instead", missing.contains("has no \"Dreamstate\""))
        assertFalse(
            "a healthy index must not read as unreachable",
            missing.contains("could not be fetched")
        )
    }

    @Test
    fun `a record missing from the index is reported with how many were looked at`() {
        val two = indexPage(indexed("One", "A", "a-one", "7.0"), indexed("Two", "B", "b-two", "8.0"))
        val note = notesFor(two).first { it.contains("the index") }
        assertTrue(note, note.contains("(2)"))
        assertTrue(note, note.contains("Dreamstate"))
    }

    @Test
    fun `an index whose blob moved says that, not that it was empty`() {
        val notes = notesFor("<html><body>no blob here</body></html>").joinToString("\n")
        assertTrue(notes, notes.contains("no preloaded state"))
    }

    @Test
    fun `an index that parses to nothing is distinguished from one that would not parse`() {
        val notes = notesFor(
            "<html><script>window.__PRELOADED_STATE__ = {\"nothing\":true};</script></html>"
        ).joinToString("\n")
        assertTrue(notes, notes.contains("held no reviews"))
        assertFalse(notes, notes.contains("would not parse"))
    }

    @Test
    fun `an unreachable index is reported once, not once per spelling`() {
        // The title is looked up with its edition and without it.
        val notes = notesFor(index = null, title = "Dreamstate (Deluxe Edition)")
        assertEquals(
            "the index failed once; it must be said once",
            1,
            notes.count { it.contains("could not be fetched") }
        )
    }

    // ------------------------------------------------------- surviving a restart

    // A second client over the same store is what the app has after a restart.

    @Test
    fun `a score looked up once is still known after a restart`() {
        withPitchfork(mapOf(INDEX to PitchforkFixtures.lorelei)) { fake, host ->
            val store = PitchforkFixtures.MemoryStore()
            val first = client(host, store)
            assertEquals(8.0, first.reviewFor("The Singer in My Band", "This Is Lorelei")!!.score!!, 0.001)
            val asked = fake.asked.size
            assertTrue("nothing was fetched at all", asked > 0)

            val afterRestart = client(host, store)
            val review = afterRestart.reviewFor("The Singer in My Band", "This Is Lorelei")
            assertEquals(8.0, review!!.score!!, 0.001)
            assertEquals("it went back to Pitchfork for an answer it had", asked, fake.asked.size)
        }
    }

    @Test
    fun `a record Pitchfork never reviewed is remembered as such`() {
        withPitchfork(emptyMap()) { fake, host ->
            val store = PitchforkFixtures.MemoryStore()
            assertNull(client(host, store).reviewFor("Nope Xyzzy", "Zzzz"))
            val asked = fake.asked.size
            assertNull(client(host, store).reviewFor("Nope Xyzzy", "Zzzz"))
            assertEquals("a remembered miss must cost nothing", asked, fake.asked.size)
        }
    }
}
