package com.musicd.sharecard

import com.musicd.sharecard.PlayingOnR7.Companion.R7
import com.musicd.sharecard.spotify.Record
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** How far the song is, what can be set while it goes on, and what comes after it. */
class PlayerDialsTest {

    private val r7 = PlayingOnR7()
    private val spotify = r7.spotify

    @After
    fun stop() = spotify.stop()

    private fun sets(answer: JSONObject) = answer.getJSONArray("sets").let { all ->
        List(all.length()) { all.getString(it) }
    }

    @Test
    fun `it says how far the song is, and what can be set`() {
        spotify.player!!.put("shuffle_state", true).put("repeat_state", "context")
        val on = r7.buttons()
        assertEquals("goo 2", on.getString("track"))
        assertEquals(listOf(60_000L, FakeSpotify.LENGTH_MS), listOf(on.getLong("atMs"), on.getLong("lengthMs")))
        assertTrue(on.getBoolean("shuffle"))
        assertEquals("context", on.getString("repeat"))
        assertEquals(40, on.getInt("volume"))
        assertEquals(listOf("seek", "volume", "shuffle", "repeat"), sets(on))

        val refused = JSONObject().put("seeking", true).put("toggling_shuffle", true).put("toggling_repeat_track", true)
        spotify.player!!.put("actions", JSONObject().put("disallows", refused))
        spotify.fixed = setOf(R7)
        spotify.on(R7)
        assertEquals(emptyList<String>(), sets(r7.buttons()))
        assertTrue(r7.buttons().isNull("volume"))
        spotify.player = null
        assertEquals("nothing is on", emptyList<String>(), sets(r7.buttons()))
        spotify.restricted = setOf(R7)
        r7.play(1)
        assertEquals("nor on a player that takes no commands", emptyList<String>(), sets(r7.buttons()))
    }

    @Test
    fun `each dial is answered once Spotify has caught up`() {
        spotify.behind = 1
        assertEquals(93_000, r7.send("player", "do" to "seek", "to" to "93000").json.getLong("atMs"))
        assertTrue(r7.send("player", "do" to "shuffle", "to" to "true").json.getBoolean("shuffle"))
        assertEquals("track", r7.send("player", "do" to "repeat", "to" to "track").json.getString("repeat"))
        assertEquals(1, spotify.waits)
        spotify.behind = 100
        val quiet = r7.send("player", "do" to "volume", "to" to "15").json
        assertEquals("a volume is not waited for", 15, quiet.getInt("volume"))
        assertEquals(1, spotify.waits)
        val off = r7.send("player", "do" to "repeat", "to" to "off").json
        assertEquals("and the rest is believed", "off", off.getString("repeat"))
        assertEquals(
            listOf("seek?position_ms=93000", "shuffle?state=true", "repeat?state=track", "volume?volume_percent=15",
                "repeat?state=off").map { "PUT /v1/me/player/$it" }, r7.commands()
        )
    }

    @Test
    fun `a dial takes nothing it does not have`() {
        val wrong = listOf("volume" to "101", "volume" to "loud", "seek" to "-1", "repeat" to "all", "shuffle" to "")
        for ((dial, to) in wrong) {
            assertEquals("$dial $to", 400, r7.send("player", "do" to dial, "to" to to).status)
        }
        spotify.player = null
        assertEquals(
            "Spotify is not playing a song. Start an album there first.",
            r7.send("player", "do" to "seek", "to" to "0").json.getString("error")
        )
        assertEquals(emptyList<String>(), r7.commands())
    }

    private fun looked(heard: String): JSONObject = r7.api.get(
        "/api/spotify/player", mapOf("album" to "Goo", "artist" to "Sonic Youth", "heard" to heard), ON_DEVICE
    ).json

    @Test
    fun `Spotify is asked again while it still tells of the song before the one this phone has heard`() {
        assertEquals("goo 2", looked("Goo 2").getString("track"))
        assertEquals(0, spotify.waits)
        var looks = 0
        spotify.instead = { line ->
            if (line == "GET /v1/me/player" && ++looks == 3) r7.play(3)
            null
        }
        assertEquals("goo 3", looked("Goo 3").getString("track"))
        assertEquals(2, spotify.waits)
        assertEquals("and not for ever", "goo 3", looked("Called something else").getString("track"))
        assertEquals(2 + 4, spotify.waits)
        assertEquals("nobody has told of a song", "goo 3", looked("").getString("track"))
        assertEquals(6, spotify.waits)
    }

    @Test
    fun `a pause that this phone tells of is waited for, and so is music that goes on`() {
        val goo = mapOf("album" to "Goo", "artist" to "Sonic Youth")
        fun told(playing: String) = r7.api.get("/api/spotify/player", goo + ("playing" to playing), ON_DEVICE)
            .json.getBoolean("playing")
        assertTrue(told("1"))
        assertEquals("it is so already", 0, spotify.waits)
        var looks = 0
        spotify.instead = { line ->
            if (line == "GET /v1/me/player" && ++looks == 2) spotify.player?.put("is_playing", false)
            null
        }
        assertEquals(false, told("0"))
        assertEquals(1, spotify.waits)
    }

    @Test
    fun `what comes next is listed in its order, for whoever holds the phone`() {
        val talk = JSONObject().put("uri", "spotify:episode:e").put("name", "An hour of talk")
            .put("show", JSONObject().put("name", "The Show"))
        spotify.next = listOf(spotify.coming("goo", 3), spotify.coming("dirty", 1), talk)
        val waits = Record("Dirty", "Sonic Youth", listOf("a"), System.currentTimeMillis())
        r7.store.change { it.copy(waiting = listOf(waits)) }
        val queue = r7.api.get("/api/spotify/queue", from = ON_DEVICE).json
        val next = queue.getJSONArray("next")
        assertEquals("goo 3 A Guest Goo 300000", next.getJSONObject(0).let {
            "${it.getString("title")} ${it.getString("artist")} ${it.getString("album")} ${it.getLong("lengthMs")}"
        })
        assertTrue("the small cover", next.getJSONObject(1).getString("art").contains("dirty-64"))
        assertEquals("The Show", next.getJSONObject(2).getString("artist"))
        assertTrue(next.getJSONObject(2).isNull("art"))
        assertEquals("Dirty", queue.getJSONArray("waiting").getJSONObject(0).getString("album"))
        assertEquals(401, r7.api.get("/api/spotify/queue").status)
    }
}
