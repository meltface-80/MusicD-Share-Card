package com.musicd.sharecard

import com.musicd.sharecard.api.ArtProxy
import com.musicd.sharecard.api.Assets
import com.musicd.sharecard.api.CardApi
import com.musicd.sharecard.device.DeviceAudio
import com.musicd.sharecard.device.DeviceAudio.Access
import com.musicd.sharecard.device.DeviceAudio.Report
import com.musicd.sharecard.device.DeviceAudio.Session
import com.musicd.sharecard.device.DeviceSource
import com.musicd.sharecard.http.Request
import com.musicd.sharecard.meta.Metadata
import com.musicd.sharecard.meta.Pitchfork
import com.musicd.sharecard.meta.QobuzAlbum
import com.musicd.sharecard.meta.metadataHttpClient
import com.musicd.sharecard.settings.Settings
import com.musicd.sharecard.settings.SettingsStore
import com.musicd.sharecard.source.PlayState
import com.musicd.sharecard.source.Playing
import com.musicd.sharecard.source.Source
import com.musicd.sharecard.source.Sources
import com.musicd.sharecard.source.ZoneRef
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * "If the music is being played from an app on this phone it must detect it and
 * generate the share card regardless of what's detected on the local network."
 *
 * Asked for in those words, by somebody with Spotify playing on their phone and
 * an app telling them nothing was. So these run the real [DeviceSource] beside
 * a house that is ALSO playing, and assert what the house was asked as well as
 * what came back.
 */
class PhoneFirstTest {

    /** A house with music in it, that remembers being spoken to. */
    private class House(vararg rooms: Playing) : Source {
        override val name = "Sonos"
        private val rooms = rooms.associateBy { ZoneRef.rawOf(it.zoneId) }
        val asked = java.util.Collections.synchronizedList(ArrayList<String>())
        override fun start() {}
        override fun zones(): List<ZoneRef> {
            asked += "zones"
            return rooms.values.map { ZoneRef(name, it.zoneId, it.zoneName) }
        }
        override fun nowPlaying(zoneId: String?): Playing? {
            asked += zoneId ?: "best"
            return if (zoneId != null) rooms[zoneId] else rooms.values.firstOrNull()
        }
        override fun artHosts() = emptyList<String>()
    }

    private fun room(zone: String, album: String) = Playing(
        source = "Sonos", zoneId = ZoneRef.idFor("Sonos", zone), zoneName = zone,
        album = album, artist = "Slint", state = PlayState.PLAYING
    )

    private val spotify = Session(
        packageName = "com.spotify.music", label = "Spotify", state = "PLAYING",
        title = "Cognitive Dissident", artist = "The The", album = "Ensoulment"
    )

    private val kitchen = room("Kitchen", "Spiderland")
    private val lounge = room("Lounge", "Tweez")
    private val house = House(kitchen, lounge)

    private lateinit var sources: Sources

    private fun api(
        report: Report,
        on: Set<String> = setOf(DEVICE, kitchen.zoneId, lounge.zoneId),
        services: Set<String> = emptySet(),
        qobuz: QobuzAlbum? = null
    ): CardApi {
        val store = SettingsStore.inMemory(Settings(enabledZones = on, enabledServices = services))
        // The same wiring ShareCardApp uses: the notice reads the setting.
        val phone = DeviceSource(DeviceAudio { report }) { store.read().zoneEnabled(DEVICE) }
        sources = Sources(listOf(house, phone))
        val http = metadataHttpClient()
        return CardApi(
            sources, Metadata(http, "test"), Pitchfork(http, "test"), ArtProxy(http),
            Assets { null }, "1.0.0", settingsStore = store, qobuz = qobuz
        )
    }

    private fun get(
        api: CardApi,
        path: String,
        query: Map<String, String> = emptyMap(),
        from: String = PHONE
    ) = JSONObject(
        String(
            api.handle(Request("GET", path, query, emptyMap(), ByteArray(0), false, from)).body,
            Charsets.UTF_8
        )
    )

    private fun playing(api: CardApi, query: Map<String, String> = emptyMap(), from: String = PHONE) =
        get(api, "/api/now-playing", query, from)

    private val granted = Report(Access.GRANTED, listOf(spotify))

    // ------------------------------------------------- the phone goes first

    @Test
    fun `music on this phone is the card however much of the house is on`() {
        val card = playing(api(granted))
        assertEquals("Ensoulment", card.optString("album"))
        assertFalse("two rooms playing must not turn it into a chooser", card.has("choose"))
        assertEquals("the house was asked about: ${house.asked}", emptyList<String>(), house.asked)
    }

    @Test
    fun `and it is answered before the page has asked for the rooms`() {
        val card = playing(api(granted), mapOf("here" to "1"))
        assertEquals("Ensoulment", card.optString("album"))
        assertEquals("the house was asked about: ${house.asked}", emptyList<String>(), house.asked)
    }

    @Test
    fun `a browser across the house still gets the house`() {
        // From there the phone is one room of three.
        val api = api(granted)
        assertTrue(playing(api, from = LAPTOP).getBoolean("choose"))
        val here = playing(api, mapOf("here" to "1"), LAPTOP)
        assertFalse(here.has("album"))
    }

    @Test
    fun `a room picked by name is still that room`() {
        val api = api(granted)
        assertEquals("Spiderland", playing(api, mapOf("zone" to kitchen.zoneId)).optString("album"))
        // And the quick question neither answers over it nor forgets it, or a
        // reloaded page would lose the room somebody chose.
        assertFalse(playing(api, mapOf("here" to "1")).has("album"))
        assertEquals(kitchen.zoneId, sources.preferredZoneId)
    }

    @Test
    fun `switched off in Settings the phone says nothing`() {
        val api = api(granted, on = setOf(kitchen.zoneId))
        assertFalse(playing(api, mapOf("here" to "1")).has("album"))
        assertEquals("Spiderland", playing(api).optString("album"))
    }

    @Test
    fun `with nothing on the phone the house is asked as it always was`() {
        assertTrue(playing(api(Report(Access.GRANTED, emptyList()))).getBoolean("choose"))
    }

    // ------------------------------------------------------ when it is refused

    @Test
    fun `refused, the page on this phone is told it can offer the switch`() {
        val api = api(Report.DENIED, on = setOf(DEVICE))
        val quick = playing(api, mapOf("here" to "1"))
        assertTrue(quick.getBoolean("grant"))

        val full = playing(api)
        assertTrue(full.getBoolean("grant"))
        // "Nothing is playing" was said to somebody listening to Spotify.
        assertTrue(full.getString("reason"), full.getString("reason").contains("Android"))
        assertEquals("the button says it, so the paragraph need not",
            0, full.getJSONArray("notices").length())
    }

    @Test
    fun `refused, a card from the house still carries the way out`() {
        val chooser = playing(api(Report.DENIED))
        assertTrue(chooser.getBoolean("choose"))
        assertTrue(chooser.getBoolean("grant"))
        val card = playing(api(Report.DENIED, on = setOf(DEVICE, kitchen.zoneId)))
        assertEquals("Spiderland", card.getString("album"))
        assertTrue(card.getBoolean("grant"))
    }

    @Test
    fun `a room picked by name is not the place to mention it`() {
        val card = playing(api(Report.DENIED), mapOf("zone" to kitchen.zoneId))
        assertEquals("Spiderland", card.getString("album"))
        assertFalse(card.getBoolean("grant"))
    }

    @Test
    fun `only a hand on the phone can turn it on, so only the phone is offered it`() {
        val far = playing(api(Report.DENIED), from = LAPTOP)
        assertFalse(far.getBoolean("grant"))
        assertTrue(
            "from elsewhere the sentence is all there is",
            far.getJSONArray("notices").getString(0).contains("Notification access")
        )
    }

    @Test
    fun `nobody who has not asked for this room is asked for access`() {
        val card = playing(api(Report.DENIED, on = setOf(kitchen.zoneId)))
        assertFalse(card.getBoolean("grant"))
        assertEquals(0, card.getJSONArray("notices").length())
    }

    // ------------------------------------------- the app Discover opens

    private fun extras(api: CardApi, service: String?) = get(
        api, "/api/extras",
        mapOf("fast" to "1", "artist" to "The The", "album" to "Ensoulment") +
            (service?.let { mapOf("service" to it) } ?: emptyMap())
    )

    @Test
    fun `the service this device chose is linked whether or not it has a chip`() {
        val api = api(granted, services = setOf("deezer"))
        val answer = extras(api, "spotify")
        assertEquals("Spotify", answer.getJSONObject("preferred").getString("name"))
        assertEquals(
            "https://open.spotify.com/search/The%20The%20Ensoulment",
            answer.getJSONObject("preferred").getString("url")
        )
        // The chips under the card are still the household's own choice.
        assertEquals(1, answer.getJSONArray("links").length())
        assertEquals("deezer", answer.getJSONArray("links").getJSONObject(0).getString("service"))
    }

    @Test
    fun `nothing chosen, or a name nobody knows, is nobody's button`() {
        val api = api(granted)
        assertTrue(extras(api, null).isNull("preferred"))
        // Never somebody else's service under the name that was asked for.
        assertTrue(extras(api, "napster").isNull("preferred"))
    }

    @Test
    fun `Qobuz chosen for Discover is resolved even with its chip switched off`() {
        val looked = ArrayList<String>()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            looked += chain.request().url.toString()
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(404).message("no").body("".toResponseBody(null)).build()
        }.build()
        val api = api(granted, qobuz = QobuzAlbum(http, "test"))
        val record = mapOf("album" to "Ensoulment", "artist" to "The The")

        // Switched off means not looked up, as it always has.
        assertTrue(get(api, "/api/qobuz", record).isNull("url"))
        assertEquals(emptyList<String>(), looked)

        // Chosen by hand, a search link would land on the download store.
        get(api, "/api/qobuz", record + ("picked" to "1"))
        assertEquals(1, looked.size)
    }

    // ------------------------------------------------------------ the union

    @Test
    fun `a source that throws does not take the others down`() {
        val broken = object : Source {
            override val name = "Broken"
            override fun start() {}
            override fun zones() = emptyList<ZoneRef>()
            override fun nowPlaying(zoneId: String?): Playing? = null
            override fun artHosts() = emptyList<String>()
            override fun here(): Playing? = throw NoClassDefFoundError("x")
            override fun needsAccess(): Boolean = throw NoClassDefFoundError("x")
        }
        val all = Sources(listOf(broken, DeviceSource(DeviceAudio { granted })))
        assertEquals("Ensoulment", all.here()?.album)
        assertFalse(all.needsAccess())
        assertNull(Sources(listOf(broken)).here())
    }

    private companion object {
        const val PHONE = "127.0.0.1"
        const val LAPTOP = "192.168.0.42"
        const val DEVICE = "android:this"
    }
}
