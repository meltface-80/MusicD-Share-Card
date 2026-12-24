package com.musicd.sharecard

import com.musicd.sharecard.discover.StylePlaylists
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** What people keep in playlists named after a style. The rows have the fields Deezer's do. */
class StylePlaylistsTest {

    private val asked = java.util.Collections.synchronizedList(ArrayList<String>())
    private val lists = mapOf(
        1 to listOf(track("Slowdive", "Souvlaki", "Alison"), track("Wisp", "If Not Winter", "Sword")),
        2 to listOf(
            track("Slowdive", "Souvlaki (Remastered)", "Machine Gun"), track("Slowdive", "Souvlaki", "Alison"),
            track("chokecherry", "Goldmine", "Goldmine"), track("Lush", "Spooky", "Nothing Natural")
        ),
        3 to listOf(track("Slowdive", "Souvlaki", "Alison"), track("Lush", "Spooky", "For Love")),
        9 to listOf(track("Metallica", "Load", "Until It Sleeps"))
    )
    private var found = listOf(list(1, "Shoegaze"), list(2, "best of SHOEGAZE"), list(3, "Shoegaze & Dream Pop"))

    private fun list(id: Int, title: String, tracks: Int = 100) =
        """{"id": $id, "title": "$title", "nb_tracks": $tracks}"""

    private fun track(act: String, album: String, title: String) =
        """{"title": "$title", "artist": {"name": "$act"},
            "album": {"title": "$album", "cover_big": "https://cdn/$act.jpg"}}"""

    private val playlists = StylePlaylists({ url ->
        asked += url
        val id = Regex("playlist/(\\d+)/tracks").find(url)?.groupValues?.get(1)?.toInt()
        """{"data": [${(if (id == null) found else lists.getValue(id)).joinToString()}]}"""
    }) {}

    @Test
    fun `a record in more of them comes first, counted once for each`() {
        val filed = playlists.of("Shoegaze")
        assertEquals(listOf("Souvlaki" to 3, "Spooky" to 2), filed.take(2).map { it.album to it.lists })
        assertEquals("https://cdn/Slowdive.jpg", filed.first().art)
    }

    @Test
    fun `a record known only by its title track may be a single, and is marked as one`() {
        assertEquals(listOf("Goldmine"), playlists.of("Shoegaze").filter { it.isSong }.map { it.album })
    }

    @Test
    fun `a playlist of something else, or too short or too long to mean anything, is not read`() {
        found = listOf(
            list(9, "Metal"), list(9, "Shoegazers"), list(9, "Shoegaze", 3), list(9, "Shoegaze", 4000),
            list(1, "Shoegaze")
        )
        assertEquals(setOf("Slowdive", "Wisp"), playlists.of("Shoegaze").map { it.artist }.toSet())
        assertEquals(2, asked.size)
    }

    private fun actsIn(decade: Int) = playlists.of("Shoegaze", decade).map { it.artist }.toSet()

    @Test
    fun `a decade is looked for by name, however people write it`() {
        found = listOf(
            list(9, "Shoegaze"), list(9, "90s Rock"), list(1, "Shoegaze 90s"), list(2, "1990s shoegaze"),
            list(3, "Shoegaze of the 90's")
        )
        assertEquals(setOf("Slowdive", "Wisp", "chokecherry", "Lush"), actsIn(1990))
        assertTrue(asked.first(), Regex("q=Shoegaze(\\+|%20)90s$").containsMatchIn(asked.first()))
        found = listOf(list(1, "Shoegaze 00s"), list(9, "Shoegaze 90s"))
        assertEquals(setOf("Slowdive", "Wisp"), actsIn(2000))
        assertTrue(asked[4], "2000s" in asked[4])
    }

    @Test
    fun `where no playlist is named after the decade, those of the style will do`() {
        found = listOf(list(1, "Shoegaze"))
        assertEquals(setOf("Slowdive", "Wisp"), actsIn(1970))
    }

    @Test
    fun `a style is read once a day, and again when nothing came of it`() {
        playlists.of("Shoegaze")
        val once = asked.size
        playlists.of("Shoegaze")
        assertEquals(once, asked.size)

        val answers = ArrayDeque(listOf(null, """{"error": {"message": "Quota limit exceeded"}}""", """{"data": []}"""))
        val busy = StylePlaylists({ answers.removeFirst() }) {}
        repeat(3) { assertTrue(busy.of("Shoegaze").isEmpty()) }
        assertTrue("asked each time", answers.isEmpty())
    }
}
