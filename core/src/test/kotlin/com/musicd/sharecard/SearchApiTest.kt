package com.musicd.sharecard

import com.musicd.sharecard.spotify.SpotifySignIn
import com.musicd.sharecard.spotify.SpotifyStore
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Looking through all that Spotify has, and not only the library. */
class SearchApiTest {

    private val spotify = FakeSpotify().apply {
        albums["goo"] = Triple("Goo", "Sonic Youth", 11)
        albums["dirty"] = Triple("Dirty (Deluxe Edition)", "Sonic Youth", 32)
        albums["hits"] = Triple("Teen Age Riot", "Sonic Youth", 2)
        albums["ep"] = Triple("Master=Dik", "Sonic Youth", 4)
        singles += listOf("hits", "ep")
    }

    @After
    fun stop() = spotify.stop()

    private fun api(store: SpotifyStore = FakeSpotify.signedIn(scope = SpotifySignIn.SCOPE)) =
        cardApi(pin = { "482913" }, spotify = spotify.account(store))

    private val api = api()

    private fun ask(find: String, at: Int = 0) =
        api.get("/api/spotify/search", mapOf("find" to find, "at" to "$at"), ON_DEVICE)

    private fun items(answer: JSONObject) =
        answer.getJSONArray("items").let { all -> List(all.length()) { all.getJSONObject(it) } }

    private fun names(find: String) = items(ask(find).json).map { it.getString("album") }
    private val searches: List<String> get() = spotify.asked.filter { "/search" in it }

    /** The library, once it has been read. */
    private fun readLibrary() {
        val shelf = mapOf("shelf" to "albums")
        var now = api.get("/api/spotify/library", shelf, ON_DEVICE).json
        while (now.getBoolean("more")) {
            now = api.get("/api/spotify/library", shelf + ("have" to "${now.getInt("have")}"), ON_DEVICE).json
        }
    }

    @Test
    fun `an album nobody has saved is found, and is told like one in the library`() {
        spotify.released["goo"] = "1990-06-26"
        val found = items(ask("sonic youth").json)
        val (goo, dirty) = found
        assertEquals("spotify:album:goo", goo.getString("uri"))
        assertEquals("Sonic Youth", goo.getString("artist"))
        assertEquals("1990-06-26", goo.getString("released"))
        assertTrue(goo.getString("art").startsWith("/api/art?u="))
        assertFalse(goo.getBoolean("saved"))
        assertFalse(goo.getBoolean("isPlaylist"))
        assertEquals("the record, and not the edition", "Dirty", dirty.getString("album"))
        assertEquals("whose day is not the record's", "", dirty.getString("released"))
        assertEquals(listOf("", "", "Single", "EP"), found.map { it.getString("kind") })
        assertEquals("GET /v1/search?type=album&limit=10&offset=0&q=sonic%20youth", searches.single())
    }

    @Test
    fun `what a search of the library finds is not there twice, and what is saved says so`() {
        spotify.saved += "goo"
        readLibrary()
        assertEquals(listOf("Dirty", "Teen Age Riot", "Master=Dik"), names("sonic"))
        val misspelt = items(ask("sonnic yuoth").json)
        assertEquals(listOf(true, false, false, false), misspelt.map { it.getBoolean("saved") })
    }

    @Test
    fun `ten at a time, for as long as there are more`() {
        repeat(20) { spotify.albums["n$it"] = Triple("Album $it", "Act", 9) }
        val places = generateSequence(0) { at -> ask("act", at).json.takeUnless { it.isNull("next") }?.getInt("next") }
        assertEquals(listOf(0, 10, 20), places.take(9).toList())
        assertEquals(4, items(ask("act", 20).json).size)
        assertEquals("and the last ones are remembered", 3, searches.size)
    }

    @Test
    fun `the same is not asked twice within the hour`() {
        for (words in listOf("Sonic Youth", " sonic  youth ", "SONIC YOUTH")) assertEquals(4, names(words).size)
        assertEquals(1, searches.size)
        spotify.now += 61 * 60_000L
        names("sonic youth")
        assertEquals(2, searches.size)
    }

    @Test
    fun `half a word is nothing to look for`() {
        for (words in listOf("", "  ", "s", "?!")) assertEquals(emptyList<String>(), names(words))
        assertEquals(emptyList<String>(), searches)
    }

    @Test
    fun `a record that is there for every country is there once`() {
        for (label in listOf("uk", "us")) spotify.albums[label] = Triple("Goo", "Sonic Youth", 11)
        spotify.albums["long"] = Triple("Goo (Deluxe Edition)", "Sonic Youth", 30)
        assertEquals(listOf("Goo", "Dirty", "Teen Age Riot", "Master=Dik", "Goo"), names("goo"))
        spotify.saved += "us"
        readLibrary()
        assertTrue("but the one somebody has is never left out", items(ask("gooo").json).any { it.getBoolean("saved") })
    }

    @Test
    fun `it needs no permission for the library, and no other house may use it`() {
        val before = api(FakeSpotify.signedIn())
        val said = before.get("/api/spotify/search", mapOf("find" to "goo"), ON_DEVICE).json
        assertEquals(4, items(said).size)
        assertEquals(401, api.get("/api/spotify/search", mapOf("find" to "goo"), "192.168.1.9").status)
    }

    @Test
    fun `a refusal says why, and is not remembered`() {
        spotify.instead = { asked -> FakeSpotify.refuses(500).takeIf { "/search" in asked } }
        assertEquals(400, ask("goo").status)
        spotify.instead = { null }
        assertEquals(4, names("goo").size)
    }
}
