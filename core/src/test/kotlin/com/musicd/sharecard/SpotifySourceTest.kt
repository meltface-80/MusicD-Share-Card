package com.musicd.sharecard

import com.musicd.sharecard.settings.Settings
import com.musicd.sharecard.settings.SettingsStore
import com.musicd.sharecard.source.KnownAddresses
import com.musicd.sharecard.source.PlayState
import com.musicd.sharecard.source.Sources
import com.musicd.sharecard.spotify.SpotifyRemote
import com.musicd.sharecard.spotify.SpotifySource
import com.musicd.sharecard.spotify.SpotifyStore
import okhttp3.mockwebserver.MockResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The devices of somebody's Spotify as rooms, against [FakeSpotify]. */
class SpotifySourceTest {

    private val fake = FakeSpotify().apply {
        albums["heavy"] = Triple("Heavy Metal", "Cameron Winter", 10)
        devices = listOf("Kitchen", R7)
    }
    private val account = fake.account(FakeSpotify.signedIn())
    private val remembered = MemoryStore()

    private var now by fake::now
    private var wanted = true

    private fun source() = SpotifySource(account, KnownAddresses(remembered, "Spotify"), { now }) { wanted }

    private val source = source()

    @After
    fun stop() = fake.stop()

    private fun rooms(of: SpotifySource = source) = of.zones().map { it.name }

    private fun questions() = fake.asked.filter { "/player" in it }

    // ---------------------------------------------------------- the rooms

    @Test
    fun `whatever Spotify is open on is a room`() {
        assertEquals("nobody has asked yet", emptyList<String>(), rooms())
        source.look()
        assertEquals(listOf("Kitchen", R7), rooms())
        assertEquals(listOf("spotify:Kitchen", "spotify:$R7"), source.zones().map { it.id })
    }

    @Test
    fun `the one that plays is a room, though Spotify leaves its model out of the list`() {
        fake.devices = listOf("Kitchen")
        fake.plays("heavy", 1)
        fake.on(R7)
        source.look()
        assertEquals(setOf("Kitchen", R7), rooms().toSet())
    }

    @Test
    fun `two devices of one name are one room, and one without a name is none`() {
        fake.devices = listOf("Phone", "Phone", " ")
        source.look()
        assertEquals(listOf("Phone"), rooms())
    }

    @Test
    fun `the rooms are there when the app is opened again, before Spotify is asked`() {
        source.look()
        val asked = fake.asked.size
        val opened = source()
        opened.askKnown()
        assertEquals(listOf("Kitchen", R7), rooms(opened))
        assertEquals("the card would have waited for Spotify", asked, fake.asked.size)

        fake.devices = listOf(R7)
        opened.search(pressed = false)
        assertEquals("and then only those it is open on", listOf(R7), rooms(opened))
    }

    @Test
    fun `a Spotify that does not answer has not lost its rooms`() {
        source.look()
        fake.instead = { MockResponse().setResponseCode(503) }
        source.look()
        assertEquals(listOf("Kitchen", R7), rooms())
        assertTrue(source.diagnostics().any { "not known" in it })
    }

    @Test
    fun `without a sign-in there are no rooms, and nobody is asked`() {
        val nobody = SpotifySource(fake.account(SpotifyStore.inMemory()), KnownAddresses(remembered, "Spotify"))
        nobody.look()
        assertEquals(emptyList<String>(), rooms(nobody))
        assertNull(nobody.nowPlaying(null))
        assertEquals(emptyList<String>(), fake.asked)

        source.look()
        account.disconnect()
        assertEquals("nor after signing out", emptyList<String>(), rooms())
    }

    // ------------------------------------------------------ what is playing

    @Test
    fun `the record is the album's, by the album's own act`() {
        fake.albums["heavy"] = Triple("Heavy Metal", "Cameron Winter & Somebody", 10)
        fake.plays("heavy", 3)
        fake.on(R7)
        val playing = source.nowPlaying(R7)!!
        assertEquals("Heavy Metal", playing.album)
        assertEquals("Cameron Winter / Somebody", playing.artist)
        assertEquals("heavy 3", playing.track)
        assertEquals(PlayState.PLAYING, playing.state)
        assertEquals("https://i.scdn.co/image/heavy", playing.artUrl)
        assertEquals("spotify:$R7" to R7, playing.zoneId to playing.zoneName)
    }

    @Test
    fun `a room that is not the one playing says nothing`() {
        fake.plays("heavy", 3)
        fake.on(R7)
        assertNull(source.nowPlaying("Kitchen"))
        assertEquals(R7, source.nowPlaying(null)?.zoneName)
    }

    @Test
    fun `paused is not playing, and a podcast is not a record`() {
        fake.plays("heavy", 3)
        fake.on(R7)
        fake.player!!.put("is_playing", false)
        assertEquals(PlayState.PAUSED, source.nowPlaying(R7)?.state)
        now += 60_000
        fake.player!!.getJSONObject("item").put("type", "episode")
        assertNull(source.nowPlaying(R7))
    }

    @Test
    fun `Spotify is asked once for all of its rooms, and again the next time somebody looks`() {
        fake.plays("heavy", 3)
        fake.on(R7)
        for (room in listOf("Kitchen", R7, null)) source.nowPlaying(room)
        assertEquals(1, questions().size)
        now += 2_000
        fake.plays("heavy", 4)
        fake.on(R7)
        assertEquals("heavy 4", source.nowPlaying(R7)?.track)
    }

    @Test
    fun `what was heard before a command is not believed after it`() {
        fake.plays("heavy", 3)
        fake.on(R7)
        assertEquals("heavy 3", source.nowPlaying(R7)?.track)
        account.remote.press(SpotifyRemote.Press.NEXT, null)
        assertEquals("heavy 4", source.nowPlaying(R7)?.track)
    }

    @Test
    fun `with none of its rooms switched on it is not asked what it plays`() {
        wanted = false
        fake.plays("heavy", 3)
        fake.on(R7)
        assertNull(source.nowPlaying(null))
        assertEquals(emptyList<String>(), questions())

        assertFalse(Settings(enabledZones = setOf("upnp:uuid:1")).anyZoneOf("Spotify"))
        assertTrue(Settings(enabledZones = setOf("spotify:$R7")).anyZoneOf("Spotify"))
    }

    @Test
    fun `a busy Spotify does not hold the card up`() {
        val busy = MockResponse().setResponseCode(429).setHeader("Retry-After", "5")
        fake.instead = { asked -> busy.takeIf { "/player" in asked } }
        val from = System.nanoTime()
        assertNull(source.nowPlaying(R7))
        assertTrue("it sat the wait out", System.nanoTime() - from < 3_000_000_000)
        assertEquals("and it is not asked again and again", 1, questions().size)
    }

    @Test
    fun `one room that got no answer is enough for all of them`() {
        fake.instead = { asked -> FakeSpotify.refuses(500).takeIf { "/player" in asked } }
        for (room in listOf("Kitchen", R7)) assertNull(source.nowPlaying(room))
        assertEquals(1, questions().size)
        now += 2_000
        source.nowPlaying(R7)
        assertEquals("the next look is another one", 2, questions().size)
    }

    // ------------------------------------------------------------ the app

    @Test
    fun `a card of such a room can be added to`() {
        fake.plays("heavy", 3)
        fake.on(R7)
        fake.albums["goo"] = Triple("Goo", "Sonic Youth", 3)
        val api = cardApi(
            sources = Sources(listOf(source)), spotify = account,
            settings = SettingsStore.inMemory(Settings(enabledZones = setOf("spotify:$R7")))
        )
        val card = api.get("/api/now-playing", mapOf("zone" to "spotify:$R7")).json
        assertEquals("Heavy Metal", card.getString("album"))
        assertTrue(card.getJSONObject("zone").getBoolean("canQueue"))

        val asked = """{"zone":"spotify:$R7","album":"Goo","artist":"Sonic Youth"}"""
        assertTrue(api.post("/api/queue", asked, "127.0.0.1").json.getBoolean("queued"))
        assertEquals("spotify:track:goo-3", fake.started!!.getJSONArray("uris").let { it.getString(it.length() - 1) })
    }

    @Test
    fun `the remembered room goes where the music goes, where that is one switched on`() {
        val rooms = Sources(listOf(source))
        val shown = Settings(enabledZones = setOf("spotify:$R7", "spotify:Kitchen"))
        val api = cardApi(sources = rooms, spotify = account, settings = SettingsStore.inMemory(shown))
        fake.plays("heavy", 3)
        fake.on(R7)
        source.look()
        fun move(to: String) =
            api.post("/api/spotify/devices", """{"device":"id-$to"}""", "127.0.0.1").json.strOrNull("selected")
        assertNull("nobody chose a room", move("Kitchen"))
        rooms.preferredZoneId = "spotify:Kitchen"
        assertEquals("spotify:$R7", move(R7))
        assertEquals("spotify:$R7", move(R7))
        assertEquals("spotify:$R7", rooms.preferredZoneId)
    }

    private companion object {
        const val R7 = "FiiO R7"
    }
}
