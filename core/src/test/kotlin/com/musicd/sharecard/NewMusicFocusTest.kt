package com.musicd.sharecard

import com.musicd.sharecard.NewMusicFixtures.editorial
import com.musicd.sharecard.NewMusicFixtures.fresh
import com.musicd.sharecard.NewMusicFixtures.newMusic
import com.musicd.sharecard.discover.PlayHistory
import com.musicd.sharecard.genre.Focus
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Discover screen when it is narrowed to some genres. */
class NewMusicFocusTest {

    private val history = PlayHistory.inMemory().also { it.remember("Slint", "Spiderland") }
    private val answers = mapOf("listenbrainz" to fresh, "editorial/0/releases" to editorial)
    private val asked = ArrayList<String>()

    private fun row(title: String, act: String, tag: String) =
        """{"title":"$title","primary-type":"Album","first-release-date":"2026-09-01",
            "artist-credit":[{"name":"$act"}],"tags":[{"count":1,"name":"$tag"}]}"""

    private val tagged = listOf(
        row("Spiderland II", "Slint", "post-rock"),
        row("Out Now", "Somebody Else", "hard bop")
    )
    private val bebop = row("Late Set", "The Quartet", "bebop")

    /** Answers for the records on the screen, and for what is new in a genre. */
    private fun musicBrainz(path: String): JSONObject {
        asked += path
        val rows = if ("firstreleasedate" in path) listOf(bebop) else tagged
        return JSONObject("""{"release-groups":[${rows.joinToString()}]}""")
    }

    private val engine = newMusic(history, answers, musicBrainz = ::musicBrainz)

    @Test
    fun `without a focus no genre is looked up`() {
        assertEquals(listOf("Spiderland II", "Out Now", "Small Cover Only"), engine.screen().picks.map { it.album })
        assertTrue(asked.isEmpty())
    }

    @Test
    fun `a genre asked for keeps what is of it and searches for more`() {
        val picks = engine.screen(Focus.parse("jazz", null)).picks
        assertEquals(listOf("Late Set", "Out Now"), picks.map { it.album })
        assertEquals("New in Bebop", picks.first().why)
    }

    @Test
    fun `an act that has been played still leads, when it is of the genre`() {
        val picks = engine.screen(Focus.parse("jazz,alt", null)).picks
        assertEquals(listOf("Spiderland II", "Late Set", "Out Now"), picks.map { it.album })
        assertTrue(picks.first().heard)
    }

    @Test
    fun `a genre left out goes, and what nobody has tagged stays`() {
        val picks = engine.screen(Focus.parse(null, "alt")).picks
        assertEquals(listOf("Out Now", "Small Cover Only"), picks.map { it.album })
        assertTrue("there is nothing to search for", asked.none { "firstreleasedate" in it })
    }

    @Test
    fun `each focus is remembered beside the others`() {
        engine.screen(Focus.parse("jazz", null))
        assertEquals("not the jazz ones again", 3, engine.screen().picks.size)
        val before = asked.size
        assertEquals("Late Set", engine.screen(Focus.parse("jazz", null)).picks.first().album)
        assertEquals(before, asked.size)
    }

    @Test
    fun `a screen MusicBrainz did not answer for is asked for again`() {
        var up = false
        val engine = newMusic(history, answers, musicBrainz = { path ->
            if (up) musicBrainz(path) else throw java.io.IOException("HTTP 503")
        })
        val screen = engine.screen(Focus.parse("jazz", null))
        assertTrue(screen.picks.isEmpty())
        assertFalse("nothing found and nothing asked are not the same", screen.whole)
        up = true
        assertTrue(engine.screen(Focus.parse("jazz", null)).whole)
        assertEquals(2, engine.screen(Focus.parse("jazz", null)).picks.size)
    }

    @Test
    fun `looking further back does not give an act a second sleeve`() {
        val searches = ArrayDeque(listOf(bebop, row("Early Set", "The Quartet", "bebop")))
        val engine = newMusic(PlayHistory.inMemory(), emptyMap(), musicBrainz = {
            JSONObject("""{"release-groups":[${searches.removeFirst()}]}""")
        })
        assertEquals(listOf("Late Set"), engine.screen(Focus.parse("jazz", null)).picks.map { it.album })
        assertTrue("both were asked for", searches.isEmpty())
    }
}
