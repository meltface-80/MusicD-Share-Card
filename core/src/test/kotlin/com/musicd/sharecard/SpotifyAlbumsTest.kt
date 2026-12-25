package com.musicd.sharecard

import com.musicd.sharecard.spotify.SpotifyAlbums
import com.musicd.sharecard.spotify.SpotifyApi
import com.musicd.sharecard.spotify.SpotifyRefused
import com.musicd.sharecard.spotify.SpotifySignIn
import com.musicd.sharecard.spotify.SpotifyTraffic
import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** The right record on Spotify or none, and every song of it. */
class SpotifyAlbumsTest {

    private val spotify = FakeSpotify()
    private val http = OkHttpClient()
    private val waits = mutableListOf<Long>()
    private val api = SpotifyApi(
        http, SpotifySignIn(http, FakeSpotify.signedIn(), { "" }, spotify.accounts), spotify.api,
        traffic = SpotifyTraffic { spotify.now }
    ) {
        waits += it
        spotify.now += it
    }
    private val albums = SpotifyAlbums(api)

    @After
    fun stop() = spotify.stop()

    private fun row(id: String, name: String, artist: String, type: String = "album") =
        JSONObject().put("uri", id).put("name", name).put("album_type", type)
            .put("artists", JSONArray().put(JSONObject().put("name", artist)))

    @Test
    fun `the plain album comes before its deluxe edition, and an album before a single`() {
        val rows = listOf(
            row("deluxe", "Goo (Deluxe Edition)", "Sonic Youth"),
            row("single", "Goo", "Sonic Youth", type = "single"),
            row("album", "Goo", "Sonic Youth")
        )
        assertEquals("album", SpotifyAlbums.pick(rows, "Goo", "Sonic Youth"))
        assertEquals("single", SpotifyAlbums.pick(rows.take(2), "Goo", "Sonic Youth"))
        assertEquals("deluxe", SpotifyAlbums.pick(rows.take(1), "Goo", "Sonic Youth"))
    }

    @Test
    fun `another act's record of the same name is refused, and so is another of theirs`() {
        spotify.albums["x"] = Triple("Goo", "The Goo Cover Band", 9)
        spotify.albums["y"] = Triple("Dirty", "Sonic Youth", 15)
        assertNull(albums.find("Goo", "Sonic Youth"))
        val searches = spotify.asked.filter { "search" in it }
        assertEquals("asked by field, and then in plain words", 2, searches.size)
        assertTrue(searches[0], searches[0].endsWith("&q=album%3AGoo%20artist%3ASonic%20Youth"))
        assertTrue(searches[1], searches[1].endsWith("&q=Sonic%20Youth%20Goo"))
    }

    @Test
    fun `a record is looked for without its edition`() {
        spotify.albums["goo"] = Triple("Goo", "Sonic Youth", 3)
        val record = albums.find("Goo (2005 Remaster)", "Sonic Youth feat. Chuck D")!!
        assertEquals(FakeSpotify.uris("goo", 1..3), record.songs)
    }

    @Test
    fun `a long album comes in pages and in order, and is asked for once`() {
        spotify.albums["long"] = Triple("Long", "Somebody", 120)
        assertEquals(FakeSpotify.uris("long", 1..120), albums.songs("spotify:album:long").map { it.uri })
        assertEquals(120, albums.songs("spotify:album:long").size)
        assertEquals(3, spotify.asked.count { "/albums/" in it })
    }

    @Test
    fun `a playlist is not taken for an album`() {
        assertTrue(albums.songs("spotify:playlist:x").isEmpty())
        assertTrue(spotify.asked.isEmpty())
    }

    @Test
    fun `a token Spotify has ended early is replaced once`() {
        var refusals = 1
        spotify.instead = { if (refusals-- > 0) FakeSpotify.refuses(401) else null }
        assertNull(api.get("/me/player"))
        assertEquals(2, spotify.forms.size)

        spotify.instead = { FakeSpotify.refuses(401) }
        val refused = assertThrows(SpotifyRefused::class.java) { api.get("/me/player") }
        assertTrue(refused.why, refused.why.contains("sign in again"))
        assertEquals("a third time would never end", 3, spotify.forms.size)
    }

    @Test
    fun `a short wait is sat out, and a long one is not`() {
        var refusals = 1
        spotify.instead = { if (refusals-- > 0) FakeSpotify.refuses(429).setHeader("Retry-After", "3") else null }
        api.get("/me/player")
        assertEquals(listOf(3_000L), waits)

        spotify.instead = { FakeSpotify.refuses(429).setHeader("Retry-After", "3600") }
        val refused = assertThrows(SpotifyRefused::class.java) { api.get("/me/player") }
        assertEquals("Spotify has been asked too often. Try again in 60 minutes.", refused.why)
        assertEquals(1, waits.size)
    }

    @Test
    fun `nothing more is sent before Spotify wants to be asked again`() {
        spotify.instead = { FakeSpotify.refuses(429).setHeader("Retry-After", "40") }
        assertThrows(SpotifyRefused::class.java) { api.get("/me/player") }
        spotify.instead = { null }
        val sent = spotify.asked.size
        val refused = assertThrows(SpotifyRefused::class.java) { api.list("/search?q=goo") }
        assertEquals("Spotify has been asked too often. Try again in a minute.", refused.why)
        assertEquals("another kind of question is a question too", sent, spotify.asked.size)

        spotify.now += 35_000
        api.get("/me/player")
        assertEquals("the rest of it is short enough to sit out", listOf(5_000L), waits)
    }

    @Test
    fun `a quota that is used up is not tried again, and stops only its own kind`() {
        val usedUp = FakeSpotify.refuses(429, reason = "QUOTA_EXCEEDED").setHeader("Retry-After", "5")
        spotify.instead = { line -> usedUp.takeIf { "search" in line } }
        assertThrows(SpotifyRefused::class.java) { api.get("/search?q=goo") }
        assertEquals("asked again at once", 1, spotify.asked.count { "search" in it })
        assertEquals(emptyList<Long>(), waits)
        api.get("/me/player")
        assertEquals("the player had to wait for the search", emptyList<Long>(), waits)
        assertThrows(SpotifyRefused::class.java) { api.get("/search?q=dirty") }
        assertEquals("a search did not wait", listOf(5_000L), waits)
    }

    @Test
    fun `a refusal that says no time is taken for half a minute`() {
        spotify.instead = { FakeSpotify.refuses(429) }
        assertThrows(SpotifyRefused::class.java) { api.get("/me/player") }
        spotify.now += 19_000
        val sent = spotify.asked.size
        assertThrows(SpotifyRefused::class.java) { api.get("/me/player") }
        assertEquals(sent, spotify.asked.size)
        spotify.now += 11_000
        spotify.instead = { null }
        assertNull(api.get("/me/player"))
    }

    @Test
    fun `what Spotify will not do is said in plain words`() {
        val told = mapOf(
            FakeSpotify.refuses(403, "Player command failed: Premium required", "PREMIUM_REQUIRED") to "Premium",
            FakeSpotify.refuses(404, "No active device found", "NO_ACTIVE_DEVICE") to "not playing a song",
            FakeSpotify.refuses(403, "User not registered") to "User not registered",
            FakeSpotify.refuses(502) to "HTTP 502"
        )
        for ((answer, words) in told) {
            spotify.instead = { answer }
            val refused = assertThrows(SpotifyRefused::class.java) { api.post("/me/player/queue?uri=x") }
            assertTrue(refused.why, refused.why.contains(words))
        }
    }
}
