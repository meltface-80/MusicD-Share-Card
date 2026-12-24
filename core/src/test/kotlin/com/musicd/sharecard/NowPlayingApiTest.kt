package com.musicd.sharecard

import com.musicd.sharecard.sonos.NowPlaying
import com.musicd.sharecard.sonos.SonosSource
import com.musicd.sharecard.sonos.TransportState
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The card, the chooser and the list of rooms, as the JSON the page parses.
 */
class NowPlayingApiTest {

    private val house = TwoRooms()

    private val blue = NowPlaying(album = "Blue", artist = "Joni Mitchell")
    private val spiderland = NowPlaying(album = "Spiderland", artist = "Slint")

    private fun nowPlaying(zone: String? = null): JSONObject {
        val query = if (zone == null) emptyMap() else mapOf("zone" to zone)
        return house.api().get("/api/now-playing", query).json
    }

    // ------------------------------------------------------------- the card

    @Test
    fun `the card names the album, the artist and the room`() {
        house.study.play(
            NowPlaying(
                track = "Good Morning, Captain",
                album = "Spiderland",
                artist = "Slint",
                artUri = "/getaa?u=x&v=53"
            )
        )

        val body = nowPlaying()
        assertTrue(body.getBoolean("playing"))
        assertEquals("Spiderland", body.getString("album"))
        assertEquals("Slint", body.getString("artist"))
        assertEquals("Study", body.getJSONObject("zone").getString("room"))
    }

    @Test
    fun `the cover is served from this app, never from the speaker`() {
        // A canvas that has drawn an image from another origin cannot be read
        // back, so there would be no picture to share.
        house.livingRoom.play(
            NowPlaying(album = "Mezzanine", artist = "Massive Attack", artUri = "/getaa?u=x&v=53")
        )

        val art = nowPlaying().getString("art")
        assertTrue("art must be served by this app: $art", art.startsWith("/api/art?u="))
        assertTrue("the player's own URL is carried in the query", art.contains("10.0.0.1"))
    }

    @Test
    fun `a record with no cover says so rather than pointing at nothing`() {
        house.livingRoom.play(NowPlaying(album = "Bootleg", artist = "Unknown"))
        assertTrue(nowPlaying().isNull("art"))
    }

    @Test
    fun `a silent household says why instead of drawing an empty card`() {
        val body = nowPlaying()
        assertFalse(body.getBoolean("playing"))
        assertEquals("Nothing is playing.", body.getString("reason"))
    }

    @Test
    fun `a radio stream is flagged, and the announcement becomes the credit`() {
        house.livingRoom.play(
            NowPlaying(track = "BBC Radio 6 Music", streamContent = "Bill Callahan - Drover")
        )
        house.livingRoom.currentUri = "x-sonosapi-stream:s20455?sid=254"

        val body = nowPlaying()
        assertTrue(body.getBoolean("stream"))
        assertEquals("Bill Callahan", body.getString("artist"))
    }

    @Test
    fun `the server streaming the music may serve its cover`() {
        // A music server on the LAN is neither a speaker nor public https, so
        // the art proxy allows it only once it has been seen carrying the audio.
        house.livingRoom.play(
            NowPlaying(
                album = "Heaven or Las Vegas",
                artist = "Cocteau Twins",
                uri = "http://192.168.0.57:3400/stream/track/1234.flac",
                artUri = "http://192.168.0.57:3400/art/YTpDb2N0ZWF1IFR3aW5z"
            )
        )

        val body = nowPlaying(TwoRooms.LIVING_ROOM)
        assertEquals("Heaven or Las Vegas", body.getString("album"))
        assertTrue(body.getString("art"), body.getString("art").startsWith("/api/art?u="))

        val sonos = SonosSource(house.household())
        assertFalse(
            "nothing is allowed before anything has been seen playing",
            sonos.artHosts().contains("192.168.0.57")
        )
        sonos.look()
        sonos.nowPlaying(null)
        assertTrue(
            "the streaming host must be allowed once it has been seen",
            sonos.artHosts().contains("192.168.0.57")
        )
        assertTrue("the speakers are still known", sonos.artHosts().contains("10.0.0.1"))
    }

    // --------------------------------------------------- one room, by name

    @Test
    fun `naming a zone pins the card to that room`() {
        house.livingRoom.play(blue)
        house.livingRoom.state = TransportState.PAUSED

        val body = nowPlaying(TwoRooms.LIVING_ROOM)
        assertEquals("Living Room", body.getJSONObject("zone").getString("room"))
        assertEquals("Blue", body.getString("album"))
    }

    @Test
    fun `a named room that is idle says so, and does not answer for another`() {
        house.livingRoom.play(blue)

        val body = nowPlaying(TwoRooms.STUDY)
        assertFalse(body.getBoolean("playing"))
        assertFalse("it must not describe the room that IS playing", body.has("album"))
        assertEquals("Nothing is playing in Study.", body.getString("reason"))
    }

    @Test
    fun `whatever's playing is not pinned to whoever answered last`() {
        house.livingRoom.play(blue)
        val api = house.api()

        api.get("/api/now-playing").json
        val zones = api.get("/api/zones").json
        assertTrue("nothing was chosen, so nothing is selected", zones.isNull("selected"))
    }

    // ---------------------------------------------------------- the chooser

    @Test
    fun `two rooms on offers the choice instead of picking one`() {
        house.livingRoom.play(blue)
        house.study.play(spiderland)

        val body = nowPlaying()
        assertTrue(body.optBoolean("choose"))
        // The page hides the card's own rows on this.
        assertFalse(body.getBoolean("playing"))
        assertFalse("a chooser is not a card", body.has("album"))

        val rooms = body.getJSONArray("rooms")
        assertEquals(2, rooms.length())
        val byRoom = (0 until rooms.length()).associate {
            rooms.getJSONObject(it).getString("name") to rooms.getJSONObject(it)
        }
        assertEquals("Blue", byRoom.getValue("Living Room").getString("album"))
        assertEquals("Spiderland", byRoom.getValue("Study").getString("album"))
        // Tapping a tile asks for the zone's own card by this id.
        assertTrue(byRoom.getValue("Study").getString("uid").startsWith("sonos:"))
    }

    @Test
    fun `one room on still draws the card, because one room is not a choice`() {
        house.livingRoom.play(blue)

        val body = nowPlaying()
        assertFalse("one room on is not a chooser", body.optBoolean("choose"))
        assertTrue(body.getBoolean("playing"))
        assertEquals("Blue", body.getString("album"))
    }

    @Test
    fun `naming a zone never opens the chooser, however many rooms are on`() {
        house.livingRoom.play(blue)
        house.study.play(spiderland)

        val body = nowPlaying(TwoRooms.STUDY)
        assertFalse(body.optBoolean("choose"))
        assertEquals("Spiderland", body.getString("album"))
        assertEquals("Study", body.getJSONObject("zone").getString("room"))
    }

    // ------------------------------------------------------------ the rooms

    @Test
    fun `the zone list names every playable group`() {
        val zones = house.api().get("/api/zones").json.getJSONArray("zones")
        assertEquals(2, zones.length())
        val names = (0 until zones.length()).map { zones.getJSONObject(it).getString("room") }
        assertTrue(names.containsAll(listOf("Living Room", "Study")))
    }
}
