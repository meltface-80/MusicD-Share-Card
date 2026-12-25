package com.musicd.sharecard

import com.musicd.sharecard.PlayingOnR7.Companion.R7
import com.musicd.sharecard.device.DeviceSource
import com.musicd.sharecard.spotify.SpotifySignIn
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Looking at what Spotify plays when nobody has pressed anything: when that is worth it, and how often it may be. */
class OwnLooksTest {

    private val r7 = PlayingOnR7(FakeSpotify.signedIn(scope = SpotifySignIn.SCOPE))
    private val spotify = r7.spotify

    @After
    fun stop() = spotify.stop()

    /** The page looks by itself, showing [album] with the sleeve and heart of the one at [uri]. */
    private fun look(album: String = "Goo", uri: String = "spotify:album:goo", vararg more: Pair<String, String>) =
        r7.buttons(album, more = mapOf("itself" to "1", "uri" to uri) + more)

    private fun questions() = spotify.asked.filter { "/v1/" in it }

    private fun next(answer: JSONObject): Long? = if (answer.isNull("nextMs")) null else answer.getLong("nextMs")

    private fun diagnostics() = r7.api.get("/api/debug", from = ON_DEVICE).json.toString()

    private fun refuseFor(seconds: Int) {
        spotify.instead = { FakeSpotify.refuses(429).setHeader("Retry-After", "$seconds") }
        assertFalse(look().getBoolean("looked"))
        spotify.instead = { null }
    }

    // ------------------------------------------------------ when it is worth it

    @Test
    fun `the next look is when the song is over, and a moment later`() {
        assertEquals(FakeSpotify.LENGTH_MS - 60_000 + 2_000, next(r7.buttons()))
        assertEquals("the same for one that nobody asked for", FakeSpotify.LENGTH_MS - 60_000 + 2_000, next(look()))
        spotify.player!!.put("is_playing", false)
        assertNull("paused, it is never over", next(look()))
        spotify.player = null
        assertNull(next(look()))
    }

    @Test
    fun `an answer to a press says when, too`() {
        val skipped = r7.send("player", "do" to "next").json
        assertEquals("from its first second", FakeSpotify.LENGTH_MS + 2_000, next(skipped))
    }

    @Test
    fun `a song that never ends is looked at less and less, and then no more`() {
        spotify.player!!.put("progress_ms", FakeSpotify.LENGTH_MS)
        assertEquals(listOf(4_000L, 8_000L, 16_000L, 32_000L, 64_000L, null), List(6) { next(look()) })
        r7.play(3)
        assertEquals("another song begins it anew", FakeSpotify.LENGTH_MS - 60_000 + 2_000, next(look()))
    }

    @Test
    fun `an answer that did not come changes nothing, and is asked for again later`() {
        spotify.instead = { FakeSpotify.refuses(500) }
        val answers = List(6) { look() }
        assertTrue(answers.none { it.has("shown") || it.getBoolean("looked") })
        assertEquals(listOf(4_000L, 8_000L, 16_000L, 32_000L, 64_000L, null), answers.map(::next))
    }

    // ------------------------------------------------------ what one costs

    @Test
    fun `a look at the same record is one question, and at another one it is two`() {
        val same = look()
        assertEquals(listOf("GET /v1/me/player"), questions())
        assertFalse("the page knows whether it is saved", same.has("saved"))
        assertFalse(same.has("card"))

        spotify.asked.clear()
        assertFalse(look(uri = "").isNull("saved"))
        assertEquals(2, questions().size)
    }

    @Test
    fun `where Spotify went on to another record, that one comes with the answer`() {
        spotify.plays("dirty", 1)
        spotify.on(R7)
        val on = look()
        assertTrue(on.getBoolean("shown"))
        assertEquals("Dirty", on.getJSONObject("card").getString("album"))
        assertEquals("spotify:album:dirty", on.getString("uri"))
        assertTrue(on.has("saved"))
        assertEquals(2, questions().size)
        assertFalse("somebody who presses asks the rooms too", r7.buttons().getBoolean("shown"))
    }

    @Test
    fun `that is not said over what this phone plays, nor of another room than the chosen one`() {
        spotify.plays("dirty", 1)
        spotify.on(R7)
        fun isShown(vararg more: Pair<String, String>) = look(more = more).getBoolean("shown")
        assertFalse(isShown("heard" to "dirty 1"))
        assertFalse(isShown("zone" to DeviceSource.ZONE_ID))
        assertTrue(isShown("zone" to "spotify:$R7"))
        spotify.player!!.getJSONObject("item").put("type", "episode")
        assertFalse("a podcast is no record", isShown())
    }

    @Test
    fun `what was said a moment ago is not asked for again, and the song has gone on since`() {
        look()
        val asked = questions().size
        spotify.now += 1_500
        val again = r7.api.get("/api/spotify/player", mapOf(
            "album" to "Goo", "artist" to "Sonic Youth", "itself" to "1", "uri" to "spotify:album:goo"
        ), ON_DEVICE).json
        assertEquals(asked, questions().size)
        assertEquals(61_500L, again.getLong("atMs"))
        assertTrue("it costs nothing", diagnostics().contains("looks by itself within the hour: 1\""))
    }

    @Test
    fun `what was said before a press is not believed after it`() {
        r7.send("player", "do" to "volume", "to" to "70")
        val at = r7.api.get("/api/spotify/player", mapOf("album" to "Goo", "artist" to "Sonic Youth"), ON_DEVICE)
        assertEquals(70, at.json.getInt("volume"))
    }

    // ------------------------------------------------------ how often it may be

    @Test
    fun `sixty times an hour, and somebody who presses is not counted`() {
        repeat(60) { assertTrue(look().getBoolean("shown")) }
        val asked = questions().size
        val refused = look()
        assertFalse(refused.getBoolean("looked"))
        assertEquals(asked, questions().size)
        assertTrue(r7.buttons().getBoolean("shown"))
        val wait = next(refused)!!
        assertEquals("until the first of them is an hour ago", 60 * 60_000 - 60 * PlayingOnR7.LATER_MS, wait)
        spotify.now += wait - PlayingOnR7.LATER_MS
        assertTrue(look().getBoolean("shown"))
    }

    @Test
    fun `none while Spotify wants a break, nor for a while after it`() {
        refuseFor(120)
        val asked = questions().size
        val wait = next(look())!!
        assertEquals((120 + 15 * 60) * 1000L - PlayingOnR7.LATER_MS, wait)
        spotify.now += 130_000
        assertFalse("what somebody presses comes first", look().getBoolean("looked"))
        assertEquals(asked, questions().size)
        assertTrue(r7.buttons().getBoolean("shown"))
        spotify.now += wait
        assertTrue(look().getBoolean("shown"))
    }

    @Test
    fun `the diagnostics say how much Spotify was asked`() {
        repeat(3) { look() }
        refuseFor(120)
        val said = diagnostics()
        assertTrue(said, said.contains("Spotify: requests within the hour: 4, at most 4 in a minute"))
        assertTrue(said, said.contains("Spotify: looks by itself within the hour: 4"))
        assertTrue(said, said.contains("asked too often: no more requests for 120 s"))
    }
}
