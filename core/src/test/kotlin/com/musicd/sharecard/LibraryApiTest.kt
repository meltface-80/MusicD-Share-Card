package com.musicd.sharecard

import com.musicd.sharecard.api.CardApi
import com.musicd.sharecard.spotify.SpotifySignIn
import com.musicd.sharecard.spotify.SpotifyStore
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.mockwebserver.MockResponse
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** The person's Spotify library: choosing from it, playing out of it, and saving to it. */
class LibraryApiTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val spotify = FakeSpotify().apply {
        albums["goo"] = Triple("Goo", "Sonic Youth & Somebody", 5)
        albums["dirty"] = Triple("Dirty (Remastered)", "Sonic Youth", 3)
        devices = listOf("Kitchen")
        saved += listOf("goo", "dirty")
    }

    @After
    fun stop() = spotify.stop()

    private val store = FakeSpotify.signedIn(scope = SpotifySignIn.SCOPE)

    private fun api(store: SpotifyStore = this.store) = cardApi(pin = { PIN }, spotify = spotify.account(store))
    private val api = api()

    /** All of it, as the page asks: once, and again for as long as there is more to come. */
    private fun shelf(of: String, api: CardApi = this.api): JSONObject {
        fun ask(vararg more: Pair<String, String>) =
            api.get("/api/spotify/library", mapOf("shelf" to of, *more), ON_DEVICE).json
        var now = ask()
        while (now.getBoolean("more")) now = ask("have" to now.getInt("have").toString())
        return now
    }

    private fun items(answer: JSONObject) =
        answer.getJSONArray("items").let { all -> List(all.length()) { all.getJSONObject(it) } }

    private fun post(path: String, body: String, api: CardApi = this.api) =
        api.post(path, body, ON_DEVICE)

    private fun asked(what: String) = spotify.asked.filter { what in it }

    // ------------------------------------------------------ choosing from it

    @Test
    fun `an album has its names, its sleeve and its address`() {
        val album = items(shelf("albums")).first()
        assertEquals("Goo", album.getString("album"))
        assertEquals("Sonic Youth / Somebody", album.getString("artist"))
        assertEquals("1990-06-26", album.getString("released"))
        assertEquals("spotify:album:goo", album.getString("uri"))
        assertFalse(album.getBoolean("isPlaylist"))
        assertTrue(album.getBoolean("saved"))
        val sleeve = album.getString("art")
        assertTrue("not the largest, nor one too small to be sharp: $sleeve", sleeve.endsWith("goo-300"))
    }

    @Test
    fun `a playlist says whose it is and how many songs are in it`() {
        fun playlist(name: String, count: JSONObject): JSONObject {
            val sleeve = JSONObject().put("url", "https://x.example/$name").put("width", JSONObject.NULL)
            return JSONObject().put("uri", "spotify:playlist:$name").put("name", name).put("items", count)
                .put("owner", JSONObject().put("display_name", "Ada")).put("images", JSONArray().put(sleeve))
        }
        val old = playlist("Old", JSONObject()).apply { remove("items") }.put("tracks", JSONObject().put("total", 7))
        spotify.playlists = listOf(playlist("Drive", JSONObject().put("total", 1)), old)
        val (drive, other) = items(shelf("playlists"))
        assertEquals(listOf("Drive", "Ada", "1 song"), listOf("album", "artist", "released").map(drive::getString))
        assertTrue(drive.getBoolean("isPlaylist"))
        assertTrue(drive.getString("art").endsWith("Drive"))
        assertEquals("7 songs", other.getString("released"))
    }

    @Test
    fun `one that was taken down is left out`() {
        spotify.albums["dirty"] = Triple("", "Sonic Youth", 3)
        val shelf = shelf("albums")
        assertEquals(1, items(shelf).size)
        assertEquals(1, shelf.getInt("total"))
        assertEquals("", shelf.getString("note"))
        val lists = """{"total":2,"items":[null,{"uri":"spotify:playlist:p","name":"Drive"}]}"""
        spotify.instead = { if ("playlists" in it) MockResponse().setBody(lists) else null }
        assertEquals("nor does one of no use at all get in the way", 1, items(shelf("playlists")).size)
    }

    @Test
    fun `it is kept on the phone until somebody signs out`() {
        val dir = File(folder.root, "library")
        fun start() = cardApi(pin = { PIN }, spotify = spotify.account(store, dir = dir))
        assertEquals(2, items(shelf("albums", start())).size)
        assertEquals(listOf("albums.tsv"), dir.list().orEmpty().toList())
        spotify.instead = { if ("/me/albums" in it) FakeSpotify.refuses(500) else null }
        val again = start()
        val kept = shelf("albums", again)
        assertEquals("Spotify is not needed to see it", 2, items(kept).size)
        assertTrue(kept.getString("note").contains("500"))
        post("/api/spotify", """{"do":"disconnect"}""", again)
        assertEquals(emptyList<String>(), dir.list().orEmpty().toList())
    }

    // -------------------------------------------------- what was allowed

    @Test
    fun `somebody who signed in before is asked once more, and Spotify is not bothered until then`() {
        val before = api(FakeSpotify.signedIn())
        assertFalse(before.get("/api/spotify", from = ON_DEVICE).json.getBoolean("library"))
        val answer = before.get("/api/spotify/library", mapOf("shelf" to "albums"), ON_DEVICE).json
        assertTrue(answer.getBoolean("signIn"))
        val refused = post("/api/spotify/save", """{"uri":"spotify:album:goo","saved":true}""", before)
        assertEquals(400, refused.status)
        assertTrue(refused.json.getString("error").contains("Sign in again"))
        assertEquals(emptyList<String>(), asked("/v1/me"))
    }

    @Test
    fun `the sign-in asks for the library, and what was allowed is what can be done`() {
        fun signIn(answer: String): JSONObject {
            spotify.signsIn = { MockResponse().setBody("""{"access_token":"a","expires_in":3600$answer}""") }
            val api = api(FakeSpotify.signedIn())
            val url = post("/api/spotify/sign-in", """{"clientId":""}""", api).json.getString("url").toHttpUrl()
            val scope = url.queryParameter("scope").orEmpty().split(" ")
            val wanted = "user-library-read user-library-modify playlist-read-private playlist-read-collaborative " +
                "user-read-playback-state user-modify-playback-state user-read-recently-played"
            assertEquals(wanted.split(" ").toSet(), scope.toSet())
            val state = url.queryParameter("state")
            return post("/api/spotify/signed-in", """{"code":"c","state":"$state"}""", api).json
        }
        val whole = signIn(""","refresh_token":"r"""")
        assertTrue("it says nothing when all of it is allowed", whole.getBoolean("library"))
        val narrow = signIn(""","refresh_token":"r","scope":"user-read-playback-state user-library-read"""")
        assertFalse(narrow.getBoolean("library"))
        val out = post("/api/spotify", """{"do":"disconnect"}""").json
        assertFalse("and signing out ends it", out.getBoolean("library"))
    }

    // ------------------------------------------------------------- the heart

    private fun heart(): Any = api.get(
        "/api/spotify/player", mapOf("album" to "Goo", "artist" to "Sonic Youth"), ON_DEVICE
    ).json.also { assertTrue(it.getBoolean("shown")) }.get("saved")

    @Test
    fun `the card says whether its album is saved, and nothing where that is not known`() {
        spotify.plays("goo", 2)
        spotify.on("Kitchen")
        assertEquals(true, heart())
        spotify.saved.clear()
        assertEquals(false, heart())
        spotify.instead = { if ("contains" in it) FakeSpotify.refuses(500) else null }
        assertEquals("the buttons are there all the same", JSONObject.NULL, heart())
        store.change { it.copy(scope = "") }
        val before = asked("contains").size
        assertEquals("it can be tapped, and then says what is missing", false, heart())
        assertEquals(before, asked("contains").size)
    }

    @Test
    fun `an album is saved and taken out, and the shelf knows of it`() {
        fun names() = items(shelf("albums")).map { it.getString("album") }
        assertEquals(listOf("Goo", "Dirty"), names())
        val out = post("/api/spotify/save", """{"uri":"spotify:album:goo","saved":false}""").json
        assertFalse(out.getBoolean("saved"))
        assertEquals(listOf("DELETE /v1/me/library?uris=spotify%3Aalbum%3Agoo"), asked("DELETE"))
        spotify.beforePart = { Thread.sleep(SLOW_MS) }
        fun atOnce() = items(api.get("/api/spotify/library", mapOf("shelf" to "albums"), ON_DEVICE).json)
            .map { it.getString("album") }
        assertEquals("before Spotify was asked again", listOf("Dirty"), atOnce())
        assertEquals(listOf("Dirty"), names())
        val back = post("/api/spotify/save", """{"album":"Goo","artist":"Sonic Youth","saved":true}""").json
        assertEquals("found by its names", "spotify:album:goo", back.getString("uri"))
        assertEquals(listOf("Goo", "Dirty"), names())
        for (saved in listOf(false, true)) post("/api/spotify/save", """{"uri":"spotify:album:goo","saved":$saved}""")
        assertEquals("a change of mind", listOf("Goo", "Dirty"), atOnce())
        spotify.albums["evol"] = Triple("EVOL", "Sonic Youth", 9)
        names()
        post("/api/spotify/save", """{"uri":"spotify:album:evol","saved":true}""")
        assertEquals(listOf("EVOL", "Goo", "Dirty"), names())
        assertEquals(400, post("/api/spotify/save", """{"uri":"spotify:playlist:x","saved":true}""").status)
        assertEquals(400, post("/api/spotify/save", """{"album":"Nothing","artist":"Nobody","saved":true}""").status)
    }

    // --------------------------------------------------- playing and adding

    @Test
    fun `what was chosen is what is played, by its address and not by a search`() {
        spotify.albums["mix"] = Triple("", "", 9)
        for (uri in listOf("spotify:album:dirty", "spotify:playlist:mix")) {
            val body = """{"uri":"$uri","album":"Dirty","artist":"Sonic Youth"}"""
            assertEquals("Playing on Kitchen", post("/api/spotify/play", body).json.getString("said"))
            assertEquals(uri, spotify.started!!.getString("context_uri"))
        }
        assertEquals(emptyList<String>(), asked("/search"))
        post("/api/spotify/play", """{"uri":"https://x.example/","album":"Goo","artist":"Sonic Youth"}""")
        assertEquals("anything else is not an address", "spotify:album:goo", spotify.started!!.getString("context_uri"))
    }

    @Test
    fun `and what is added to the end`() {
        spotify.plays("goo", 5)
        val body = """{"zone":"android:this","uri":"spotify:album:dirty","album":"Dirty","artist":"Sonic Youth"}"""
        assertTrue(post("/api/queue", body).json.getBoolean("queued"))
        assertEquals(listOf("dirty-1", "dirty-2", "dirty-3"), spotify.queued)
        assertEquals(emptyList<String>(), asked("/search"))
    }

    // ------------------------------------------------------------ who may

    @Test
    fun `it is nobody else's to see or to change`() {
        assertEquals(401, api.get("/api/spotify/library", mapOf("shelf" to "albums")).status)
        assertEquals(200, api.get("/api/spotify/library", mapOf("shelf" to "albums", "pin" to PIN)).status)
        assertEquals(401, api.post("/api/spotify/save", """{"uri":"spotify:album:goo","saved":false}""").status)
        assertEquals(405, api.get("/api/spotify/save", from = ON_DEVICE).status)
        assertEquals(400, api.get("/api/spotify/library", mapOf("shelf" to "attic"), ON_DEVICE).status)
        assertEquals(503, api(SpotifyStore.inMemory()).get("/api/spotify/library", from = ON_DEVICE).status)
        assertEquals(emptyList<String>(), asked("DELETE"))
    }

    private companion object {
        const val PIN = "482913"
        const val SLOW_MS = 200L
    }
}
