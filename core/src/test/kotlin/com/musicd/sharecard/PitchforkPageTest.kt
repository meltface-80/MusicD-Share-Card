package com.musicd.sharecard

import com.musicd.sharecard.PitchforkFixtures.modernPage
import com.musicd.sharecard.PitchforkFixtures.page
import com.musicd.sharecard.PitchforkFixtures.reviewFromPage
import com.musicd.sharecard.meta.PitchforkPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Reading the score off a review page, and refusing the page of another record. */
class PitchforkPageTest {

    @Test
    fun `the score comes out of the page's JSON-LD`() {
        val review = reviewFromPage(
            page("\"8.7\""),
            "https://pitchfork.com/reviews/albums/slint-spiderland/",
            "Spiderland", "Slint"
        )
        assertNotNull(review)
        assertEquals(8.7, review!!.score!!, 0.001)
        assertTrue(!review.isBestNewMusic)
    }

    @Test
    fun `Best New Music is a page-level flag`() {
        val review = reviewFromPage(
            page("9.1", "<div class=\"bnm\">Best New Music</div>"),
            "https://pitchfork.com/reviews/albums/nas-illmatic/",
            "Illmatic", "Nas"
        )
        assertTrue(review!!.isBestNewMusic)
    }

    @Test
    fun `a page for a different artist is refused`() {
        // Two records can share a title.
        assertNull(
            reviewFromPage(
                page("7.0"),
                "https://pitchfork.com/reviews/albums/weezer-blue/",
                "Blue", "Joni Mitchell"
            )
        )
    }

    @Test
    fun `a page with no rating is a miss`() {
        assertNull(
            reviewFromPage(
                "<html><body>no review here</body></html>",
                "https://pitchfork.com/reviews/albums/slint-spiderland/",
                "Spiderland", "Slint"
            )
        )
    }

    @Test
    fun `a score outside 0 to 10 is not a score`() {
        assertNull(
            reviewFromPage(
                page("87"),
                "https://pitchfork.com/reviews/albums/slint-spiderland/",
                "Spiderland", "Slint"
            )
        )
    }

    @Test
    fun `an accented artist still matches its unaccented slug`() {
        val review = reviewFromPage(
            page("9.0"),
            "https://pitchfork.com/reviews/albums/bjork-homogenic/",
            "Homogenic", "Björk"
        )
        assertNotNull("Björk must match the slug 'bjork'", review)
    }

    // ----------------------------------------------- the two shapes of a rating

    @Test
    fun `a score inside Pitchfork's ratingValue object is read`() {
        val review = reviewFromPage(
            modernPage("8.5"),
            "https://pitchfork.com/reviews/albums/this-is-lorelei-the-singer-in-my-band/",
            "The Singer in My Band", "This Is Lorelei"
        )
        assertNotNull("the object form is the one Pitchfork publishes", review)
        assertEquals(8.5, review!!.score!!, 0.001)
        assertTrue(!review.isBestNewMusic)
    }

    @Test
    fun `the older scalar form still works`() {
        val review = reviewFromPage(
            page("\"10.0\""),
            "https://pitchfork.com/reviews/albums/slint-spiderland/",
            "Spiderland", "Slint"
        )
        assertEquals(10.0, review!!.score!!, 0.001)
    }

    @Test
    fun `Best New Music comes from the flag beside the score`() {
        val yes = reviewFromPage(
            modernPage("8.5", bnm = true),
            "https://pitchfork.com/reviews/albums/a-b/", "B", "A"
        )
        assertTrue(yes!!.isBestNewMusic)
    }

    @Test
    fun `Pitchfork's own navigation does not make every record Best New Music`() {
        // Those words are in the navigation of every page there.
        val review = reviewFromPage(
            modernPage("6.8", bnm = false, extra = "<nav><a href=\"/best/\">Best New Music</a></nav>"),
            "https://pitchfork.com/reviews/albums/a-b/", "B", "A"
        )
        assertNotNull(review)
        assertTrue("the nav link is not this record's flag", !review!!.isBestNewMusic)
    }

    @Test
    fun `a page with no rating at all reports no score, not a wrong artist`() {
        val noScore = PitchforkPage.read(
            "<html><body>nothing here</body></html>",
            "https://pitchfork.com/reviews/albums/this-is-lorelei-the-singer-in-my-band/",
            "The Singer in My Band", "This Is Lorelei"
        )
        assertTrue("$noScore", noScore is PitchforkPage.Outcome.NoScore)

        val wrongArtist = PitchforkPage.read(
            modernPage("8.5"),
            "https://pitchfork.com/reviews/albums/somebody-else-the-singer-in-my-band/",
            "The Singer in My Band", "This Is Lorelei"
        )
        assertTrue("$wrongArtist", wrongArtist is PitchforkPage.Outcome.WrongArtist)
    }
}
