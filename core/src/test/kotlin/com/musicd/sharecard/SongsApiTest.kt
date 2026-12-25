package com.musicd.sharecard

import okhttp3.mockwebserver.MockResponse
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The songs of a record on its own screen, and playing it from one of them. */
class SongsApiTest {

    private val spotify = FakeSpotify().apply {
        albums["goo"] = Triple("Goo", "Sonic Youth", 11)
        albums["dirty"] = Triple("Dirty (Remastered)", "Sonic Youth", 3)
        devices = listOf("Kitchen")
    }

    @After
    fun stop() = spotify.stop()

    private val api = cardApi(pin = { "123456" }, spotify = spotify.account(FakeSpotify.signedIn()))

    private fun ask(vararg params: Pair<String, String>, from: String = ON_DEVICE) =
        api.get("/api/spotify/songs", mapOf(*params), from)

    private fun songs(vararg params: Pair<String, String>) = ask(*params).json.getJSONArray("songs")
        .let { all -> List(all.length()) { all.getJSONObject(it) } }

    private fun play(body: String) = api.post("/api/spotify/play", body, ON_DEVICE).json

    private fun songOf(number: Int, disc: Int = 1, act: String = "Sonic Youth") = JSONObject()
        .put("uri", "spotify:track:$disc-$number").put("name", "Song $number").put("duration_ms", 200_000)
        .put("disc_number", disc).put("track_number", number)
        .put("artists", JSONArray(act.split(" & ").map { JSONObject().put("name", it) }))

    private fun gives(vararg songs: JSONObject) {
        val page = JSONObject().put("total", songs.size).put("items", JSONArray(songs.toList())).toString()
        spotify.instead = { asked -> MockResponse().setBody(page).takeIf { "/tracks" in asked } }
    }

    // ------------------------------------------------------- what is on it

    @Test
    fun `an album's songs are told in their order, with how long they are`() {
        val songs = songs("uri" to "spotify:album:dirty", "artist" to "Sonic Youth")
        assertEquals(listOf("dirty 1", "dirty 2", "dirty 3"), songs.map { it.getString("title") })
        assertEquals(listOf(1, 2, 3), songs.map { it.getInt("number") })
        assertEquals(listOf(0, 1, 2), songs.map { it.getInt("at") })
        with(songs.last()) {
            assertEquals(FakeSpotify.LENGTH_MS, getLong("lengthMs"))
            assertEquals("spotify:track:dirty-3", getString("uri"))
            assertEquals("one record has no discs to tell apart", 0, getInt("disc"))
            assertTrue(getBoolean("can"))
        }
    }

    @Test
    fun `who plays is said where that is not the album's own act`() {
        gives(songOf(1), songOf(2, act = "Sonic Youth & Chuck D"))
        val songs = songs("uri" to "spotify:album:goo", "artist" to "sonic youth")
        assertEquals(listOf("", "Sonic Youth / Chuck D"), songs.map { it.getString("artist") })
    }

    @Test
    fun `an album of two discs counts each from one, and a song's place goes on`() {
        gives(songOf(1), songOf(2), songOf(1, disc = 2).put("is_playable", false))
        val songs = songs("uri" to "spotify:album:goo", "artist" to "Sonic Youth")
        assertEquals(listOf(1 to 1, 1 to 2, 2 to 1), songs.map { it.getInt("disc") to it.getInt("number") })
        assertEquals(listOf(0, 1, 2), songs.map { it.getInt("at") })
        assertEquals("not all are played everywhere", listOf(true, true, false), songs.map { it.getBoolean("can") })
    }

    @Test
    fun `a record found somewhere else is looked for by its names, and another one is worse than none`() {
        val said = ask("album" to "Dirty", "artist" to "Sonic Youth").json
        assertEquals("spotify:album:dirty", said.getString("uri"))
        assertEquals(3, said.getJSONArray("songs").length())
        val none = ask("album" to "Hex", "artist" to "Bark Psychosis")
        assertEquals(400, none.status)
        assertEquals("Spotify does not have \"Hex\" by Bark Psychosis.", none.json.getString("error"))
        val before = spotify.asked.size
        assertEquals(400, ask("uri" to "https://x.example/", "artist" to "Sonic Youth").status)
        assertEquals("without a name there is nothing to look for", before, spotify.asked.size)
    }

    @Test
    fun `an album that is opened again is not asked for again`() {
        repeat(3) { songs("uri" to "spotify:album:dirty", "artist" to "Sonic Youth") }
        assertEquals(1, spotify.asked.count { "/albums/dirty/tracks" in it })
    }

    @Test
    fun `a playlist's songs are numbered as they come, and one that is gone keeps its place`() {
        spotify.lists["mix"] = listOf("goo-1", "", "dirty-2")
        val songs = songs("uri" to "spotify:playlist:mix", "artist" to "Ada")
        assertEquals(listOf("goo 1" to 1, "dirty 2" to 3), songs.map { it.getString("title") to it.getInt("number") })
        assertEquals(listOf(0, 2), songs.map { it.getInt("at") })
        assertEquals("Sonic Youth", songs.last().getString("artist"))
        assertTrue("the names are asked for", spotify.asked.last().contains("name,artists(name),duration_ms"))
        assertTrue(ask("uri" to "spotify:playlist:daily", "artist" to "Spotify").json.getString("error")
            .startsWith("Spotify does not tell which songs are in this playlist."))
    }

    @Test
    fun `it is somebody's own account, so the house needs the PIN`() {
        assertEquals(401, ask("uri" to "spotify:album:goo", from = "192.168.1.9").status)
        assertEquals(emptyList<String>(), spotify.asked)
    }

    // --------------------------------------------------- playing it from one

    @Test
    fun `it is played from the song somebody chose, and the album goes on from there`() {
        val said = play("""{"uri":"spotify:album:goo","album":"Goo","artist":"Sonic Youth","at":3}""")
        assertEquals("spotify:album:goo", spotify.started!!.getString("context_uri"))
        assertEquals(3, spotify.started!!.getJSONObject("offset").getInt("position"))
        assertEquals("goo 4", said.getString("track"))
        assertEquals("spotify:track:goo-4", said.getString("song"))
        play("""{"uri":"spotify:album:goo","album":"Goo","artist":"Sonic Youth","at":-1}""")
        assertEquals("there is none before the first", 0, spotify.started!!.getJSONObject("offset").getInt("position"))
    }

    @Test
    fun `another song of the album that is on is waited for`() {
        spotify.plays("goo", 1)
        spotify.on("Kitchen")
        spotify.behind = 2
        val said = play("""{"uri":"spotify:album:goo","album":"Goo","artist":"Sonic Youth","at":6}""")
        assertEquals("goo 7", said.getString("track"))
        spotify.behind = 2
        val again = play("""{"uri":"spotify:album:goo","album":"Goo","artist":"Sonic Youth","at":6}""")
        assertEquals("and so is the same one from its beginning", 0, again.getLong("atMs"))
    }
}
