package com.musicd.sharecard

import com.musicd.sharecard.device.DeviceAudio
import com.musicd.sharecard.device.DeviceAudio.Access
import com.musicd.sharecard.device.DeviceAudio.Report
import com.musicd.sharecard.device.DeviceAudio.Session
import com.musicd.sharecard.device.DeviceSource
import com.musicd.sharecard.http.Response
import com.musicd.sharecard.settings.Settings
import com.musicd.sharecard.settings.SettingsStore
import com.musicd.sharecard.source.Sources
import com.musicd.sharecard.spotify.LinedUp
import com.musicd.sharecard.spotify.Record
import com.musicd.sharecard.spotify.SpotifyState
import com.musicd.sharecard.spotify.SpotifyStore
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Spotify's buttons under the card, as the page asks for them and presses them. */
class PlayerApiTest {

    private val spotify = FakeSpotify().apply {
        albums["goo"] = Triple("Goo", "Sonic Youth", 5)
        albums["dirty"] = Triple("Dirty", "Sonic Youth", 3)
        devices = listOf(R7, "Kitchen")
    }
    private val store = FakeSpotify.signedIn()

    init {
        play(2)
    }

    /** Song [number] of Goo is on the FiiO. */
    private fun play(number: Int) {
        spotify.plays("goo", number)
        spotify.on(R7)
    }

    @After
    fun stop() = spotify.stop()

    private var app = "com.spotify.music"
    private val sources = Sources(listOf(DeviceSource(DeviceAudio {
        Report(Access.GRANTED, listOf(
            Session(app, "Player", "PAUSED", title = "Goo 2", artist = "Sonic Youth", album = "Goo")
        ))
    }, { true })))

    private fun api(store: SpotifyStore = this.store) = cardApi(
        sources, SettingsStore.inMemory(Settings(enabledZones = setOf(DeviceSource.ZONE_ID))),
        pin = { PIN }, spotify = spotify.account(store)
    )

    private val api = api()

    private fun buttons(album: String = "Goo", service: String = "spotify", from: String = ON_DEVICE) = api.get(
        "/api/spotify/player", mapOf("album" to album, "artist" to "Sonic Youth", "service" to service), from
    ).json

    /** "previous pause next", with a dash before one that cannot be pressed. */
    private fun drawn(answer: JSONObject): String = answer.getJSONArray("buttons").let { all ->
        List(all.length()) { all.getJSONObject(it) }
            .joinToString(" ") { (if (it.getBoolean("can")) "" else "-") + it.getString("do") }
    }

    private fun send(path: String, vararg said: Pair<String, String>): Response {
        val body = JSONObject().put("album", "Goo").put("artist", "Sonic Youth")
        for ((key, value) in said) body.put(key, value)
        return api.post("/api/spotify/$path", body.toString(), ON_DEVICE)
    }

    private fun press(what: String, device: String = ""): JSONObject =
        send("player", "do" to what, "device" to device).json

    private fun commands() = spotify.asked.filter { !it.startsWith("GET ") && "/api/token" !in it }

    private fun names(answer: JSONObject, list: String): List<String> =
        answer.getJSONArray(list).let { all -> List(all.length()) { all.getJSONObject(it).getString("name") } }

    // ------------------------------------------------ which buttons there are

    @Test
    fun `the record that Spotify plays has its buttons, and says what it plays on`() {
        val playing = buttons()
        assertTrue(playing.getBoolean("shown"))
        assertEquals("previous pause next", drawn(playing))
        assertEquals(R7, playing.getString("device"))
        assertTrue(playing.isNull("why"))
        spotify.player!!.put("is_playing", false)
        assertEquals("previous play next", drawn(buttons()))
    }

    @Test
    fun `there are none where they would act on something else, or for somebody who may not press them`() {
        fun isShown(answer: JSONObject) = answer.getBoolean("shown")
        assertFalse("another record is on the card", isShown(buttons(album = "Dirty")))
        assertFalse("a tablet has no PIN to press with", isShown(buttons(from = ON_LAN)))
        assertFalse(isShown(api(SpotifyStore.inMemory()).get("/api/spotify/player", from = ON_DEVICE).json))
        spotify.instead = { FakeSpotify.refuses(500) }
        assertFalse("a card is no worse for Spotify being down", isShown(buttons()))
    }

    @Test
    fun `what was paused long ago can be played again, if the card is Spotify's`() {
        spotify.player = null
        assertEquals("play", drawn(buttons()))
        assertEquals("", buttons().getString("device"))
        assertFalse(buttons(service = "qobuz").getBoolean("shown"))
    }

    @Test
    fun `a skip that Spotify would refuse cannot be pressed`() {
        val refused = JSONObject().put("skipping_prev", true).put("skipping_next", false)
        spotify.player!!.put("actions", JSONObject().put("disallows", refused))
        assertEquals("-previous pause next", drawn(buttons()))
    }

    @Test
    fun `a player that takes no commands has no buttons, and the reason why`() {
        spotify.restricted = setOf(R7)
        spotify.on(R7)
        assertEquals("", drawn(buttons()))
        assertEquals("Spotify does not let other apps control $R7.", buttons().getString("why"))
    }

    // ------------------------------------------------------- pressing them

    @Test
    fun `pause and play are answered once Spotify has caught up`() {
        spotify.behind = 2
        val paused = press("pause")
        assertEquals("previous play next", drawn(paused))
        assertFalse(paused.getBoolean("playing"))
        assertFalse(paused.getBoolean("changed"))
        assertEquals("one wait before each look but the first", 2, spotify.waits)
        assertEquals("previous pause next", drawn(press("play")))
        assertEquals(listOf("PUT /v1/me/player/pause", "PUT /v1/me/player/play"), commands())
    }

    @Test
    fun `what is paused already is not told so again`() {
        spotify.player!!.put("is_playing", false)
        assertEquals("previous play next", drawn(press("pause")))
        assertEquals(emptyList<String>(), commands())
    }

    @Test
    fun `a skip on the same album leaves the card, and one to another album says so`() {
        spotify.after = "dirty"
        assertTrue(press("next").isNull("card"))
        assertFalse("the third song is still Goo", press("previous").getBoolean("changed"))
        play(5)
        spotify.behind = 1
        val skipped = press("next")
        assertTrue(skipped.getBoolean("changed"))
        val card = skipped.getJSONObject("card")
        assertEquals("Dirty", card.getString("album"))
        assertEquals("spotify:$R7", card.getJSONObject("zone").getString("uid"))
        assertTrue(card.getJSONObject("zone").getBoolean("canPlay"))
        assertEquals(listOf("next", "previous", "next"), commands().map { it.substringAfterLast('/') })
    }

    @Test
    fun `another album is another card, though its name begins like this one's`() {
        spotify.albums["live"] = Triple("Goo Live", "Sonic Youth", 3)
        spotify.after = "live"
        play(5)
        assertEquals("Goo Live", press("next").getJSONObject("card").getString("album"))
    }

    @Test
    fun `going back from the first song starts it again, and is not waited for`() {
        play(1)
        assertFalse(press("previous").getBoolean("changed"))
        assertEquals(0, spotify.waits)
    }

    @Test
    fun `a command that was taken is believed, though Spotify's answers never know of it`() {
        spotify.behind = 100
        assertEquals("previous play next", drawn(press("pause")))
        spotify.instead = { line ->
            FakeSpotify.refuses(500).takeIf { line == "GET /v1/me/player" && commands().size > 1 }
        }
        val moved = send("devices", "device" to "id-Kitchen").json
        assertEquals("Kitchen", moved.getString("device"))
        assertTrue(moved.getBoolean("playing"))
    }

    @Test
    fun `a refusal gives its reason, and is in the diagnostics`() {
        spotify.instead = { if (it.startsWith("POST")) FakeSpotify.refuses(403, reason = "PREMIUM_REQUIRED") else null }
        val refused = send("player", "do" to "next")
        assertEquals(400, refused.status)
        assertEquals("Spotify only does this with Premium.", refused.json.getString("error"))
        val notes = api.get("/api/debug", from = ON_DEVICE).text
        assertTrue(notes, notes.contains("next on $R7: refused. Spotify only does this with Premium."))
        assertEquals(400, send("player", "do" to "louder").status)
    }

    @Test
    fun `with nothing active, play goes on where there is one place, and asks where there are more`() {
        spotify.player = null
        spotify.last = "goo"
        assertEquals(listOf(R7, "Kitchen"), names(press("play"), "choose"))
        assertEquals("nothing starts before somebody has said where", emptyList<String>(), commands())
        assertEquals("Kitchen", press("play", "id-Kitchen").getString("device"))

        spotify.player = null
        spotify.active = null
        spotify.devices = listOf(R7)
        val alone = press("play")
        assertEquals(R7, alone.getString("device"))
        assertTrue(alone.getBoolean("playing"))

        spotify.player = null
        spotify.devices = emptyList()
        spotify.active = null
        assertTrue(press("play").getString("error").startsWith("Spotify is not open anywhere."))
        assertEquals("Spotify is not playing a song. Start an album there first.", press("next").getString("error"))
    }

    // --------------------------------------------------------- the devices

    @Test
    fun `the music can be sent to whatever takes commands, by whoever may press`() {
        spotify.devices = listOf(R7, "Kitchen", "Car")
        spotify.restricted = setOf("Car")
        assertEquals(listOf(R7, "Kitchen"), names(api.get("/api/spotify/devices", from = ON_DEVICE).json, "devices"))
        assertEquals(401, api.get("/api/spotify/devices").status)
        assertEquals(200, api.get("/api/spotify/devices", mapOf("pin" to PIN)).status)
    }

    @Test
    fun `the music goes on in another room, and the remembered room goes with it`() {
        sources.preferredZoneId = DeviceSource.ZONE_ID
        assertEquals("a press moves nothing", DeviceSource.ZONE_ID, press("play").getString("selected"))
        val moved = send("devices", "device" to "id-Kitchen").json
        assertEquals("Kitchen", moved.getString("device"))
        assertFalse(moved.getBoolean("changed"))
        assertTrue("no such room is switched on, so none is remembered", moved.isNull("selected"))
        assertNull(sources.preferredZoneId)
        assertEquals(listOf("PUT /v1/me/player"), commands())
        val gone = send("devices", "device" to "id-Attic").json
        assertEquals("Spotify is no longer open there.", gone.getString("error"))
        assertEquals(400, send("devices").status)
    }

    @Test
    fun `paused music that is moved stays paused`() {
        press("pause")
        val moved = send("devices", "device" to "id-Kitchen").json
        assertEquals("Kitchen", moved.getString("device"))
        assertFalse(moved.getBoolean("playing"))
    }

    // ----------------------------------------------------------- play now

    @Test
    fun `a record plays from its first song, as an album, where the music is`() {
        val held = listOf(Record("A", "B", listOf("c")))
        store.change { it.copy(linedUp = LinedUp(listOf("spotify:track:x")), waiting = held) }
        val playing = send("play", "album" to "Dirty").json
        assertEquals("Playing on $R7", playing.getString("said"))
        assertTrue("the card is about another record now", playing.getBoolean("changed"))
        assertEquals("spotify:album:dirty", spotify.started!!.getString("context_uri"))
        assertEquals(0, spotify.started!!.getJSONObject("offset").getInt("position"))
        assertEquals("PUT /v1/me/player/play?device_id=id-FiiO%20R7", commands().single().replace("+", "%20"))
        assertEquals("what was lined up is gone", LinedUp(), store.read().linedUp)
        assertEquals("what waits still waits", 1, store.read().waiting.size)
    }

    @Test
    fun `a record is never started somewhere nobody chose`() {
        spotify.restricted = setOf(R7)
        spotify.on(R7)
        assertEquals(listOf("Kitchen"), names(send("play", "album" to "Dirty").json, "choose"))
        spotify.player = null
        spotify.restricted = emptySet()
        assertEquals(listOf(R7, "Kitchen"), names(send("play", "album" to "Dirty").json, "choose"))
        assertEquals(emptyList<String>(), commands())
        val chosen = send("play", "album" to "Dirty", "device" to "id-Kitchen").json
        assertEquals("Playing on Kitchen", chosen.getString("said"))
    }

    @Test
    fun `a record that Spotify does not have is not replaced with another`() {
        val answer = send("play", "album" to "Daydream Nation")
        assertEquals("Spotify does not have \"Daydream Nation\" by Sonic Youth.", answer.json.getString("error"))
        assertEquals(400, send("play", "album" to "").status)
        assertEquals(emptyList<String>(), commands())
    }

    // ---------------------------------------------------------- who may press

    @Test
    fun `nothing is pressed by a GET, nor without the PIN, nor before Spotify is connected`() {
        for (path in listOf("/api/spotify/player", "/api/spotify/devices", "/api/spotify/play")) {
            assertEquals(path, 401, api.post(path, """{"do":"pause","device":"id-Kitchen","album":"Goo"}""").status)
        }
        assertEquals(405, api.get("/api/spotify/play", from = ON_DEVICE).status)
        assertEquals(emptyList<String>(), commands())
        val apart = api(SpotifyStore.inMemory(SpotifyState(FakeSpotify.CLIENT)))
        assertEquals(503, apart.post("/api/spotify/player", """{"do":"pause"}""", ON_DEVICE).status)
    }

    @Test
    fun `a record can be played now where Spotify is what the room plays, and by the phone itself`() {
        fun canPlay(from: String = ON_DEVICE) =
            api.get("/api/now-playing", mapOf("zone" to DeviceSource.ZONE_ID), from).json
                .getJSONObject("zone").getBoolean("canPlay")
        assertTrue(canPlay())
        assertFalse("a tablet has no PIN to press with", canPlay(ON_LAN))
        app = "com.qobuz.music"
        assertFalse(canPlay())
    }

    private companion object {
        const val PIN = "482913"
        const val R7 = "FiiO R7"
    }
}
