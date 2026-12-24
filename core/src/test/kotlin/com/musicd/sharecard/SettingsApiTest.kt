package com.musicd.sharecard

import com.musicd.sharecard.api.CardApi
import com.musicd.sharecard.meta.Reviews
import com.musicd.sharecard.settings.Settings
import com.musicd.sharecard.settings.SettingsStore
import com.musicd.sharecard.source.Sources
import com.musicd.sharecard.source.ZoneRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The settings screen, through the routes it is driven by. A fresh install finds
 * the house and shows none of it: rooms and services are both opt-in.
 */
class SettingsApiTest {

    private val kitchenId = ZoneRef.idFor("Sonos", "Kitchen")
    private val loungeId = ZoneRef.idFor("Sonos", "Lounge")
    private val kitchenOn = """{"zones":{"$kitchenId":true}}"""

    /** A record, asked about from the cache only. */
    private val spiderland = mapOf("album" to "Spiderland", "artist" to "Slint", "fast" to "1")

    private lateinit var source: FakeSource
    private lateinit var store: SettingsStore

    private fun api(settings: Settings = Settings()): CardApi {
        source = FakeSource(
            "Sonos",
            mapOf(
                "Kitchen" to playing("Sonos", "Kitchen", "Spiderland", "Slint"),
                "Lounge" to playing("Sonos", "Lounge", "Loveless", "Slint")
            )
        )
        store = SettingsStore.inMemory(settings)
        return cardApi(Sources(listOf(source)), store)
    }

    // ------------------------------------------------------- a fresh install

    @Test
    fun `a fresh install finds the rooms and shows none of them`() {
        val api = api()
        assertEquals(0, api.get("/api/zones").json.getJSONArray("zones").length())

        val card = api.get("/api/now-playing", mapOf("zone" to "")).json
        assertFalse(card.getBoolean("playing"))
        assertTrue(
            "the empty state must point at Settings, not the network: " +
                card.getString("reason"),
            card.getString("reason").contains("Settings")
        )
    }

    @Test
    fun `the settings screen lists the rooms that are switched off`() {
        val api = api()
        val zones = api.get("/api/settings", mapOf("zones" to "1")).json.getJSONArray("zones")
        assertEquals(2, zones.length())
        assertFalse(zones.getJSONObject(0).getBoolean("enabled"))
        assertFalse(api.get("/api/settings").json.getBoolean("anyZoneEnabled"))
    }

    @Test
    fun `every streaming service is listed and off`() {
        val services = api().get("/api/settings").json.getJSONArray("services")
        assertTrue(services.length() >= 7)
        for (i in 0 until services.length()) {
            assertFalse(
                services.getJSONObject(i).getString("id") + " should start switched off",
                services.getJSONObject(i).getBoolean("enabled")
            )
        }
    }

    @Test
    fun `setup says which build this is`() {
        val answer = api().get("/api/setup").json
        assertEquals("1.0.0", answer.getString("version"))
        assertFalse(
            "the version must never be the literal string null on Android",
            answer.getString("version") == "null"
        )
    }

    // --------------------------------------------------------- switching on

    @Test
    fun `enabling a room puts it in the picker and lets it answer`() {
        val api = api()
        api.post("/api/settings", kitchenOn, ON_DEVICE)

        val zones = api.get("/api/zones").json.getJSONArray("zones")
        assertEquals(1, zones.length())
        assertEquals("Kitchen", zones.getJSONObject(0).getString("name"))

        val card = api.get("/api/now-playing", mapOf("zone" to "")).json
        assertTrue(card.getBoolean("playing"))
        assertEquals("Spiderland", card.getString("album"))
    }

    @Test
    fun `a room that is still switched off is never asked`() {
        val api = api()
        api.post("/api/settings", kitchenOn, ON_DEVICE)
        source.askedFor.clear()

        api.get("/api/now-playing", mapOf("zone" to loungeId))
        assertTrue(
            "the switched-off speaker was reached: ${source.askedFor}",
            source.askedFor.none { it == "Lounge" }
        )
    }

    @Test
    fun `the choice survives being read back`() {
        val api = api()
        api.post("/api/settings", kitchenOn, ON_DEVICE)
        assertEquals(setOf(kitchenId), store.read().enabledZones)
        assertTrue(api.get("/api/settings").json.getBoolean("anyZoneEnabled"))
    }

    @Test
    fun `naming only one thing leaves the rest alone`() {
        // Two devices with the page open must not overwrite each other.
        val api = api(Settings(enabledZones = setOf(loungeId), enabledServices = setOf("tidal")))
        api.post("/api/settings", kitchenOn, ON_DEVICE)

        assertEquals(setOf(loungeId, kitchenId), store.read().enabledZones)
        assertEquals(setOf("tidal"), store.read().enabledServices)
    }

    // --------------------------------------------------- who may change what

    @Test
    fun `changing settings from another device needs the PIN`() {
        val refused = api().post("/api/settings", kitchenOn, ON_LAN)
        assertEquals(401, refused.status)
        assertTrue(store.read().noZonesChosen)
    }

    @Test
    fun `the PIN lets another device change settings, and only this one is shown it`() {
        val api = cardApi(settings = SettingsStore.inMemory(), pin = { "123456" })
        for (wrong in listOf("", "654321")) {
            assertEquals(401, api.post("/api/settings", kitchenOn, ON_LAN, mapOf("pin" to wrong)).status)
        }
        assertEquals(200, api.post("/api/settings", kitchenOn, ON_LAN, mapOf("pin" to "123456")).status)

        assertEquals("123456", api.get("/api/setup", from = ON_DEVICE).json.getString("pin"))
        for (path in listOf("/api/setup", "/api/settings", "/api/debug")) {
            assertFalse(path, api.get(path, mapOf("pin" to "123456")).text.contains("123456"))
        }
    }

    @Test
    fun `settings refuses a GET that tries to write`() {
        api().get("/api/settings", mapOf("zones" to """{"$kitchenId":true}"""))
        assertTrue(store.read().noZonesChosen)
    }

    @Test
    fun `a browser on another device has to prove itself and this one does not`() {
        val far = api().get("/api/setup").json
        assertFalse(far.getBoolean("mayConfigure"))
        assertTrue("the PIN is shown on the device's own screen only", far.isNull("pin"))

        assertEquals(401, api().post("/api/settings", kitchenOn, ON_LAN).status)
        assertEquals(emptySet<String>(), store.read().enabledZones)

        assertEquals(200, api().post("/api/settings", kitchenOn, ON_DEVICE).status)
        assertEquals(setOf(kitchenId), store.read().enabledZones)
    }

    // --------------------------------------------------------- the services

    @Test
    fun `a switched-off service loses its link`() {
        val api = api(
            Settings(
                enabledZones = setOf(kitchenId),
                enabledServices = setOf("qobuz", "spotify", "apple", "amazon", "deezer", "bandcamp")
            )
        )
        val links = api.get("/api/extras", spiderland).json.getJSONArray("links")
        val ids = (0 until links.length()).map { links.getJSONObject(it).getString("service") }
        assertFalse("tidal is switched off and must not be linked", ids.contains("tidal"))
        assertTrue("everything else still links", ids.contains("spotify"))
    }

    /** Qobuz is the one service with a request behind it: it reads a page. */
    @Test
    fun `switching Qobuz off stops the lookup, not just the chip`() {
        val api = api(Settings(enabledZones = setOf(kitchenId), enabledServices = setOf("tidal")))
        val answer = api.get(
            "/api/qobuz", mapOf("album" to "Spiderland", "artist" to "Slint")
        ).json
        assertTrue("a switched-off Qobuz must resolve nothing", answer.isNull("url"))
    }

    // ---------------------------------------------------------- the reviews

    /** The names in the reading row under Spiderland. */
    private fun readingRow(api: CardApi): List<String> {
        val reading = api.get("/api/extras", spiderland).json.getJSONArray("reading")
        return (0 until reading.length()).map { reading.getJSONObject(it).getString("name") }
    }

    @Test
    fun `the reviews screen lists both kinds with their own defaults`() {
        val reviews = api().get("/api/settings").json.getJSONArray("reviews")
        val byId = (0 until reviews.length()).associate {
            val r = reviews.getJSONObject(it)
            r.getString("id") to r
        }
        assertTrue("the album sources start on", byId.getValue("wikipedia").getBoolean("enabled"))
        assertTrue(byId.getValue("pitchfork").getBoolean("enabled"))
        assertTrue(byId.getValue("allmusic").getBoolean("enabled"))
        assertFalse(byId.getValue("wikipedia-artist").getBoolean("enabled"))
        assertFalse(byId.getValue("allmusic-artist").getBoolean("enabled"))
        // The page groups on this.
        assertEquals("album", byId.getValue("wikipedia").getString("kind"))
        assertEquals("artist", byId.getValue("wikipedia-artist").getString("kind"))
    }

    @Test
    fun `switching a review source off is remembered without disturbing the rest`() {
        api().post("/api/settings", """{"reviews":{"pitchfork":false}}""", ON_DEVICE)
        assertFalse(store.read().reviewEnabled("pitchfork"))
        assertTrue("switching a score off must not take the blurb with it",
            store.read().reviewEnabled("wikipedia"))
    }

    @Test
    fun `a review source this version has never heard of is refused`() {
        api().post("/api/settings", """{"reviews":{"not-a-source":true}}""", ON_DEVICE)
        assertFalse(store.read().enabledReviews.orEmpty().contains("not-a-source"))
    }

    @Test
    fun `switching AllMusic on puts a chip in the reading row`() {
        val names = readingRow(api(Settings(enabledZones = setOf(kitchenId))))
        assertTrue("AllMusic is on by default and should be offered: $names",
            names.any { it == "AllMusic" })
        assertFalse(names.any { it.startsWith("AllMusic: ") })
        assertFalse(names.any { it.startsWith("Wikipedia: ") })
    }

    @Test
    fun `switching the artist sources on adds them and nothing else`() {
        val settings = Settings(enabledZones = setOf(kitchenId)).withReview("allmusic-artist", true)
        val names = readingRow(api(settings))
        assertTrue("the artist chip says it is the artist one: $names",
            names.any { it == "AllMusic artist" })
        // Every chip is one size, and a long credit would not fit in it.
        assertTrue("a chip label is carrying the record's artist: $names",
            names.none { it.contains("Slint") })
    }

    @Test
    fun `switching every review source off leaves the reading row empty`() {
        var settings = Settings(enabledZones = setOf(kitchenId))
        for (id in Reviews.IDS) settings = settings.withReview(id, false)
        val answer = api(settings).get("/api/extras", spiderland).json
        assertEquals(0, answer.getJSONArray("reading").length())
        // And the words that would have gone on the card are gone with them.
        assertTrue(answer.isNull("bio"))
        assertTrue(answer.isNull("score"))
    }
}
