package com.musicd.sharecard

import com.musicd.sharecard.FakeSpotify.Companion.uris
import com.musicd.sharecard.spotify.AddWhen
import com.musicd.sharecard.spotify.SpotifyAlbums
import com.musicd.sharecard.spotify.SpotifyLineUp
import com.musicd.sharecard.spotify.SpotifyApi
import com.musicd.sharecard.spotify.SpotifyQueue
import com.musicd.sharecard.spotify.SpotifyQueue.Reached
import com.musicd.sharecard.spotify.SpotifySignIn
import com.musicd.sharecard.spotify.SpotifyStore
import com.musicd.sharecard.spotify.Waiting
import okhttp3.OkHttpClient
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A record goes after the album that is playing: at once, or when its last song starts. */
class SpotifyQueueTest {

    private val spotify = FakeSpotify().apply {
        albums["goo"] = Triple("Goo", "Sonic Youth", 5)
        albums["dirty"] = Triple("Dirty", "Sonic Youth", 3)
        albums["loveless"] = Triple("Loveless", "My Bloody Valentine", 2)
        plays("goo", 2)
    }
    private var now = 1_000_000_000L
    private var hears = true

    @After
    fun stop() = spotify.stop()

    private fun queue(store: SpotifyStore): SpotifyQueue {
        val http = OkHttpClient()
        val api = SpotifyApi(http, SpotifySignIn(http, store, { "" }, spotify.accounts), spotify.api) {}
        val lineUp = SpotifyLineUp(api, store) { now }
        return SpotifyQueue(api, SpotifyAlbums(api), store, Waiting(store) { now }, lineUp, { hears }) { now }
    }

    private val store = FakeSpotify.signedIn()
    private val atOnce = queue(store)
    private val lastStore = FakeSpotify.signedIn(AddWhen.LAST_SONG)
    private val atLast = queue(lastStore)

    private fun startedWith(): List<String> =
        spotify.started!!.getJSONArray("uris").let { list -> List(list.length()) { list.getString(it) } }

    private fun SpotifyQueue.addDirty() = add("Dirty", "Sonic Youth")
    private fun SpotifyQueue.addLoveless() = add("Loveless", "My Bloody Valentine")

    private fun assertRefused(result: SpotifyQueue.Outcome, about: String) {
        assertFalse(result.queued)
        assertTrue(result.detail, result.detail.contains(about))
        assertNull("nothing may be started", spotify.started)
        assertTrue("nothing may be queued", spotify.queued.isEmpty())
    }

    // ------------------------------------------------------- straight away

    @Test
    fun `the same second goes on, with the rest of the album and then the record`() {
        val result = atOnce.addDirty()
        assertTrue(result.detail, result.queued)
        assertEquals("Added to the end", result.said)
        assertEquals(uris("goo", 2..5) + uris("dirty", 1..3), startedWith())
        assertEquals(60_000L, spotify.started!!.getLong("position_ms"))
        assertTrue("its queue plays in the middle of an album", spotify.queued.isEmpty())
    }

    @Test
    fun `a second record goes behind the first`() {
        atOnce.addDirty()
        spotify.plays("goo", 3, from = null)
        atOnce.addLoveless()
        assertEquals(uris("goo", 3..5) + uris("dirty", 1..3) + uris("loveless", 1..2), startedWith())
    }

    @Test
    fun `a record already behind the album is not added again`() {
        atOnce.addDirty()
        spotify.started = null
        spotify.plays("goo", 3, from = null)
        assertEquals("Already lined up", atOnce.addDirty().said)
        assertNull(spotify.started)
    }

    @Test
    fun `at the very end of a song the next one is started, and not the end again`() {
        spotify.plays("goo", 2, atMs = FakeSpotify.LENGTH_MS - 500)
        atOnce.addDirty()
        assertEquals(uris("goo", 3..5) + uris("dirty", 1..3), startedWith())
        assertEquals(0L, spotify.started!!.getLong("position_ms"))
    }

    /** What waited before the choice was changed comes first, because it was asked for first. */
    @Test
    fun `what was waiting is taken along`() {
        atLast.addDirty()
        lastStore.change { it.copy(addWhen = AddWhen.NOW) }
        atLast.addLoveless()
        assertEquals(uris("goo", 2..5) + uris("dirty", 1..3) + uris("loveless", 1..2), startedWith())
        assertTrue(lastStore.read().waiting.isEmpty())
    }

    // -------------------------------------------------- on the last song

    @Test
    fun `on the last song it is queued whichever way was chosen, and nothing stops`() {
        spotify.plays("goo", 5)
        for (queue in listOf(atOnce, atLast)) {
            assertEquals("Added to the end", queue.addDirty().said)
            assertNull(spotify.started)
        }
        assertEquals(listOf(1, 2, 3, 1, 2, 3).map { "dirty-$it" }, spotify.queued)
    }

    @Test
    fun `a second record on the same last song goes behind the first, and both are remembered`() {
        spotify.plays("goo", 5)
        atOnce.addDirty()
        atOnce.addLoveless()
        assertEquals(listOf("dirty-1", "dirty-2", "dirty-3", "loveless-1", "loveless-2"), spotify.queued)
        assertEquals("Already lined up", atOnce.addDirty().said)
        // Spotify still calls it Goo while its queue plays.
        spotify.plays("dirty", 1, from = "spotify:album:goo")
        assertEquals("Already lined up", atOnce.addLoveless().said)
        assertNull(spotify.started)
    }

    @Test
    fun `while its queue plays, a record joins that queue`() {
        spotify.plays("goo", 5)
        atOnce.addDirty()
        spotify.plays("dirty", 1, from = "spotify:album:goo")
        atOnce.addLoveless()
        assertEquals(listOf("loveless-1", "loveless-2"), spotify.queued.takeLast(2))
        assertNull("restarting would lose what is queued", spotify.started)
    }

    @Test
    fun `an album played again later has nothing queued behind it`() {
        spotify.plays("goo", 5)
        atOnce.addDirty()
        now += FakeSpotify.LENGTH_MS + 1
        assertEquals("Added to the end", atOnce.addDirty().said)
        assertEquals(6, spotify.queued.size)
    }

    @Test
    fun `when Spotify stops taking songs, how many it took is said`() {
        spotify.plays("goo", 5)
        spotify.instead = { if (it.endsWith("dirty-3")) FakeSpotify.refuses(502) else null }
        val result = atOnce.addDirty()
        assertTrue(result.queued)
        assertEquals("Added in part", result.said)
        assertTrue(result.detail, result.detail.startsWith("Only 2 of 3 songs were added."))
    }

    // --------------------------------------------------- at the last song

    @Test
    fun `it waits for the last song, and is queued then`() {
        assertEquals("Waits for the last song", atLast.addDirty().said)
        assertEquals("and once is enough", "Waits for the last song", atLast.addDirty().said)
        atLast.addLoveless()
        assertNull(spotify.started)

        spotify.plays("goo", 4)
        assertEquals(Reached.NOT_YET, atLast.songStarted("goo 4", believe = false))
        assertTrue(spotify.queued.isEmpty())

        spotify.plays("goo", 5)
        assertEquals(Reached.ADDED, atLast.songStarted("goo 5", believe = false))
        assertEquals(listOf("dirty-1", "dirty-2", "dirty-3", "loveless-1", "loveless-2"), spotify.queued)
        assertTrue(lastStore.read().waiting.isEmpty())
    }

    /** Spotify's server may still be on the song before when the phone is already on the last. */
    @Test
    fun `an answer about another song is asked for again`() {
        atLast.addDirty()
        spotify.plays("goo", 4)
        assertEquals(Reached.ASK_AGAIN, atLast.songStarted("goo 5", believe = false))
        assertEquals("and in the end believed", Reached.NOT_YET, atLast.songStarted("goo 5", believe = true))
        spotify.player = null
        assertEquals(Reached.ASK_AGAIN, atLast.songStarted("goo 5", believe = false))
    }

    @Test
    fun `a refusal leaves the record waiting`() {
        atLast.addDirty()
        spotify.plays("goo", 5)
        spotify.instead = { if ("queue" in it) FakeSpotify.refuses(502) else null }
        assertEquals(Reached.ASK_AGAIN, atLast.songStarted("goo 5", believe = false))
        assertEquals(1, lastStore.read().waiting.size)
    }

    @Test
    fun `it does not promise to wait for what it cannot hear`() {
        hears = false
        assertRefused(atLast.addDirty(), "Straight away")
        assertTrue(lastStore.read().waiting.isEmpty())
    }

    // --------------------------------------------------- where it will not

    @Test
    fun `nothing playing, a pause and a podcast are each refused`() {
        spotify.player!!.put("is_playing", false)
        assertRefused(atOnce.addDirty(), "paused")
        spotify.player = JSONObject().put("is_playing", true).put("item", JSONObject.NULL)
        assertRefused(atOnce.addDirty(), "not playing a song")
        spotify.player = null
        assertRefused(atOnce.addDirty(), "not playing a song")
    }

    @Test
    fun `shuffled there is no last song to add it after`() {
        spotify.player!!.put("shuffle_state", true)
        assertRefused(atOnce.addDirty(), "Shuffle")
        spotify.plays("goo", 5)
        spotify.player!!.put("smart_shuffle", true)
        assertRefused(atOnce.addDirty(), "Shuffle")
    }

    /** Even of a song this app once lined up: starting that list again would stop the playlist. */
    @Test
    fun `a playlist has no album to come after`() {
        atOnce.addDirty()
        spotify.started = null
        spotify.plays("goo", 3, from = "spotify:playlist:mine")
        assertRefused(atOnce.addLoveless(), "not playing an album")
    }

    @Test
    fun `what was lined up yesterday is forgotten`() {
        atOnce.addDirty()
        spotify.started = null
        now += 7 * 60 * 60 * 1000L
        spotify.plays("goo", 3, from = null)
        assertRefused(atOnce.addLoveless(), "not playing an album")
    }

    @Test
    fun `a record Spotify does not have changes nothing`() {
        assertRefused(atOnce.add("Nowhere", "Nobody"), "does not have")
        assertFalse(spotify.asked.any { "/me/player" in it })
    }

    /** One album has different songs in different countries, under addresses of their own. */
    @Test
    fun `a song swapped for this country's is found by its place on the album`() {
        spotify.player!!.getJSONObject("item").put("uri", "spotify:track:elsewhere")
        atOnce.addDirty()
        assertEquals(listOf("spotify:track:elsewhere") + uris("goo", 3..5) + uris("dirty", 1..3), startedWith())
    }
}
