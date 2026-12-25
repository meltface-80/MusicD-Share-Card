package com.musicd.sharecard

import com.musicd.sharecard.http.Response
import com.musicd.sharecard.spotify.LinedUp
import com.musicd.sharecard.spotify.Record
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The songs that are to come, another order for them, and what Spotify plays then. */
class UpNextTest {

    private val r7 = PlayingOnR7()
    private val spotify = r7.spotify

    @After
    fun stop() = spotify.stop()

    private fun songs(of: String, numbers: IntRange) = numbers.map { "$of-$it" }

    private fun playlist(vararg songs: String, id: String = "p"): PlayingList {
        spotify.lists[id] = songs.toList()
        return PlayingList(r7, songs.toList(), "spotify:playlist:$id")
    }

    private fun long() = playlist(*songs("mix", 1..60).toTypedArray())

    private fun read(): JSONObject = r7.api.get("/api/spotify/queue", from = ON_DEVICE).json

    private fun JSONObject.songs() = getJSONArray("next").let { all -> List(all.length()) { all.getJSONObject(it) } }
    private fun JSONObject.uris() = songs().map { it.getString("uri") }
    private fun JSONObject.ids() = uris().map { it.substringAfterLast(':') }

    /** Those that can be changed. */
    private fun JSONObject.free() =
        songs().filter { it.getBoolean("can") }.map { it.getString("title").replace(' ', '-') }

    private fun send(path: String, body: JSONObject): Response =
        r7.api.post("/api/spotify/$path", body.put("album", "Goo").put("artist", "Sonic Youth").toString(), ON_DEVICE)

    private fun change(seen: JSONObject, vararg order: Int): Response =
        send("queue", JSONObject().put("was", JSONArray(seen.uris())).put("order", JSONArray(order.toList())))

    private fun goTo(seen: JSONObject, at: Int): Response =
        send("go-to", JSONObject().put("was", JSONArray(seen.uris())).put("at", at))

    /** Nothing was done, and the answer is how it is now. */
    private fun JSONObject.isLate() = getString("note").contains("moved on") && uris() == read().uris()

    private fun orders() = r7.commands().filter { "/queue" !in it }.map { it.substringAfter("/me/player/") }

    @Test
    fun `a song is taken out and another moved, from the same second and with nothing lost`() {
        val list = long()
        val seen = read()
        assertEquals(songs("mix", 2..21), seen.free())
        assertEquals("", seen.getString("note"))
        val answer = change(seen, *(listOf(3, 0, 1) + (4..19)).toIntArray())
        assertEquals(200, answer.status)
        val wanted = listOf("mix-5", "mix-2", "mix-3") + songs("mix", 6..60)
        assertEquals(wanted, list.comes())
        assertEquals("spotify:track:mix-1", spotify.started!!.getJSONArray("uris").getString(0))
        assertTrue(spotify.started!!.getLong("position_ms") in 60_000L..70_000L)
        assertEquals("the answer waits for nobody", wanted.take(19), answer.json.ids())
        assertEquals(wanted.take(19), answer.json.free())
        assertEquals(listOf("play"), orders())
    }

    @Test
    fun `what was changed can be changed again, and gone through`() {
        val list = playlist(*songs("mix", 1..5).toTypedArray())
        change(read(), 3, 2, 1, 0)
        change(read(), 0, 1, 3)
        assertEquals(listOf("mix-5", "mix-4", "mix-2"), list.comes())
        assertEquals("", read().getString("note"))
        assertEquals(200, goTo(read(), 1).status)
        assertEquals(listOf("mix-2"), list.comes())
        assertEquals(listOf("mix-2"), read().free())
        change(read())
        assertEquals(emptyList<String>(), list.comes())
    }

    @Test
    fun `an album, the songs with a heart and one's own playlist are read once`() {
        PlayingList(r7, songs("goo", 1..5), "spotify:album:goo")
        assertEquals(songs("goo", 2..5), read().free())
        spotify.lists[FakeSpotify.LIKED] = songs("mix", 1..4)
        PlayingList(r7, songs("mix", 1..4), "spotify:user:me:collection")
        assertEquals(songs("mix", 2..4), read().free())
        long()
        spotify.asked.clear()
        read()
        read()
        assertEquals(1, spotify.asked.count { "playlists" in it })
    }

    @Test
    fun `songs that Spotify has in its own queue stay there, and are not played twice`() {
        val list = long()
        list.byHand += listOf("own-1", "mix-4")
        list.show()
        val seen = read()
        assertEquals("the second is one of the list as well", songs("mix", 2..19), seen.free())
        assertEquals(listOf("own-1", "mix-4"), seen.ids().take(2))
        assertTrue("they cannot be moved", change(seen, 1, 0).json.isLate())
        val told = change(seen, *(3..19).toList().toIntArray()).json
        assertEquals(listOf("own-1", "mix-4") + songs("mix", 3..19), told.ids())
        assertEquals("and they still cannot", songs("mix", 3..19), told.free())
        assertEquals(listOf("own-1", "mix-4") + songs("mix", 3..60), list.comes())
        val now = read()
        goTo(now, 1)
        assertEquals("those before it were gone through", songs("mix", 3..60), list.comes())
    }

    @Test
    fun `songs it leaves out are no reason to refuse, and what it goes on with is not the list's`() {
        val list = playlist("mix-1", "mix-2", "", "mix-3", "mix-4", "mix-5")
        list.unplayable = setOf("", "mix-3")
        list.goesOnWith = songs("own", 1..3)
        list.show()
        val seen = read()
        assertEquals(listOf("mix-2", "mix-4", "mix-5"), seen.free())
        assertEquals(6, seen.uris().size)
        assertEquals(200, goTo(seen, 1).status)
        assertEquals("a place counts those too", 4, spotify.started!!.getJSONObject("offset").getInt("position"))
        list.goTo(5)
        val last = read()
        assertEquals(emptyList<String>(), last.free())
        assertEquals("", last.getString("note"))
    }

    @Test
    fun `a song that is swapped for another here is still the list's`() {
        playlist("mix-1", "mix-2", "mix-3")
        val swapped = spotify.coming("own", 9).put("linked_from", JSONObject().put("uri", "spotify:track:mix-2"))
        spotify.next = listOf(swapped, spotify.next[1])
        assertEquals(listOf("own-9", "mix-3"), read().free())
    }

    @Test
    fun `where Spotify goes by another order, nothing can be changed`() {
        val list = long()
        spotify.next = songs("mix", 40..59).map { spotify.coming("mix", it.substringAfter('-').toInt()) }
        val seen = read()
        assertEquals(emptyList<String>(), seen.free())
        assertTrue(seen.getString("note").contains("an order of its own"))
        list.set("shuffle_state", true)
        spotify.next = emptyList()
        assertEquals("of nothing there is nothing to say", "", read().getString("note"))
    }

    @Test
    fun `a list that repeats goes round`() {
        val list = playlist(*songs("mix", 1..30).toTypedArray())
        list.goTo(24)
        list.set("repeat_state", "context")
        assertEquals(songs("mix", 26..30) + songs("mix", 1..15), read().free())
        change(read(), *(1..19).toList().toIntArray())
        assertEquals(songs("mix", 27..30) + songs("mix", 1..24) + "mix-25", list.comes())
        val short = playlist(*songs("mix", 1..4).toTypedArray(), id = "q")
        short.set("repeat_state", "context")
        assertEquals("the song that is on is where it starts over", songs("mix", 2..4), read().free())
    }

    @Test
    fun `where the list is not known, only what is told is left, and that is said before`() {
        val list = PlayingList(r7, songs("mix", 1..60), "spotify:playlist:37i9")
        val seen = read()
        assertTrue(seen.getString("note").contains("the music ends with the last one"))
        change(seen, *(1..19).toList().toIntArray())
        assertEquals(songs("mix", 3..21), list.comes())
        assertEquals("then it is known", "", read().getString("note"))
    }

    @Test
    fun `shuffled, the songs stay in the order they were told in`() {
        val list = long()
        list.set("shuffle_state", true)
        val seen = read()
        assertTrue(seen.getString("note").contains("Shuffle is on"))
        goTo(seen, 2)
        assertEquals(listOf("next", "next", "next"), orders())
        change(read(), *(1..19).toList().toIntArray())
        assertEquals(listOf("shuffle?state=false", "play"), orders().drop(3))
        assertFalse(spotify.player!!.getBoolean("shuffle_state"))
        assertEquals(songs("mix", 6..24), list.comes())
    }

    @Test
    fun `songs that were played while somebody was choosing are let go of`() {
        val list = long()
        val seen = read()
        list.next()
        list.next()
        assertEquals(200, change(seen, *(listOf(4, 0, 1, 2) + (5..19)).toIntArray()).status)
        assertEquals("the fifth is gone", listOf("mix-6", "mix-4") + songs("mix", 7..60), list.comes())
        assertEquals(200, goTo(read(), 2).status)
        assertEquals(songs("mix", 8..60), list.comes())
        assertEquals("it has been played", 400, send("go-to",
            JSONObject().put("was", JSONArray(seen.uris())).put("at", 0)).status)
    }

    @Test
    fun `nothing is started when it is something else by now, or paused, or when nothing changes`() {
        val list = long()
        val seen = read()
        assertEquals(200, change(seen, *(0..19).toList().toIntArray()).status)
        assertEquals("it is as it was", emptyList<String>(), orders())
        assertTrue(change(seen, 0, 0).json.isLate())
        assertTrue(change(seen, 25).json.isLate())
        assertEquals(400, send("queue", JSONObject()).status)
        list.set("is_playing", false)
        assertTrue(change(seen, 1).json.getString("error").contains("paused"))
        list.goTo(40)
        assertTrue(change(seen, 1).json.isLate())
        assertTrue(goTo(seen, 1).json.getString("error").contains("moved on"))
        spotify.player = null
        spotify.next = emptyList()
        assertTrue(change(seen, 1).json.isLate())
        assertEquals(emptyList<String>(), orders())
    }

    @Test
    fun `another song that starts between two questions is not mixed up with the last one`() {
        val list = long()
        var asked = 0
        spotify.instead = { line -> null.also { if (line.endsWith("/queue") && ++asked == 1) list.next() } }
        assertEquals(songs("mix", 3..22), read().free())
        val seen = read()
        asked = 0
        assertFalse("the first is on by now", change(seen, *(2..19).toList().toIntArray()).json.isLate())
        assertEquals(songs("mix", 5..60), list.comes())
        r7.spotify.asked.clear()
        asked = 0
        spotify.instead = { line -> null.also { if (line == "GET /v1/me/player" && ++asked == 2) list.next() } }
        assertTrue(change(seen, 1).json.isLate())
        assertEquals(emptyList<String>(), orders())
    }

    @Test
    fun `at its very end the next song is started, and a last one goes on alone`() {
        val list = long()
        list.atMs = FakeSpotify.LENGTH_MS - 500
        change(read(), *(1..19).toList().toIntArray())
        assertEquals("spotify:track:mix-3", spotify.started!!.getJSONArray("uris").getString(0))
        assertEquals(0L, spotify.started!!.getLong("position_ms"))
        val short = playlist("mix-1", "mix-2", id = "q")
        short.atMs = FakeSpotify.LENGTH_MS - 500
        change(read())
        assertEquals(1, spotify.started!!.getJSONArray("uris").length())
    }

    @Test
    fun `going to a song answers as the buttons do, and starts a playlist at its place`() {
        val list = long()
        val on = goTo(read(), 9).json
        assertEquals("mix 11", on.getString("track"))
        assertTrue(on.getBoolean("changed"))
        assertEquals(listOf("play"), orders())
        assertEquals("spotify:playlist:p", spotify.started!!.getString("context_uri"))
        assertEquals(songs("mix", 12..60), list.comes())
        spotify.lists[FakeSpotify.LIKED] = songs("mix", 1..9)
        val liked = PlayingList(r7, songs("mix", 1..9), "spotify:user:me:collection")
        goTo(read(), 1)
        assertEquals("Spotify starts those at no place", listOf("next", "next"), orders().drop(1))
        assertEquals(songs("mix", 4..9), liked.comes())
    }

    @Test
    fun `with nothing left before it, what waits for the last song comes at once`() {
        val list = playlist("mix-1", "mix-2", "mix-3")
        val waits = Record("Dirty", "Sonic Youth", FakeSpotify.uris("dirty", 1..2), System.currentTimeMillis())
        r7.store.change { it.copy(waiting = listOf(waits)) }
        val one = change(read(), 1).json
        assertEquals("it still waits", 1, one.getJSONArray("waiting").length())
        val none = change(read()).json
        assertEquals(listOf("dirty-1", "dirty-2"), list.comes())
        assertEquals(0, none.getJSONArray("waiting").length())
        assertTrue(none.getString("note").contains("comes next"))
    }

    @Test
    fun `what this app put into Spotify's queue is not the list's`() {
        PlayingList(r7, listOf("mix-1", "mix-2"), null)
        val lined = listOf("mix-1", "mix-2").map { "spotify:track:$it" }
        r7.store.change { it.copy(linedUp = LinedUp(lined, queued = true, System.currentTimeMillis())) }
        assertEquals(emptyList<String>(), read().free())
        assertTrue(read().getString("note").contains("cannot be changed here"))
    }

    @Test
    fun `a list that was given is known for as long as it takes to play`() {
        fun note(songs: Int): String {
            PlayingList(r7, songs("mix", 1..songs), null)
            val lined = songs("mix", 1..songs).map { "spotify:track:$it" }
            val yesterday = System.currentTimeMillis() - 7 * 60 * 60 * 1000L
            r7.store.change { it.copy(linedUp = LinedUp(lined, at = yesterday)) }
            return read().getString("note")
        }
        assertTrue(note(20).contains("tells only these"))
        assertEquals("", note(100))
    }

    @Test
    fun `it is for whoever holds the phone`() {
        long()
        val body = JSONObject().put("was", JSONArray()).put("order", JSONArray()).toString()
        assertEquals(401, r7.api.post("/api/spotify/queue", body, ON_LAN).status)
        assertEquals(401, r7.api.post("/api/spotify/go-to", body, ON_LAN).status)
        assertEquals(405, r7.api.get("/api/spotify/go-to", from = ON_DEVICE).status)
    }
}
