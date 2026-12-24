package com.musicd.sharecard

import com.musicd.sharecard.discover.GenreLookup
import com.musicd.sharecard.spotify.SpotifySignIn
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** The library in an order and a focus of somebody's own, asked for as the page asks. */
class LibraryViewApiTest {

    private val spotify = FakeSpotify().apply {
        album("loveless", "Loveless (Remastered)", "My Bloody Valentine", "2021-05-20")
        album("third", "Third", "Portishead", "2008-04-28")
        album("blue", "Kind Of Blue (Legacy Edition)", "Miles Davis", "2009-01-01")
        savedAt["loveless"] = Instant.now().minus(3, ChronoUnit.DAYS).toString()
    }

    private fun FakeSpotify.album(id: String, name: String, by: String, day: String) {
        albums[id] = Triple(name, by, 9)
        released[id] = day
        saved += id
    }

    /** What MusicBrainz has of them, or null where it does not answer. */
    private var groups: JSONArray? = JSONArray(
        listOf(
            group("Loveless", "My Bloody Valentine", "1991-11-04", "shoegaze"),
            group("Third", "Portishead", "2008-04-25", "trip hop"),
            group("Kind of Blue", "Miles Davis", "1959-08-17", "jazz")
        )
    )

    private fun group(title: String, act: String, day: String, tag: String): JSONObject {
        val credit = JSONObject().put("name", act).put("artist", JSONObject().put("id", act).put("name", act))
        return JSONObject().put("id", title).put("title", title).put("primary-type", "Album")
            .put("first-release-date", day).put("artist-credit", JSONArray().put(credit))
            .put("tags", JSONArray().put(JSONObject().put("name", tag).put("count", 4)))
    }

    private val genres = GenreLookup({ groups?.let { JSONObject().put("release-groups", it) } ?: error("HTTP 503") })
    private val store = FakeSpotify.signedIn(scope = SpotifySignIn.SCOPE)
    private val api = cardApi(pin = { "482913" }, spotify = spotify.account(store, genres = genres))

    @After
    fun stop() = spotify.stop()

    private fun get(path: String, asked: List<Pair<String, String>>) =
        api.get(path, asked.toMap(), ON_DEVICE).also { assertEquals(200, it.status) }.json

    private fun albums(vararg asked: Pair<String, String>) =
        get("/api/spotify/library", asked.toList() + ("shelf" to "albums"))

    /** Asks for the rest until there is none, as the page does. */
    private fun whole(ask: (List<Pair<String, String>>) -> JSONObject): JSONObject {
        var now = ask(emptyList())
        while (now.getBoolean("more")) now = ask(listOf("have" to now.getInt("have").toString()))
        return now
    }

    private fun wholeOf(vararg asked: Pair<String, String>) = whole { albums(*asked, *it.toTypedArray()) }

    private fun JSONObject.all(what: String) =
        getJSONArray("items").let { all -> List(all.length()) { all.getJSONObject(it).getString(what) } }

    @Test
    fun `a focus answers with what was found out, and dates each record by its first day`() {
        val alt = wholeOf("with" to "alt")
        assertEquals(listOf("Loveless"), alt.all("album"))
        assertEquals(listOf("1991-11-04"), alt.all("released"))
        assertEquals("how many there are in all", 3, alt.getInt("total"))
        assertEquals(listOf("Loveless", "Third"), wholeOf("without" to "jazz").all("album"))
        assertEquals(listOf("Kind Of Blue"), wholeOf("from" to "1950", "to" to "1980").all("album"))
        assertEquals(listOf("Loveless"), wholeOf("saved" to "30").all("album"))
    }

    @Test
    fun `the page's names for the orders are the ones understood here`() {
        assertEquals(listOf("Kind Of Blue", "Loveless", "Third"), wholeOf("sort" to "name", "way" to "up").all("album"))
        assertEquals(listOf("Third", "Loveless", "Kind Of Blue"), wholeOf("sort" to "by", "way" to "down").all("album"))
        assertEquals(listOf("Third", "Loveless", "Kind Of Blue"), wholeOf("sort" to "released").all("album"))
        val oldest = wholeOf("sort" to "added", "way" to "up")
        assertEquals(listOf("Kind Of Blue", "Third", "Loveless"), oldest.all("album"))
        assertEquals(3, wholeOf("sort" to "random", "seed" to "5").all("album").size)
        assertEquals("nothing else is an order", 3, wholeOf("sort" to "volume").all("album").size)
    }

    @Test
    fun `as Spotify gives it, nobody else is asked, and what is known already is used`() {
        fun dates() = wholeOf().all("released")
        assertEquals("the day of an edition is not shown", listOf("", "2008-04-28", ""), dates())
        assertEquals(emptyList<String>(), genres.attempts())
        wholeOf("sort" to "released")
        assertEquals(listOf("1991-11-04", "2008-04-25", "1959-08-17"), dates())
    }

    @Test
    fun `it is counted how many are of each genre, style and decade`() {
        val counts = whole { get("/api/spotify/library/genres", it) }.getJSONObject("counts")
        val some = listOf("alt", "alt:Shoegaze", "jazz", "1950", "1990", "2000")
        assertEquals(some.associateWith { 1 }, some.associateWith { counts.optInt(it) })
        assertFalse("not the decade it was sold again in", counts.has("2020"))
        assertFalse(counts.has("metal"))
    }

    @Test
    fun `when they cannot be looked up it says so, and shows what it can`() {
        groups = null
        val dated = wholeOf("sort" to "released")
        assertEquals(listOf("Third", "Kind Of Blue", "Loveless"), dated.all("album"))
        assertEquals("3 could not be looked up. Press refresh to try again.", dated.getString("note"))
        assertEquals("an order by name needs nothing looked up", "", wholeOf("sort" to "name").getString("note"))
    }

    @Test
    fun `a large library is given by the screenful, and all of it is searched`() {
        for (n in 1..1200) spotify.album("n$n", "Album $n", "Act", "1990")
        val first = wholeOf("sort" to "name", "way" to "up")
        assertEquals(1203, first.getInt("matches"))
        assertEquals(60, first.all("album").size)
        val next = wholeOf("sort" to "name", "way" to "up", "at" to "60", "many" to "5")
        assertEquals(5, next.all("album").size)
        assertTrue(first.all("album").none { it in next.all("album") })
        val found = wholeOf("find" to "PORTIS")
        assertEquals(listOf("Third"), found.all("album"))
        assertEquals("1 of 1,203 albums.", found.getString("note"))
        assertEquals("read once for all of these", 25, spotify.asked.count { "/me/albums" in it })
        wholeOf("sort" to "name", "refresh" to "1")
        assertEquals("and only looked through when somebody asks", 27, spotify.asked.count { "/me/albums" in it })
    }

    @Test
    fun `while it is being read it says how far it is`() {
        for (n in 1..600) spotify.album("n$n", "Album $n", "Act", "1990")
        val hold = CountDownLatch(1)
        spotify.beforePart = { if (it == 350) hold.await(10, TimeUnit.SECONDS) }
        var now = albums()
        while ("350" !in now.getString("note")) now = albums("have" to now.getInt("have").toString())
        assertEquals("Reading your library: 350 of 603 albums.", now.getString("note"))
        assertTrue(now.getBoolean("more"))
        assertEquals(603, now.getInt("total"))
        val nothing = albums("find" to "zzz")
        assertEquals(0, nothing.getInt("matches"))
        assertEquals(
            "Still reading, and only what is read can be found: 350 of 603 albums.", nothing.getString("note")
        )
        hold.countDown()
        assertEquals(1, wholeOf("find" to "album 600").getInt("matches"))
    }

    @Test
    fun `a part that Spotify refuses is not left out in silence`() {
        for (n in 1..60) spotify.album("n$n", "Album $n", "Act", "1990")
        spotify.instead = { if ("offset=50" in it) FakeSpotify.refuses(400, "no") else null }
        val part = wholeOf("sort" to "name")
        val said = "Read so far: 50 of 63 albums. Spotify refused: no. Press refresh to go on."
        assertEquals(said, part.getString("note"))
        assertEquals(50, part.getInt("matches"))
        fun times() = spotify.asked.count { "offset=50" in it }
        assertEquals("a no is a no", 1, times())
        spotify.instead = { if ("offset=50" in it && times() < 4) FakeSpotify.refuses(500) else null }
        assertEquals(63, wholeOf("sort" to "name", "refresh" to "1").getInt("matches"))
        assertEquals("trouble of its own is asked about again", 4, times())
    }

    @Test
    fun `when nothing of it can be read, that is what the page is told`() {
        spotify.instead = { if ("/me/albums" in it) FakeSpotify.refuses(500) else null }
        val answer = api.get("/api/spotify/library", mapOf("shelf" to "albums"), ON_DEVICE)
        assertEquals(400, answer.status)
        assertTrue(answer.json.getString("error").contains("500"))
    }

    @Test
    fun `playlists have orders of their own and no focus`() {
        fun playlist(name: String, by: String, songs: Int) = JSONObject().put("uri", "spotify:playlist:$name")
            .put("name", name).put("owner", JSONObject().put("display_name", by))
            .put("items", JSONObject().put("total", songs)).put("images", JSONArray())
        spotify.playlists = listOf(playlist("Drive (Deluxe)", "You", 112), playlist("Kitchen", "Ada", 27))
        fun playlists(vararg asked: Pair<String, String>) =
            whole { get("/api/spotify/library", asked.toList() + ("shelf" to "playlists") + it) }.all("album")
        assertEquals(listOf("Kitchen", "Drive (Deluxe)"), playlists("sort" to "songs", "way" to "up"))
        assertEquals(listOf("Kitchen", "Drive (Deluxe)"), playlists("sort" to "by", "way" to "up"))
        val theirs = listOf("Drive (Deluxe)", "Kitchen")
        assertEquals(theirs, playlists("sort" to "name", "way" to "up", "with" to "jazz", "saved" to "30"))
        assertEquals("nobody says when one came out", theirs, playlists("sort" to "released"))
        assertEquals(emptyList<String>(), genres.attempts())
    }

    @Test
    fun `what kinds of music somebody has is nobody else's to know`() {
        val path = "/api/spotify/library/genres"
        assertEquals(401, api.get(path).status)
        assertEquals(200, api.get(path, mapOf("pin" to "482913")).status)
        store.change { it.copy(scope = "") }
        assertTrue(api.get(path, from = ON_DEVICE).json.getBoolean("signIn"))
    }
}
