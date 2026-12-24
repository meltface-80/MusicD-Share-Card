package com.musicd.sharecard

import com.musicd.sharecard.api.CardApi
import com.musicd.sharecard.device.DeviceAudio
import com.musicd.sharecard.device.DeviceAudio.Access
import com.musicd.sharecard.device.DeviceAudio.Report
import com.musicd.sharecard.device.DeviceAudio.Session
import com.musicd.sharecard.device.DeviceSource
import com.musicd.sharecard.meta.QobuzAlbum
import com.musicd.sharecard.settings.Settings
import com.musicd.sharecard.settings.SettingsStore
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
 * Music playing on the phone is the phone's card, whatever the house is doing.
 * These run the real [DeviceSource] beside a house that is also playing, and
 * assert what the house was asked as well as what came back.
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

    private fun room(zone: String, album: String) = playing("Sonos", zone, album, "Slint")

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
        // Wired as ShareCardApp wires it: the notice reads the setting.
        val phone = DeviceSource(DeviceAudio { report }) { store.read().zoneEnabled(DEVICE) }
        sources = Sources(listOf(house, phone))
        return cardApi(sources, store, qobuz = qobuz)
    }

    private fun playing(api: CardApi, query: Map<String, String> = emptyMap(), from: String = ON_DEVICE) =
        api.get("/api/now-playing", query, from).json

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
        val api = api(granted)
        assertTrue(playing(api, from = ON_LAN).getBoolean("choose"))
        val here = playing(api, mapOf("here" to "1"), ON_LAN)
        assertFalse(here.has("album"))
    }

    @Test
    fun `a room picked by name is still that room`() {
        val api = api(granted)
        assertEquals("Spiderland", playing(api, mapOf("zone" to kitchen.zoneId)).optString("album"))
        // The quick question neither answers over it nor forgets it.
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
        val far = playing(api(Report.DENIED), from = ON_LAN)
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

    // ------------------------------------------- the apps Discover opens

    private fun preferred(answer: JSONObject): Map<String, String> = answer.getJSONArray("preferred")
        .let { all -> (0 until all.length()).map(all::getJSONObject) }
        .associate { it.getString("name") to it.getString("url") }

    private fun extras(api: CardApi, service: String?) = api.get(
        "/api/extras",
        mapOf("fast" to "1", "artist" to "The The", "album" to "Ensoulment") +
            (service?.let { mapOf("service" to it) } ?: emptyMap())
    ).json

    @Test
    fun `the services this device chose are linked in its order, whether or not they have a chip`() {
        val api = api(granted, services = setOf("deezer"))
        val answer = extras(api, "spotify,qobuz")
        assertEquals(listOf("Spotify", "Qobuz"), preferred(answer).keys.toList())
        assertEquals("https://open.spotify.com/search/The%20The%20Ensoulment", preferred(answer)["Spotify"])
        // The chips under the card are still the household's own choice.
        assertEquals(1, answer.getJSONArray("links").length())
        assertEquals("deezer", answer.getJSONArray("links").getJSONObject(0).getString("service"))
    }

    @Test
    fun `nothing chosen, or a name nobody knows, is nobody's button`() {
        val api = api(granted)
        assertEquals(emptyMap<String, String>(), preferred(extras(api, null)))
        assertEquals(emptyMap<String, String>(), preferred(extras(api, "")))
        assertEquals(setOf("TIDAL"), preferred(extras(api, "napster,tidal")).keys)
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

        // Switched off means not looked up.
        assertTrue(api.get("/api/qobuz", record).json.isNull("url"))
        assertEquals(emptyList<String>(), looked)

        // Chosen by hand, it needs the album: a search link opens a shop.
        api.get("/api/qobuz", record + ("picked" to "1"))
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
        const val DEVICE = "android:this"
    }
}
