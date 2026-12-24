package com.musicd.sharecard

import com.musicd.sharecard.NewMusicFixtures.newMusic
import com.musicd.sharecard.discover.NewMusic
import com.musicd.sharecard.discover.PlayHistory
import com.musicd.sharecard.genre.Focus
import com.musicd.sharecard.meta.CacheStore
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Discover beyond what is new: more of what the card suggests, and the genres chosen, from any year. */
class NewMusicMixTest {

    private val history = PlayHistory.inMemory().also { it.remember("Slowdive", "Souvlaki") }

    /** What is known to be like Souvlaki, as it is kept on disk. */
    private fun alikeTo(vararg records: Triple<String, String, String>): CacheStore = shelfWith(
        "alike", "slowdive|souvlaki" to JSONArray(records.map { (act, album, tag) ->
            JSONObject().put("n", act).put("a", album).put("d", "1990-09-17").put("t", JSONArray(listOf(tag)))
        }).toString()
    )

    private fun fresh(vararg acts: String) = """{"payload":{"releases":[${acts.joinToString {
        """{"artist_credit_name":"$it","release_name":"New by $it","release_group_primary_type":"Album",
            "release_date":"2026-09-11"}"""
    }}]}}"""

    private fun screen(
        store: CacheStore, answers: Map<String, String> = emptyMap(), musicBrainz: (String) -> JSONObject? = { null }
    ): NewMusic = newMusic(history, answers, musicBrainz = musicBrainz, alike = NewMusicFixtures.alike(store))

    private val like = alikeTo(
        Triple("Lush", "Spooky", "shoegaze"), Triple("Cocteau Twins", "Treasure", "dream pop"),
        Triple("Slowdive", "Pygmalion", "shoegaze")
    )

    @Test
    fun `new records and old ones like what was played take turns`() {
        val picks = screen(like, mapOf("listenbrainz" to fresh("Slowdive"))).screen().picks
        assertEquals(listOf("New by Slowdive", "Spooky", "Treasure"), picks.map { it.album })
        assertEquals("Similar to Slowdive" to "1990-09-17", picks[1].why to picks[1].released)
        assertFalse("an act already played is nobody to discover", picks.any { it.album == "Pygmalion" })
    }

    @Test
    fun `an act has one place, wherever it was found`() {
        val picks = screen(like, mapOf("listenbrainz" to fresh("Slowdive", "Lush"))).screen().picks
        assertEquals(picks.map { it.artist }.distinct(), picks.map { it.artist })
    }

    @Test
    fun `a focus holds for the old ones too`() {
        val picks = screen(like).screen(Focus.parse("alt:Dream Pop", null)).picks
        assertEquals(listOf("Treasure"), picks.map { it.album })
        assertEquals(listOf("Spooky"), screen(like).screen(Focus.parse(null, "alt:Dream Pop")).picks.map { it.album })
    }

    @Test
    fun `years hold for every place, and nobody is asked for new records when they are over`() {
        val asked = ArrayList<String>()
        val known = JSONObject("""{"release-groups":[{"title":"New by Slowdive","primary-type":"Album",
            "first-release-date":"2026-09-11","artist-credit":[{"name":"Slowdive"}]}]}""")
        fun albums(from: String?, to: String?) = newMusic(
            history, mapOf("listenbrainz" to fresh("Slowdive")), musicBrainz = { known },
            alike = NewMusicFixtures.alike(like), asked = asked
        ).screen(Focus.parse(null, null, from, to)).picks.map { it.album }

        assertEquals(listOf("Spooky", "Treasure"), albums("1980", "2010"))
        assertTrue(asked.none { "listenbrainz" in it || "editorial" in it })
        assertEquals(listOf("New by Slowdive"), albums("2020", null))
        assertTrue(albums("1960", "1970").isEmpty())
    }

    @Test
    fun `an edition is judged by the day the record first came out`() {
        val again = """{"payload":{"releases":[{"artist_credit_name":"Slowdive","release_name":"Souvlaki",
            "release_group_primary_type":"Album","release_date":"2026-09-11"}]}}"""
        val known = JSONObject("""{"release-groups":[{"title":"Souvlaki","primary-type":"Album",
            "first-release-date":"1993-05-17","artist-credit":[{"name":"Slowdive"}]}]}""")
        val engine = screen(CacheStore.NONE, mapOf("listenbrainz" to again)) { known }
        assertTrue(engine.screen(Focus.parse(null, null, "2020", null)).picks.isEmpty())
        assertEquals(1, engine.screen(Focus.parse(null, null, "1990", null)).picks.size)
    }

    @Test
    fun `Refresh brings what was not on the screen before what was`() {
        val many = (1..30).map { Triple("Act $it", "One by $it", "shoegaze") }
        val engine = screen(alikeTo(*many.toTypedArray()))
        val first = engine.screen().picks.map { it.album }
        assertEquals(NewMusic.WANTED, first.size)
        assertEquals("looking again is not asking for others", first, engine.screen().picks.map { it.album })
        engine.forget()
        val second = engine.screen().picks.map { it.album }
        assertEquals((many.map { it.second } - first.toSet()), second.take(many.size - NewMusic.WANTED))
        assertEquals("and the screen is full all the same", NewMusic.WANTED, second.size)
    }

    @Test
    fun `an edition that was on the screen makes way too`() {
        val both = """{"payload":{"releases":[
            {"artist_credit_name":"Slowdive","release_name":"Souvlaki (Deluxe Edition)","release_group_primary_type":"Album"},
            {"artist_credit_name":"Low","release_name":"Hey What","release_group_primary_type":"Album"}]}}"""
        history.remember("Low", "Hey What")
        val engine = screen(CacheStore.NONE, mapOf("listenbrainz" to both))
        assertEquals(listOf("Souvlaki"), engine.screen(limit = 1).picks.map { it.album })
        engine.forget()
        assertEquals(listOf("Hey What"), engine.screen(limit = 1).picks.map { it.album })
    }

    @Test
    fun `one place that fails does not empty the screen`() {
        val picks = screen(like) { error("not an answer anybody expected") }.screen(Focus.parse("alt", null)).picks
        assertTrue(picks.isNotEmpty())
    }
}
