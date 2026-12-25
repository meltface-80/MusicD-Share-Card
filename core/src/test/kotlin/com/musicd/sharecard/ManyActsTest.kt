package com.musicd.sharecard

import com.musicd.sharecard.PlayingOnR7.Companion.R7
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A record that many acts are on. Spotify files it under "Various Artists", and this phone and the
 * rooms tell who sings the song.
 */
class ManyActsTest {

    private val r7 = PlayingOnR7()
    private val spotify = r7.spotify

    init {
        spotify.albums["xmas"] = Triple(XMAS, VARIOUS, 3)
        spotify.singers += mapOf("xmas-1" to JOSE, "xmas-2" to "Mariah Carey", "xmas-3" to "Wham!")
        play(1)
    }

    @After
    fun stop() = spotify.stop()

    private fun play(number: Int) {
        spotify.plays("xmas", number)
        spotify.on(R7)
    }

    private fun look(artist: String, service: String = "spotify", vararg more: Pair<String, String>): JSONObject =
        r7.buttons(XMAS, service, more = mapOf("artist" to artist) + more)

    private fun next(artist: String): JSONObject =
        r7.send("player", "do" to "next", "album" to XMAS, "artist" to artist).json

    @Test
    fun `it has its buttons under the name of who sings the song, and under its own`() {
        assertTrue("as this phone tells it", look(JOSE).getBoolean("shown"))
        assertTrue("as a room without a service tells it", look(JOSE, service = "").getBoolean("shown"))
        assertTrue("as Spotify's own room tells it", look(VARIOUS).getBoolean("shown"))
        assertFalse("another record of that name", look("Bing Crosby", service = "qobuz").getBoolean("shown"))
        spotify.albums["xmas"] = Triple(XMAS, "Bing Crosby", 3)
        spotify.singers["xmas-1"] = "Bing Crosby"
        play(1)
        assertFalse("nor one by a single act", look(JOSE).getBoolean("shown"))
    }

    @Test
    fun `a skip names who sings the next song, where the card named who sang the last one`() {
        val card = next(JOSE).getJSONObject("card")
        assertEquals("Mariah Carey", card.getString("artist"))
        assertEquals(XMAS, card.getString("album"))
        assertTrue("Spotify's room goes on with the same card", next(VARIOUS).isNull("card"))
    }

    @Test
    fun `a guest gives no other record its name, and one played as Spotify files it keeps that`() {
        play(3)
        spotify.after = "goo"
        assertEquals("Sonic Youth", next("Wham!").getJSONObject("card").getString("artist"))
        val started = r7.send("play", "album" to XMAS, "artist" to VARIOUS, "uri" to "spotify:album:xmas").json
        assertEquals(VARIOUS, started.getJSONObject("card").getString("artist"))
    }

    @Test
    fun `the next song that comes by itself is named the same way`() {
        play(2)
        val itself = look(JOSE, more = arrayOf("itself" to "1"))
        assertEquals("Mariah Carey", itself.getJSONObject("card").getString("artist"))
    }

    @Test
    fun `while Spotify still has the last song the buttons stay, and the words are the phone's`() {
        val behind = look("Mariah Carey", more = arrayOf("heard" to "xmas 2", "playing" to "1"))
        assertFalse(behind.toString(), behind.getBoolean("looked"))
        assertTrue("and it is looked again", behind.getLong("nextMs") > 0)
        assertTrue("without a word of the song they are shown", look("Mariah Carey").getBoolean("shown"))
        val told = look("Mariah Carey feat. Nobody Known", more = arrayOf("heard" to "xmas 1"))
        assertTrue("the song agrees, whoever is said to sing it", told.getBoolean("shown"))
    }

    private companion object {
        const val XMAS = "Christmas Hits"
        const val VARIOUS = "Various Artists"
        const val JOSE = "José Feliciano"
    }
}
