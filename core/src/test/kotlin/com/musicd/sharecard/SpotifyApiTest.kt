package com.musicd.sharecard

import com.musicd.sharecard.FakeSpotify.Companion.uris
import com.musicd.sharecard.api.Assets
import com.musicd.sharecard.api.CardApi
import com.musicd.sharecard.device.DeviceAudio
import com.musicd.sharecard.device.DeviceAudio.Access
import com.musicd.sharecard.device.DeviceAudio.Report
import com.musicd.sharecard.device.DeviceAudio.Session
import com.musicd.sharecard.device.DeviceSource
import com.musicd.sharecard.device.SongWatch
import com.musicd.sharecard.discover.Alike
import com.musicd.sharecard.discover.GenreLookup
import com.musicd.sharecard.meta.Similar
import com.musicd.sharecard.meta.metadataHttpClient
import com.musicd.sharecard.settings.Settings
import com.musicd.sharecard.settings.SettingsStore
import com.musicd.sharecard.source.Sources
import com.musicd.sharecard.spotify.AddWhen
import com.musicd.sharecard.spotify.SpotifyState
import com.musicd.sharecard.spotify.SpotifyStore
import com.musicd.sharecard.webhook.WebhookStore
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.Closeable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** What the page asks about Spotify, and who may. */
class SpotifyApiTest {

    private val spotify = FakeSpotify().apply {
        albums["goo"] = Triple("Goo", "Sonic Youth", 5)
        albums["dirty"] = Triple("Dirty", "Sonic Youth", 3)
    }

    @After
    fun stop() = spotify.stop()

    private val page = Assets { path -> if (path == "spotify.html") "the way back".toByteArray() else null }

    private fun api(
        store: SpotifyStore, songs: SongWatch = SongWatch.NONE, app: String = "com.spotify.music", alike: Alike? = null
    ) = cardApi(
        Sources(listOf(DeviceSource(DeviceAudio {
            Report(Access.GRANTED, listOf(
                Session(app, "Player", "PLAYING", title = "Goo", artist = "Sonic Youth", album = "Goo")
            ))
        }, { true }))),
        SettingsStore.inMemory(Settings(enabledZones = setOf(DeviceSource.ZONE_ID))),
        page, alike = alike, spotify = spotify.account(store, songs)
    )

    private val connected = api(FakeSpotify.signedIn())

    @Test
    fun `connecting, from the Client ID to the way back`() {
        val store = SpotifyStore.inMemory()
        val api = api(store)
        val before = api.get("/api/spotify", from = ON_DEVICE).json
        assertFalse(before.getBoolean("connected"))
        assertEquals("http://127.0.0.1:8748/spotify", before.getString("returnTo"))

        val typed = """{"clientId":" ${FakeSpotify.CLIENT} "}"""
        val url = api.post("/api/spotify/sign-in", typed, ON_DEVICE).json.getString("url").toHttpUrl()
        assertEquals(FakeSpotify.CLIENT, url.queryParameter("client_id"))

        val back = mapOf("code" to "c", "state" to url.queryParameter("state")!!)
        assertEquals("the way back", api.get("/spotify", back, ON_DEVICE).text)
        assertTrue("opening an address changes nothing", spotify.forms.isEmpty())

        val after = api.post("/api/spotify/signed-in", JSONObject(back).toString(), ON_DEVICE).json
        assertTrue(after.getBoolean("connected"))
        assertEquals("refresh-2", store.read().refreshToken)
    }

    @Test
    fun `a Client ID that is not one is refused, and a kept one need not be typed`() {
        val api = api(SpotifyStore.inMemory())
        for (typed in listOf("", "my app", "https://example.com/")) {
            assertEquals(400, api.post("/api/spotify/sign-in", """{"clientId":"$typed"}""", ON_DEVICE).status)
        }
        val kept = api(SpotifyStore.inMemory(SpotifyState(FakeSpotify.CLIENT)))
        assertEquals(200, kept.post("/api/spotify/sign-in", """{"clientId":""}""", ON_DEVICE).status)
    }

    @Test
    fun `a sign-in that was turned down says so`() {
        val answer = connected.post("/api/spotify/signed-in", """{"error":"access_denied","state":"x"}""", ON_DEVICE)
        assertEquals(400, answer.status)
        assertTrue(answer.text, answer.text.contains("you did not allow it"))
    }

    /** Spotify sends the browser back to 127.0.0.1, which across the house is another machine. */
    @Test
    fun `only the phone itself may connect or change it, and a GET does neither`() {
        for (path in listOf("/api/spotify", "/api/spotify/sign-in", "/api/spotify/signed-in")) {
            assertEquals(path, 401, connected.post(path, "{}").status)
        }
        val pin = mapOf("pin" to PIN)
        val withPin = cardApi(
            webhooks = object : WebhookStore by WebhookStore.inMemory() { override fun pin() = PIN },
            spotify = spotify.account(FakeSpotify.signedIn())
        )
        assertEquals(403, withPin.post("/api/spotify", """{"do":"disconnect"}""", query = pin).status)
        assertFalse(withPin.get("/api/spotify").json.getBoolean("onDevice"))
        assertEquals(405, connected.get("/api/spotify/sign-in", from = ON_DEVICE).status)
        assertEquals(405, connected.get("/api/spotify/signed-in", from = ON_DEVICE).status)
    }

    @Test
    fun `no answer carries the token`() {
        for (path in listOf("/api/spotify", "/api/debug", "/api/settings")) {
            assertFalse(path, connected.get(path, from = ON_DEVICE).text.contains("refresh-1"))
        }
    }

    @Test
    fun `the way of adding is kept, and one there is not is refused`() {
        val store = FakeSpotify.signedIn()
        val answer = api(store).post("/api/spotify", """{"addWhen":"last"}""", ON_DEVICE)
        assertEquals("last", answer.json.getString("addWhen"))
        assertEquals(AddWhen.LAST_SONG, store.read().addWhen)
        assertEquals(400, api(store).post("/api/spotify", """{"addWhen":"never"}""", ON_DEVICE).status)
        assertEquals(400, api(store).post("/api/spotify", "{}", ON_DEVICE).status)
    }

    @Test
    fun `disconnecting forgets the sign-in and what waits, and keeps the Client ID`() {
        val store = FakeSpotify.signedIn(AddWhen.LAST_SONG)
        val api = api(store, songs = { _, _ -> Closeable { } })
        spotify.plays("goo", 2)
        assertTrue(queue(api).getBoolean("queued"))
        assertEquals("Dirty", api.get("/api/spotify").json.getJSONArray("waiting").getJSONObject(0).getString("album"))
        val after = api.post("/api/spotify", """{"do":"disconnect"}""", ON_DEVICE).json
        assertFalse(after.getBoolean("connected"))
        assertTrue(after.getBoolean("hasClientId"))
        assertEquals(0, after.getJSONArray("waiting").length())
    }

    @Test
    fun `what waits can be let go`() {
        var listening = false
        val api = api(FakeSpotify.signedIn(AddWhen.LAST_SONG), songs = { _, _ ->
            listening = true
            Closeable { listening = false }
        })
        spotify.plays("goo", 2)
        queue(api)
        assertTrue(listening)
        val after = api.post("/api/spotify", """{"do":"forget"}""", ON_DEVICE).json
        assertEquals(0, after.getJSONArray("waiting").length())
        assertTrue(after.getBoolean("connected"))
        assertFalse(listening)
    }

    private fun queue(api: CardApi) = api.post(
        "/api/queue", """{"album":"Dirty","artist":"Sonic Youth","zone":"${DeviceSource.ZONE_ID}"}""", ON_DEVICE
    ).json

    @Test
    fun `a tap on this phone's music adds to Spotify`() {
        spotify.plays("goo", 4)
        val answer = queue(connected)
        assertTrue(answer.toString(), answer.getBoolean("queued"))
        assertEquals("Added to the end", answer.getString("said"))
        assertTrue(answer.isNull("partly"))
        assertEquals(5, spotify.started!!.getJSONArray("uris").length())
        val notes = connected.get("/api/debug", from = ON_DEVICE).text
        assertTrue(notes, notes.contains("Sonic Youth: started again at 60 s, with 5 songs"))
    }

    @Test
    fun `the last song brings in what waits, all the way from Android's word`() {
        lateinit var heard: (String) -> Unit
        val api = api(FakeSpotify.signedIn(AddWhen.LAST_SONG), songs = { _, changed ->
            heard = changed
            Closeable { }
        })
        spotify.plays("goo", 4)
        assertEquals("Waits for the last song", queue(api).getString("said"))
        spotify.plays("goo", 5)
        val taken = CountDownLatch(3)
        spotify.instead = { line ->
            if ("/queue?" in line) taken.countDown()
            null
        }
        heard("goo 5")
        assertTrue("nothing was queued", taken.await(10, TimeUnit.SECONDS))
        assertEquals(uris("dirty", 1..3).map { it.substringAfterLast(':') }, spotify.queued)
    }

    @Test
    fun `only music from Spotify can be added to, and only once it is connected`() {
        fun canQueue(api: CardApi) =
            api.get("/api/now-playing", mapOf("zone" to DeviceSource.ZONE_ID)).json
                .getJSONObject("zone").getBoolean("canQueue")
        assertTrue(canQueue(connected))
        assertFalse(canQueue(api(FakeSpotify.signedIn(), app = "com.qobuz.music")))
        val apart = api(SpotifyStore.inMemory())
        assertFalse(canQueue(apart))
        val refused = apart.post(
            "/api/queue", """{"album":"Dirty","zone":"${DeviceSource.ZONE_ID}"}""", ON_DEVICE
        )
        assertEquals(503, refused.status)
    }

    @Test
    fun `a record's Spotify button adds to it once connected, and the others open their app`() {
        val query = mapOf("album" to "Dirty", "artist" to "Sonic Youth", "service" to "spotify,tidal", "fast" to "1")
        fun queues(api: CardApi, from: String = ON_DEVICE) =
            api.get("/api/extras", query, from).json.getJSONArray("preferred")
                .let { list -> List(list.length()) { list.getJSONObject(it).optString("queue") } }
        assertEquals(listOf(DeviceSource.ZONE_ID, ""), queues(connected))
        assertEquals(listOf("", ""), queues(api(SpotifyStore.inMemory())))
        assertEquals("a tablet has no PIN to add with", listOf("", ""), queues(connected, ON_LAN))
    }

    /** The room on the card may be a speaker that Spotify plays to, which has no queue to add to. */
    @Test
    fun `a suggestion that opens in Spotify adds to it, whatever room the card is from`() {
        val known = JSONArray().put(JSONObject().put("n", "Slint").put("a", "Spiderland").put("d", "1991"))
        val alike = Alike(
            Similar(metadataHttpClient(), "test"), GenreLookup({ null }),
            shelfWith("alike", "sonic youth|goo" to known.toString())
        )
        fun queue(api: CardApi, service: String, from: String = ON_DEVICE): String {
            val query = mapOf("album" to "Goo", "artist" to "Sonic Youth", "service" to service, "fast" to "1")
            return api.get("/api/similar", query, from).json.getJSONArray("acts").getJSONObject(0).optString("queue")
        }
        val api = api(FakeSpotify.signedIn(), alike = alike)
        assertEquals(DeviceSource.ZONE_ID, queue(api, "spotify"))
        assertEquals("", queue(api, "tidal"))
        assertEquals("a tablet has no PIN to add with", "", queue(api, "spotify", ON_LAN))
        assertEquals("", queue(api(SpotifyStore.inMemory(), alike = alike), "spotify"))
    }

    private companion object {
        const val PIN = "482913"
    }
}
