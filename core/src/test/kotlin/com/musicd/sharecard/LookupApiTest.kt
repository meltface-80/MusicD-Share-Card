package com.musicd.sharecard

import com.musicd.sharecard.discover.Alike
import com.musicd.sharecard.discover.GenreLookup
import com.musicd.sharecard.library.Normalize
import com.musicd.sharecard.meta.CacheStore
import com.musicd.sharecard.meta.Similar
import com.musicd.sharecard.meta.metadataHttpClient
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What is looked up about a record: the extras, the links, similar acts and the
 * Qobuz album. Every request here says `fast=1`, which reads the cache and opens
 * no socket, so an answer is primed by putting it on the shelf.
 */
class LookupApiTest {

    private val api = TwoRooms().api()

    private fun fast(vararg params: Pair<String, String>) = mapOf(*params) + ("fast" to "1")

    private fun record(album: String, artist: String) = fast("album" to album, "artist" to artist)

    // --------------------------------------------------------------- extras

    @Test
    fun `extras carries somewhere to hear the record`() {
        val body = api.get("/api/extras", record("Laughing Stock", "Talk Talk")).json
        val links = body.getJSONArray("links")
        assertEquals(7, links.length())

        val services = (0 until links.length()).map { links.getJSONObject(it).getString("service") }
        assertEquals(
            listOf("qobuz", "tidal", "spotify", "apple", "amazon", "deezer", "bandcamp"), services
        )
        for (i in 0 until links.length()) {
            val url = links.getJSONObject(i).getString("url")
            assertTrue("$url is not https", url.startsWith("https://"))
            assertTrue("$url does not name the record", url.contains("Laughing%20Stock"))
        }
    }

    @Test
    fun `extras answers from cache without opening a socket when fast is set`() {
        val body = api.get("/api/extras", record("Spiderland", "Slint")).json
        assertTrue(body.isNull("release"))
        assertFalse("so the page asks again, and waits", body.getBoolean("whole"))
    }

    @Test
    fun `an album with no name is linked nowhere`() {
        assertEquals(400, api.get("/api/extras", fast("album" to "")).status)
    }

    @Test
    fun `extras with no album named is a bad request`() {
        assertEquals(400, api.get("/api/extras").status)
    }

    // ------------------------------------------------- extras off the shelf

    /** The extras for this record when the shelf already holds [entry] for it. */
    private fun remembered(album: String, artist: String, entry: JSONObject): JSONObject {
        val key = Normalize.text(album) + "||" + Normalize.text(artist)
        val shelf = shelfWith("extras", key to entry.toString())
        return TwoRooms().api(shelf).get("/api/extras", record(album, artist)).json
    }

    @Test
    fun `extras carries the article the blurb was taken from`() {
        val article = "https://en.wikipedia.org/wiki/Laughing_Stock"
        val body = remembered(
            "Laughing Stock", "Talk Talk",
            JSONObject()
                .put("v", 7)
                .put("date", "1991-09-16")
                .put("bio", "The fifth and final studio album by Talk Talk.")
                .put("src", "Wikipedia")
                .put("url", article)
                .put("genre", "Alt. & Indie")
        )
        assertEquals("Alt. & Indie", body.getString("genre"))
        assertEquals("Wikipedia", body.getString("bioSource"))
        assertEquals(article, body.getString("bioUrl"))
        assertEquals("1991-09-16", body.getString("release"))
        // A link must never arrive without the words it is the source of.
        assertTrue(body.getString("bio").isNotEmpty())
    }

    @Test
    fun `a record remembered before Pitchfork was switched on is asked about again`() {
        val key = Normalize.text("Spiderland") + "||" + Normalize.text("Slint")
        val facts = shelfWith("extras", key to JSONObject().put("v", 7).put("date", "1991-03-27").toString())
        fun whole(shelf: CacheStore) =
            TwoRooms().api(shelf).get("/api/extras", record("Spiderland", "Slint")).json.getBoolean("whole")

        assertFalse("nobody has asked Pitchfork", whole(facts))
        val noReview = shelfWith("reviews", key to "[]")
        val both = object : CacheStore by facts {
            override fun load(namespace: String) = facts.load(namespace) + noReview.load(namespace)
        }
        assertTrue("it was asked and has no review", whole(both))
    }

    /**
     * An entry with no `v` may carry the year of a reissue, so it is read as no
     * entry at all and looked up again.
     */
    @Test
    fun `an entry written by the version that dated pressings is not trusted`() {
        val body = remembered(
            "#1 Record", "Big Star",
            JSONObject()
                .put("year", 2003)
                .put("bio", "Not the blurb this record deserves.")
                .put("src", "Wikipedia")
        )
        assertTrue("got ${body.opt("release")}", body.isNull("release"))
        assertTrue("got ${body.opt("bio")}", body.isNull("bio"))
    }

    @Test
    fun `an entry that kept only the year is looked up again`() {
        val body = remembered(
            "Screamadelica", "Primal Scream",
            JSONObject().put("v", 2).put("year", 1991)
                .put("bio", "The third studio album by Primal Scream.")
                .put("src", "Wikipedia")
        )
        // Asserted on the words, because an entry served without its date has
        // no release in it either.
        assertTrue("the old entry was served: ${body.opt("bio")}", body.isNull("bio"))
    }

    // --------------------------------------------------------- similar acts

    private fun like(act: String, album: String? = null, date: String? = null) = JSONObject()
        .put("n", act).put("a", album ?: JSONObject.NULL).put("d", date ?: JSONObject.NULL)

    private val barkPsychosis = like("Bark Psychosis", "Hex", "1994-02-14")

    /** An api that remembers these records as similar to one by Talk Talk. */
    private fun knowing(vararg records: JSONObject) = TwoRooms().api(
        alike = Alike(
            Similar(metadataHttpClient(), "test"), GenreLookup({ null }),
            shelfWith("alike", "talk talk|laughing stock" to JSONArray(records.toList()).toString())
        )
    )

    private val talkTalk = arrayOf("artist" to "Talk Talk", "album" to "Laughing Stock (Remastered)")

    @Test
    fun `similar acts come back with a link the page does not have to build`() {
        val body = knowing(barkPsychosis, like("Slint"))
            .get("/api/similar", fast(*talkTalk)).json
        val acts = body.getJSONArray("acts")
        assertEquals(2, acts.length())
        assertEquals("Bark Psychosis", acts.getJSONObject(0).getString("name"))
        assertEquals("Hex", acts.getJSONObject(0).getString("album"))
        assertEquals(1994, acts.getJSONObject(0).getInt("year"))

        for (i in 0 until acts.length()) {
            val url = acts.getJSONObject(i).getString("url")
            assertTrue("$url is not https", url.startsWith("https://"))
            assertTrue("$url has no Qobuz storefront and would 404", url.contains("/search/?q="))
            assertFalse("a form-encoded space is searched for literally", url.contains("+"))
        }
        // An act with no record named still gets a link, for the act.
        assertTrue(acts.getJSONObject(1).isNull("album"))
        assertTrue(acts.getJSONObject(1).getString("url").contains("Slint"))
    }

    @Test
    fun `the suggestion link follows the service the page asked for`() {
        val api = knowing(barkPsychosis)

        fun urlFor(service: String?): String {
            val query = fast(*talkTalk) +
                (service?.let { mapOf("service" to it) } ?: emptyMap())
            return api.get("/api/similar", query).json
                .getJSONArray("acts").getJSONObject(0).getString("url")
        }

        assertTrue(urlFor("tidal").startsWith("https://tidal.com/search?q="))
        assertTrue(urlFor("bandcamp").startsWith("https://bandcamp.com/search?q="))
        assertTrue(urlFor("apple").startsWith("https://music.apple.com/search?term="))
        // Qobuz is the default. Without its storefront segment the search 404s.
        assertTrue(urlFor(null).contains("/search/?q="))
        assertTrue(urlFor(null).startsWith("https://www.qobuz.com/"))
        // A service nobody offers falls back rather than failing.
        assertTrue(urlFor("napster").startsWith("https://www.qobuz.com/"))

        for (service in listOf("tidal", "spotify", "deezer")) {
            assertTrue(urlFor(service).contains("Bark%20Psychosis%20Hex"))
        }
    }

    @Test
    fun `three records are suggested, each by another act, however many are known`() {
        val acts = knowing(barkPsychosis, like("Slint", "Spiderland"), like("The Blue Nile", "Hats"), like("Low"))
            .get("/api/similar", fast(*talkTalk)).json.getJSONArray("acts")
        assertEquals(
            listOf("Bark Psychosis", "Slint", "The Blue Nile"),
            (0 until acts.length()).map { acts.getJSONObject(it).getString("name") }
        )
    }

    @Test
    fun `similar with no artist named is a bad request, and it refuses a POST`() {
        assertEquals(400, api.get("/api/similar").status)
        val post = api.post("/api/similar", query = mapOf("artist" to "Slint"))
        assertEquals(405, post.status)
    }

    @Test
    fun `similar answers an empty row rather than an error when it is switched off`() {
        val body = api.get("/api/similar", fast("artist" to "Slint")).json
        assertEquals(0, body.getJSONArray("acts").length())
    }

    // ----------------------------------------------------- the Qobuz album

    @Test
    fun `the Qobuz album lookup is its own route and never blocks the card`() {
        val mezzanine = record("Mezzanine", "Massive Attack")
        val body = api.get("/api/qobuz", mezzanine).json
        assertTrue("a miss must be a null url, not an error", body.isNull("url"))

        // On /api/extras, a slow page fetch would hold the whole card back.
        assertFalse(api.get("/api/extras", mezzanine).json.has("qobuzUrl"))
    }

    @Test
    fun `the Qobuz route refuses a POST like every other read`() {
        assertEquals(405, api.post("/api/qobuz").status)
    }
}
