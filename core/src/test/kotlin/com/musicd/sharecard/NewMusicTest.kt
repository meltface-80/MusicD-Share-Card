package com.musicd.sharecard

import com.musicd.sharecard.NewMusicFixtures.editorial
import com.musicd.sharecard.NewMusicFixtures.fresh
import com.musicd.sharecard.NewMusicFixtures.mixedWindow
import com.musicd.sharecard.NewMusicFixtures.newMusic
import com.musicd.sharecard.NewMusicFixtures.press
import com.musicd.sharecard.discover.PlayHistory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Discover screen as a whole: what fills it, in which order, and what is kept. */
class NewMusicTest {

    private val reviewFeed = """
        <rss><channel>
          <item>
            <title><![CDATA[Low: Things We Lost in the Fire]]></title>
            <link>https://pitchfork.com/reviews/albums/low-things-we-lost/</link>
            <description><![CDATA[Three paragraphs of somebody's writing.]]></description>
            <media:content url="https://media.pitchfork.com/photos/cover.jpg" />
          </item>
        </channel></rss>
    """.trimIndent()

    private val pitchfork = mapOf("pitchfork.com" to reviewFeed)

    private val lowSearch = """
        {"data":[{"title":"Things We Lost in the Fire","artist":{"name":"Low"},
                  "cover_big":"https://cdn.deezer.com/low_big.jpg"}]}
    """.trimIndent()

    private fun historyOf(artist: String, album: String): PlayHistory =
        PlayHistory.inMemory().also { it.remember(artist, album) }

    // ------------------------------------------------------------- the order

    @Test
    fun `what you have heard comes first and the editorial list fills the rest`() {
        val picks = newMusic(
            historyOf("Slint", "Spiderland"),
            mapOf("listenbrainz" to fresh, "editorial/0/releases" to editorial)
        ).screen().picks
        assertEquals(
            listOf("Spiderland II", "Out Now", "Small Cover Only"),
            picks.map { it.album }
        )
        assertTrue("a record by an act this house plays must never be pushed out",
            picks.first().heard)
    }

    @Test
    fun `an old record sold again goes by its own name, and not by the day of the reissue`() {
        val again = fresh.replace("Spiderland II", "Spiderland (35th Anniversary Edition)")
        val pick = newMusic(historyOf("Slint", "Tweez"), mapOf("listenbrainz" to again)).screen().picks.first()
        assertEquals("Spiderland" to "", pick.album to pick.released)
        val new = newMusic(historyOf("Slint", "Tweez"), mapOf("listenbrainz" to fresh)).screen().picks.first()
        assertEquals("Spiderland II" to "2026-09-11", new.album to new.released)
    }

    @Test
    fun `a first run is the editorial list and does not pretend otherwise`() {
        val picks = newMusic(
            PlayHistory.inMemory(),
            mapOf("listenbrainz" to fresh, "editorial/0/releases" to editorial)
        ).screen().picks
        assertTrue(
            "with an empty history the honest answer is \"I do not know you yet\"",
            picks.all { !it.heard }
        )
        assertEquals(listOf("Out Now", "Small Cover Only"), picks.map { it.album })
    }

    @Test
    fun `neither source answering is an empty screen, not a failure`() {
        val engine = newMusic(PlayHistory.inMemory(), emptyMap())
        assertTrue(engine.screen().picks.isEmpty())
        assertTrue(
            "an empty screen says nothing about why, so the diagnostics must",
            engine.attempts().isNotEmpty()
        )
    }

    @Test
    fun `the refusals reach the diagnostics`() {
        val engine = newMusic(
            historyOf("Slint", "Spiderland"), mapOf("listenbrainz" to mixedWindow)
        )
        engine.screen().picks
        assertTrue(
            "an album-only screen that came out thin must say why",
            engine.attempts().any { it.contains("albums only") && it.contains("Single") }
        )
    }

    // ------------------------------------------------------------- the press

    @Test
    fun `the press sits between what you have heard and everybody's new releases`() {
        val picks = newMusic(
            historyOf("Slint", "Spiderland"),
            mapOf("listenbrainz" to fresh, "editorial/0/releases" to editorial),
            press(pitchfork)
        ).screen().picks
        assertEquals(
            listOf("Spiderland II", "Things We Lost in the Fire", "Out Now", "Small Cover Only"),
            picks.map { it.album }
        )
    }

    @Test
    fun `a reviewed record carries the link and the publisher's name, and nothing else`() {
        val pick = newMusic(PlayHistory.inMemory(), emptyMap(), press(pitchfork)).screen().picks.first()
        assertEquals("https://pitchfork.com/reviews/albums/low-things-we-lost/", pick.readAt)
        assertEquals("Pitchfork", pick.readAtName)
        assertEquals("Reviewed by Pitchfork", pick.why)
        assertTrue(
            "a record the press picked is not one this house has played, and " +
                "saying otherwise would be the lie the whole screen rests on",
            !pick.heard
        )
        assertTrue(
            "not one word of the article may reach a field",
            listOf(pick.why, pick.album, pick.artist).none { it.contains("paragraphs") }
        )
    }

    @Test
    fun `no press configured is simply the ladder without that rung`() {
        val picks = newMusic(
            PlayHistory.inMemory(),
            mapOf("editorial/0/releases" to editorial),
            press = null
        ).screen().picks
        assertEquals(listOf("Out Now", "Small Cover Only"), picks.map { it.album })
    }

    // ----------------------------------------------------------- the sleeves

    @Test
    fun `the sleeve comes from the RECORD, not from the article beside it`() {
        val picks = newMusic(
            PlayHistory.inMemory(), mapOf("search/album" to lowSearch), press(pitchfork)
        ).screen().picks
        assertEquals(
            "https://cdn.deezer.com/low_big.jpg", picks.first().art
        )
    }

    @Test
    fun `the feed's own picture is kept only where the record has no sleeve`() {
        val picks = newMusic(PlayHistory.inMemory(), emptyMap(), press(pitchfork)).screen().picks
        assertEquals(
            "a record Deezer does not carry keeps whatever the feed sent",
            "https://media.pitchfork.com/photos/cover.jpg", picks.first().art
        )
    }

    // ----------------------------------------------------- what is remembered

    @Test
    fun `the whole screen is remembered, so a tab switch asks nobody anything`() {
        val asked = ArrayList<String>()
        val engine = newMusic(
            PlayHistory.inMemory(), mapOf("editorial/0/releases" to editorial), asked = asked
        )
        engine.screen().picks
        val first = asked.size
        assertTrue("the first look has to actually ask", first > 0)
        engine.screen().picks
        engine.screen().picks
        assertEquals("and no look after it may ask again", first, asked.size)
    }

    @Test
    fun `Refresh forces, which is the bargain every source here makes`() {
        val asked = ArrayList<String>()
        val engine = newMusic(
            PlayHistory.inMemory(), mapOf("editorial/0/releases" to editorial), asked = asked
        )
        engine.screen().picks
        val first = asked.size
        engine.forget()
        engine.screen().picks
        assertTrue("forget() must send it back to the network", asked.size > first)
    }

    @Test
    fun `playing something new reshapes the screen at once, not at the end of a TTL`() {
        val history = PlayHistory.inMemory()
        val asked = ArrayList<String>()
        val engine = newMusic(
            history,
            mapOf("listenbrainz" to fresh, "editorial/0/releases" to editorial),
            asked = asked
        )
        engine.screen().picks
        val first = asked.size
        history.remember("Slint", "Spiderland")
        val after = engine.screen().picks
        assertTrue("a record played since the last look must rebuild it", asked.size > first)
        assertEquals("Spiderland II", after.first().album)
    }

    @Test
    fun `a sleeve is looked up once per record and then remembered`() {
        val asked = ArrayList<String>()
        val engine = newMusic(
            PlayHistory.inMemory(),
            mapOf("editorial/0/releases" to editorial, "search/album" to lowSearch),
            asked = asked
        )
        engine.screen().picks
        engine.forget()
        val before = asked.count { it.contains("search/album") }
        engine.screen().picks
        assertEquals(
            "forget() throws away the SCREEN; a record's cover does not change, " +
                "so the sleeve shelf must survive it",
            before, asked.count { it.contains("search/album") }
        )
    }
}
