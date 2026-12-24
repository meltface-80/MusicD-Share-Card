package com.musicd.sharecard

import com.musicd.sharecard.api.CardApi
import com.musicd.sharecard.device.DeviceAudio
import com.musicd.sharecard.device.DeviceAudio.Access
import com.musicd.sharecard.device.DeviceAudio.Report
import com.musicd.sharecard.device.DeviceAudio.Session
import com.musicd.sharecard.device.DeviceSource
import com.musicd.sharecard.settings.Settings
import com.musicd.sharecard.settings.SettingsStore
import com.musicd.sharecard.source.PlayState
import com.musicd.sharecard.source.Playing
import com.musicd.sharecard.source.Source
import com.musicd.sharecard.source.Sources
import com.musicd.sharecard.source.ZoneRef
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Spotify on the phone, playing out of a speaker. The phone knows the record at once and the
 * room only when it has been asked, so the card is drawn from the one and finished from the other.
 */
class PhoneSteeringTest {

    /** Rooms that are found by a search, which ends when a test says so. */
    private class House(@Volatile var rooms: List<Playing>) : Source {
        override val name = "UPnP"
        val searched = CountDownLatch(1)
        @Volatile var found: List<Playing> = rooms
        val asked = java.util.Collections.synchronizedList(ArrayList<String>())
        override fun zones(): List<ZoneRef> {
            asked += "zones"
            return rooms.map { ZoneRef(name, it.zoneId, it.zoneName) }
        }
        override fun nowPlaying(zoneId: String?): Playing? {
            asked += zoneId ?: "best"
            return if (zoneId == null) rooms.firstOrNull() else rooms.firstOrNull { it.zoneId == "upnp:$zoneId" }
        }
        override fun search(pressed: Boolean) {
            searched.await(20, TimeUnit.SECONDS)
            rooms = found
        }
    }

    private val steering = Session(
        packageName = "com.spotify.music", state = "PLAYING", title = "Confusion", artist = "The Zutons",
        album = "Who Killed The Zutons?", artUri = "https://i.scdn.co/image/a", remote = true
    )
    private val wiim = playing("UPnP", "WiiM", "Who Killed the Zutons", "Zutons", "Confusion")
    private val tv = playing("UPnP", "TV", "Spiderland", "Slint")

    private lateinit var house: House
    private lateinit var sources: Sources

    private fun api(
        rooms: List<Playing>, sessions: List<Session> = listOf(steering),
        on: Set<String> = setOf(DEVICE, wiim.zoneId, tv.zoneId), searched: Boolean = true
    ): CardApi {
        house = House(rooms)
        if (searched) house.searched.countDown()
        sources = Sources(listOf(house, DeviceSource(DeviceAudio { Report(Access.GRANTED, sessions) })))
        return cardApi(sources, SettingsStore.inMemory(Settings(enabledZones = on)))
    }

    private fun ask(api: CardApi, vararg query: Pair<String, String>, from: String = ON_DEVICE): JSONObject =
        api.get("/api/now-playing", mapOf(*query), from).json

    @After
    fun stop() {
        house.searched.countDown()
        sources.stop()
    }

    @Test
    fun `the record is answered before any room has been asked, and the room is left open`() {
        val card = ask(api(listOf(wiim), searched = false), "here" to "1")
        assertEquals("Who Killed The Zutons?", card.getString("album"))
        assertFalse("the page is told to ask again", card.getBoolean("settled"))
        assertEquals("no room is named until it is known", "", card.getJSONObject("zone").getString("name"))
        assertEquals(emptyList<String>(), house.asked)
    }

    @Test
    fun `the next answer is the same record, in the room that plays it`() {
        val card = ask(api(listOf(tv, wiim)))
        assertFalse("another room playing is not a choice to make", card.has("choose"))
        assertEquals("WiiM", card.getJSONObject("zone").getString("name"))
        assertEquals("UPnP", card.getString("source"))
        assertEquals("as the app names it, so that nothing is drawn twice", "The Zutons", card.getString("artist"))
        assertTrue(card.getString("art").contains("i.scdn.co"))
        assertTrue(card.getBoolean("settled"))
    }

    @Test
    fun `this phone and the speaker it steers are one room playing`() {
        val far = ask(api(listOf(wiim)), from = ON_LAN)
        assertFalse(far.has("choose"))
        assertEquals("WiiM", far.getJSONObject("zone").getString("name"))
        assertEquals(listOf("WiiM"), sources.rooms().map { it.zone.name })
    }

    @Test
    fun `a speaker playing something else is still a choice`() {
        val card = ask(api(listOf(tv)))
        assertTrue(card.getBoolean("choose"))
        assertEquals(2, card.getJSONArray("rooms").length())
    }

    @Test
    fun `a paused speaker is not where the music is`() {
        val card = ask(api(listOf(wiim.copy(state = PlayState.PAUSED))))
        assertEquals("This device", card.getJSONObject("zone").getString("name"))
    }

    @Test
    fun `a room that only knows the song is matched by the song`() {
        val bare = wiim.copy(album = "")
        assertEquals("WiiM", ask(api(listOf(bare))).getJSONObject("zone").getString("name"))
        assertTrue(ask(api(listOf(bare.copy(track = "Railroad")))).getBoolean("choose"))
    }

    @Test
    fun `music out of this phone itself goes before what it steers`() {
        val own = steering.copy(remote = false, album = "Ensoulment", artist = "The The")
        val card = ask(api(listOf(wiim), sessions = listOf(steering, own)), "here" to "1")
        assertEquals("Ensoulment", card.getString("album"))
        assertTrue(card.getBoolean("settled"))
        assertEquals("both are playing, and one is a speaker", null, sources.elsewhere())
    }

    @Test
    fun `half a description, a paused app and a room switched off are not answered early`() {
        for (session in listOf(steering.copy(album = ""), steering.copy(state = "PAUSED"))) {
            assertFalse(ask(api(listOf(wiim), sessions = listOf(session)), "here" to "1").has("album"))
        }
        assertFalse(ask(api(listOf(wiim), on = setOf(wiim.zoneId)), "here" to "1").has("album"))
        assertFalse("nor to a browser across the house",
            ask(api(listOf(wiim)), "here" to "1", from = ON_LAN).has("album"))
    }

    @Test
    fun `a room somebody picked is waited for instead`() {
        val api = api(listOf(wiim, tv))
        ask(api, "zone" to tv.zoneId)
        assertFalse(ask(api, "here" to "1").has("album"))
    }

    // ---------------------------------------------- while the house is searched

    @Test
    fun `nothing yet is not the last word until the house has been searched`() {
        val api = api(emptyList(), sessions = emptyList(), searched = false)
        house.found = listOf(wiim)
        val early = ask(api)
        assertFalse(early.has("album"))
        assertFalse(early.getBoolean("settled"))
        assertTrue(api.get("/api/zones").json.getBoolean("searching"))

        thread {
            Thread.sleep(300)
            house.searched.countDown()
        }
        val late = ask(api, "found" to "1")
        assertEquals("WiiM", late.getJSONObject("zone").getString("name"))
        assertTrue(late.getBoolean("settled"))
        val zones = api.get("/api/zones", mapOf("found" to "1")).json
        assertFalse(zones.getBoolean("searching"))
        assertEquals(2, zones.getJSONArray("zones").length())
    }

    @Test
    fun `a paused record may be bettered by a search, and one playing may not`() {
        val paused = tv.copy(state = PlayState.PAUSED)
        assertFalse(ask(api(listOf(paused), sessions = emptyList(), searched = false)).getBoolean("settled"))
        stop()
        assertTrue(ask(api(listOf(tv), sessions = emptyList(), searched = false)).getBoolean("settled"))
    }

    @Test
    fun `a room picked by name is answered for as soon as it is known`() {
        val silent = Playing("UPnP", "upnp:TV", "TV", "", "", state = PlayState.STOPPED)
        val api = api(listOf(silent), sessions = emptyList(), searched = false)
        assertTrue(ask(api, "zone" to "upnp:TV").getBoolean("settled"))
        assertFalse("it may be found yet", ask(api, "zone" to wiim.zoneId).getBoolean("settled"))
    }

    private companion object {
        const val DEVICE = "android:this"
    }
}
