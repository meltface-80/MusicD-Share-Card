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

/** The first screen: an album by chance, some sleeves for each of the ways in, and what was played last. */
class HomeApiTest {

    private val spotify = FakeSpotify().apply {
        for (n in 1..9) albums["a$n"] = Triple("Album $n", "Act $n", 5)
        saved += (1..9).map { "a$it" }
        for (n in 1..5) released["a$n"] = "198$n-01-01"
        playlists = listOf(JSONObject().put("uri", "spotify:playlist:p").put("name", "Drive")
            .put("images", JSONArray().put(JSONObject().put("url", "https://x.example/drive"))))
    }

    @After
    fun stop() = spotify.stop()

    private val store = FakeSpotify.signedIn(scope = SpotifySignIn.SCOPE)

    /** MusicBrainz, which knows two of them. */
    private val genres = GenreLookup({
        JSONObject().put("release-groups", JSONArray(listOf(1 to "jazz", 2 to "shoegaze").map { (n, tag) ->
            val act = JSONObject().put("id", "$n").put("name", "Act $n")
            val credit = JSONObject().put("name", "Act $n").put("artist", act)
            JSONObject().put("id", "$n").put("title", "Album $n").put("primary-type", "Album")
                .put("first-release-date", "198$n-01-01").put("artist-credit", JSONArray().put(credit))
                .put("tags", JSONArray().put(JSONObject().put("name", tag).put("count", 4)))
        }))
    })
    private val api = cardApi(pin = { "482913" }, spotify = spotify.account(store, genres = genres))

    /** All of it, as the page asks: once, and again for as long as there is more to come. */
    private fun home(vararg asked: Pair<String, String>): JSONObject {
        var now = api.get("/api/spotify/home", mapOf(*asked), ON_DEVICE).json
        while (now.getBoolean("more")) {
            now = api.get("/api/spotify/home", mapOf("have" to now.getInt("have").toString(), *asked), ON_DEVICE).json
        }
        return now
    }

    private fun sleeves(home: JSONObject, of: String) = home.getJSONObject("sleeves").getJSONArray(of)
        .let { all -> List(all.length()) { all.getString(it).substringAfterLast("%2F").removeSuffix("-300") } }

    private fun played() = api.get("/api/spotify/played", from = ON_DEVICE).json

    @Test
    fun `each way in has its sleeves, and says how much there is`() {
        val home = home("pick" to "7")
        assertEquals(listOf("a1", "a2", "a3", "a4"), sleeves(home, "added"))
        assertEquals(listOf("drive"), sleeves(home, "playlists"))
        assertEquals(9, home.getInt("albums"))
        assertEquals(1, home.getInt("playlists"))
        assertEquals("", home.getString("note"))
        assertFalse("there is no bookmark", home.getJSONObject("sleeves").has("marked"))
    }

    @Test
    fun `the first answer waits for nothing`() {
        spotify.beforePart = { Thread.sleep(SLOW_MS) }
        val from = System.nanoTime()
        val first = api.get("/api/spotify/home", from = ON_DEVICE).json
        assertTrue((System.nanoTime() - from) / 1_000_000 < SLOW_MS)
        assertTrue(first.getBoolean("more"))
        assertTrue(first.isNull("random"))
        assertEquals(9, home().getInt("albums"))
    }

    @Test
    fun `the album by chance is another one with another pick, and the same with the same`() {
        fun by(pick: Int) = home("pick" to "$pick").getJSONObject("random").getString("uri")
        assertEquals(by(3), by(3))
        assertTrue((1..9).map(::by).toSet().size > 2)
        val home = home("pick" to "3")
        val shown = home.getJSONObject("random").getString("uri").substringAfterLast(':')
        assertEquals(4, sleeves(home, "random").size)
        assertFalse("it is not on the tile as well", shown in sleeves(home, "random"))
    }

    @Test
    fun `a bookmark's sleeves are those of its focus, as far as that is known, and nobody is asked for them`() {
        val oldest = home("mark" to "1", "sort" to "added", "way" to "up")
        assertEquals(listOf("a9", "a8", "a7", "a6"), sleeves(oldest, "marked"))
        val others = home("mark" to "1", "without" to "jazz")
        assertEquals("any of them may turn out to be jazz", emptyList<String>(), sleeves(others, "marked"))
        assertEquals("MusicBrainz is for whoever opens the focus", emptyList<String>(), genres.attempts())
        var asked = mapOf("shelf" to "albums", "with" to "jazz")
        do {
            val answer = api.get("/api/spotify/library", asked, ON_DEVICE).json
            asked = asked + ("have" to answer.getInt("have").toString())
        } while (answer.getBoolean("more"))
        assertEquals(listOf("a1"), sleeves(home("mark" to "1", "with" to "jazz"), "marked"))
    }

    @Test
    fun `playlists that cannot be read leave the rest there, and albums that cannot say why`() {
        spotify.instead = { if ("playlists" in it) FakeSpotify.refuses(500) else null }
        val home = home()
        assertEquals(9, home.getInt("albums"))
        assertEquals(0, home.getInt("playlists"))
        spotify.instead = { if ("/me/albums" in it) FakeSpotify.refuses(500) else null }
        val other = cardApi(pin = { "482913" }, spotify = spotify.account(store))
        other.get("/api/spotify/library", mapOf("shelf" to "albums"), ON_DEVICE)
        val none = other.get("/api/spotify/home", from = ON_DEVICE).json
        assertTrue(none.getString("note").contains("500"))
    }

    @Test
    fun `what was played last is listed once each, and says whether it is saved`() {
        spotify.played += listOf("a2", "a2", "b1", "a1", "a2")
        spotify.albums["b1"] = Triple("Elsewhere (Deluxe Edition)", "Act", 5)
        home()
        val items = played().getJSONArray("items").let { all -> List(all.length()) { all.getJSONObject(it) } }
        assertEquals(listOf("Album 2", "Elsewhere", "Album 1"), items.map { it.getString("album") })
        assertEquals(listOf(true, false, true), items.map { it.getBoolean("saved") })
    }

    @Test
    fun `somebody who signed in before there was a Home is asked once more, for that alone`() {
        store.change { it.copy(scope = it.scope.replace("user-read-recently-played", "")) }
        assertEquals(9, home().getInt("albums"))
        assertTrue(played().getBoolean("signIn"))
        assertTrue(spotify.asked.none { "recently-played" in it })
        store.change { it.copy(scope = "") }
        assertTrue(api.get("/api/spotify/home", from = ON_DEVICE).json.getBoolean("signIn"))
        assertEquals("nor is it for the rest of the house", 401, api.get("/api/spotify/home").status)
    }

    private companion object {
        const val SLOW_MS = 400L
    }
}
