package com.musicd.sharecard

import com.musicd.sharecard.NewMusicFixtures.fresh
import com.musicd.sharecard.NewMusicFixtures.heard
import com.musicd.sharecard.NewMusicFixtures.like
import com.musicd.sharecard.NewMusicFixtures.mixedWindow
import com.musicd.sharecard.discover.FreshReleases
import com.musicd.sharecard.discover.NewMusic
import com.musicd.sharecard.library.Normalize
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which records of a ListenBrainz window belong on the Discover screen. */
class FreshReleasesTest {

    private fun parse(body: String, seeds: List<NewMusic.Seed>, refused: MutableMap<String, Int>? = null) =
        FreshReleases.by(seeds, FreshReleases.read(body), refused)

    // ----------------------------------------- the acts played, and acts like them

    private val window = """
        {"payload":{"releases":[
          {"artist_credit_name":"Ty Segall","release_name":"Another One",
           "release_date":"2026-09-11","release_group_primary_type":"Album"},
          {"artist_credit_name":"Ty Segall","release_name":"And Another",
           "release_date":"2026-09-12","release_group_primary_type":"Album"},
          {"artist_credit_name":"Oh Sees","release_name":"Something Else",
           "release_date":"2026-09-13","release_group_primary_type":"Album"},
          {"artist_credit_name":"Mikal Cronin","release_name":"A Third Thing",
           "release_date":"2026-09-14","release_group_primary_type":"Album"},
          {"artist_credit_name":"Nobody Relevant","release_name":"Unrelated",
           "release_date":"2026-09-15","release_group_primary_type":"Album"}
        ]}}
    """.trimIndent()

    @Test
    fun `a record by an act LIKE the one played is kept, and says so`() {
        val picks = parse(window, heard("Ty Segall") + like("Oh Sees", "Ty Segall"))
        assertTrue("the similar act's record is on the screen", picks.any { it.artist == "Oh Sees" })
        val widened = picks.first { it.artist == "Oh Sees" }
        assertEquals("Similar to Ty Segall", widened.why)
        assertFalse(
            "a similar act is not something you played, and the tile must not claim it",
            widened.heard
        )
    }

    @Test
    fun `the act you played still leads, and still says you played it`() {
        val picks = parse(window, heard("Ty Segall") + like("Oh Sees", "Ty Segall"))
        assertEquals("Ty Segall", picks.first().artist)
        assertEquals("Because you played Ty Segall", picks.first().why)
        assertTrue(picks.first().heard)
    }

    @Test
    fun `one record per act, however many it released`() {
        val picks = parse(window, heard("Ty Segall"))
        assertEquals(listOf("Another One"), picks.map { it.album })
    }

    @Test
    fun `acts you already play cannot fill the screen`() {
        // More acts with a new record than may lead: the rest go behind the similar one.
        val many = (1..8).joinToString(",") {
            """{"artist_credit_name":"Act $it","release_name":"Record $it",
                "release_group_primary_type":"Album"}"""
        }
        val body = """{"payload":{"releases":[$many,
            {"artist_credit_name":"Neighbour","release_name":"Widened",
             "release_group_primary_type":"Album"}]}}"""
        val seeds = heard(*(1..8).map { "Act $it" }.toTypedArray()) + like("Neighbour", "Act 1")
        val picks = parse(body, seeds)

        val firstTwelve = picks.take(NewMusic.WANTED)
        assertTrue(
            "a widened pick must reach the screen ahead of the 5th act you play",
            firstTwelve.indexOfFirst { it.artist == "Neighbour" } <= NewMusic.MAX_SAME_ACT
        )
        assertEquals(
            "exactly the cap leads, and the rest of the played acts go behind",
            NewMusic.MAX_SAME_ACT,
            picks.takeWhile { it.heard }.size
        )
    }

    @Test
    fun `nothing is lost when no similar acts are known`() {
        val picks = parse(window, heard("Ty Segall"))
        assertTrue(picks.isNotEmpty())
        assertTrue("every pick is one you played", picks.all { it.heard })
    }

    // --------------------------------------------------------- reading the window

    @Test
    fun `only records by acts this app has drawn a card for are kept`() {
        val picks = parse(fresh, heard("Slint"))
        assertEquals(
            "the endpoint answers with every release in the window; keeping the " +
                "ones whose act is in the history IS the feature",
            listOf("Spiderland II"), picks.map { it.album }
        )
        assertTrue(picks.first().heard)
        assertEquals("Because you played Slint", picks.first().why)
    }

    @Test
    fun `the act is matched by the same folding rule as everything else here`() {
        val picks = parse(fresh, heard("Bjork"))
        assertEquals(listOf("New One"), picks.map { it.album })
    }

    @Test
    fun `names that are the same act begin with the same word, whatever is left out of them`() {
        val names = listOf(
            "The Band", "Band", "Band of Horses", "Björk", "Bjork Band", "The Who", "Jay Z feat. Alicia Keys", "Jay-Z",
            "Low (band)", "Low", "!!!", "Oh Sees", "Thee Oh Sees", "Eagles", "Eagles of Death Metal", "Air",
            "Air Supply"
        )
        for (a in names) for (b in names) if (Normalize.namesOverlap(a, b)) {
            assertEquals("$a and $b", Normalize.firstWord(a), Normalize.firstWord(b))
        }
        assertEquals("horses", Normalize.firstWord("Band Horses"))
    }

    @Test
    fun `an act whose name only begins the same is somebody else`() {
        val body = """{"payload":{"releases":[{"artist_credit_name":"Black Flag","release_name":"Damaged",
            "release_group_primary_type":"Album"}]}}"""
        assertTrue(parse(body, heard("Black Sabbath")).isEmpty())
        assertEquals("Black Flag", parse(body, heard("Black Sabbath", "Black Flag")).single().artist)
    }

    @Test
    fun `an empty history keeps nothing at all`() {
        assertTrue(
            "with nothing heard there is no such thing as \"based on your " +
                "listening\", and inventing one would be the lie",
            parse(fresh, emptyList()).isEmpty()
        )
    }

    @Test
    fun `a row missing what it needs costs that row and not the screen`() {
        val ragged = """
            {"payload":{"releases":[
              {"release_name":"No Artist Named","release_group_primary_type":"Album"},
              {"artist_credit_name":"Slint","release_group_primary_type":"Album"},
              {"artist_credit_name":"Slint","release_name":"Kept","release_date":"",
               "release_group_primary_type":"Album"},
              "not even an object"
            ]}}
        """.trimIndent()
        assertEquals(listOf("Kept"), parse(ragged, heard("Slint")).map { it.album })
    }

    @Test
    fun `the rows are found at the root too`() {
        val flat = """{"releases":[{"artist_credit_name":"Slint","release_name":"Flat",
            "release_group_primary_type":"Album"}]}"""
        assertEquals(listOf("Flat"), parse(flat, heard("Slint")).map { it.album })
    }

    @Test
    fun `nothing readable at all is an empty list, never a throw`() {
        assertTrue(parse("{}", heard("Slint")).isEmpty())
        assertTrue(parse("""{"payload":{}}""", heard("Slint")).isEmpty())
    }

    // ---------------------------------------------------------------- albums only

    @Test
    fun `a single by an act you play is never on the screen`() {
        val picks = parse(mixedWindow, heard("Slint"))
        assertEquals(listOf("An Album"), picks.map { it.album })
    }

    @Test
    fun `an EP is not an album, and neither is a row that names no type`() {
        // An act of its own for each: with one act, the one-record-per-act rule would
        // hide the rest and this would pass without any filter.
        val perAct = """
            {"payload":{"releases":[
              {"artist_credit_name":"Act A","release_name":"An EP",
               "release_group_primary_type":"EP"},
              {"artist_credit_name":"Act B","release_name":"A Broadcast",
               "release_group_primary_type":"Broadcast"},
              {"artist_credit_name":"Act C","release_name":"Untyped"},
              {"artist_credit_name":"Act D","release_name":"Something Else",
               "release_group_primary_type":"Other"}
            ]}}
        """.trimIndent()
        assertTrue(
            "every refused shape has to stay refused, including the one nobody " +
                "has seen yet",
            parse(perAct, heard("Act A", "Act B", "Act C", "Act D")).isEmpty()
        )
    }

    @Test
    fun `a soundtrack or a live record is still an album and is kept`() {
        val body = """
            {"payload":{"releases":[
              {"artist_credit_name":"Slint","release_name":"Live Somewhere",
               "release_group_primary_type":"Album",
               "release_group_secondary_type":"Live"}
            ]}}
        """.trimIndent()
        assertEquals(
            listOf("Live Somewhere"),
            parse(body, heard("Slint")).map { it.album }
        )
    }

    @Test
    fun `a single must not spend the act's one slot and cost the album`() {
        // What this guards is the order of two checks: the type, then one per act.
        val picks = parse(mixedWindow, heard("Slint"))
        assertEquals(
            "the single is listed first in that window and the album still gets through",
            listOf("An Album"), picks.map { it.album }
        )
    }

    @Test
    fun `what was left out is counted, in the wire's own words`() {
        val refused = LinkedHashMap<String, Int>()
        parse(mixedWindow, heard("Slint"), refused)
        assertEquals(1, refused["Single"])
        assertEquals(1, refused["EP"])
        assertEquals(1, refused["Broadcast"])
        assertEquals(
            "a row with no type must name itself rather than vanish",
            1, refused.values.sum() - 3
        )
    }

    // ----------------------------------------------------------------- the sleeve

    @Test
    fun `a sleeve needs both halves, because the id alone builds a 404`() {
        val row = JSONObject("""{"caa_id":12345,"caa_release_mbid":"aaaa-bbbb"}""")
        assertEquals(
            "https://archive.org/download/mbid-aaaa-bbbb/mbid-aaaa-bbbb-12345_thumb500.jpg",
            FreshReleases.coverArtUrl(row)
        )
        assertNull(FreshReleases.coverArtUrl(JSONObject("""{"caa_id":12345}""")))
        assertNull(FreshReleases.coverArtUrl(JSONObject("""{"caa_release_mbid":"aaaa-bbbb"}""")))
    }

    @Test
    fun `a record with no sleeve is kept without one`() {
        val picks = parse(fresh, heard("Bjork"))
        assertEquals(1, picks.size)
        assertNull(picks.first().art)
    }

    @Test
    fun `neither half of a sleeve url may walk out of the path`() {
        assertNull(
            FreshReleases.coverArtUrl(
                JSONObject("""{"caa_id":"../../etc/passwd","caa_release_mbid":"aaaa"}""")
            )
        )
        assertNull(
            FreshReleases.coverArtUrl(JSONObject("""{"caa_id":"1","caa_release_mbid":"a/b"}"""))
        )
    }
}
