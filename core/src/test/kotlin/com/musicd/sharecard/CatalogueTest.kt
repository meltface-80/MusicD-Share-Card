package com.musicd.sharecard

import com.musicd.sharecard.discover.Catalogue
import com.musicd.sharecard.discover.GenreLookup
import com.musicd.sharecard.discover.NewMusic
import com.musicd.sharecard.discover.StylePlaylists
import com.musicd.sharecard.genre.Focus
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/** Records from any year that are of the genres chosen. */
class CatalogueTest {

    /** What is in the playlists: an act, an album, and in how many of the two. */
    private var kept = listOf(
        Triple("my bloody valentine", "loveless", 2), Triple("Slowdive", "Souvlaki (Remastered)", 2),
        Triple("chokecherry", "Goldmine", 2), Triple("Deafheaven", "Sunbather", 2), Triple("Whirr", "Sway", 1)
    )
    private var rows = listOf(
        row("my bloody valentine", "Loveless", "1991-11-04", "shoegaze"),
        row("Slowdive", "Souvlaki", "1993-05-17", "dream pop"),
        row("chokecherry", "Goldmine", "2025", "shoegaze", type = "Single"),
        row("Deafheaven", "Sunbather", "2013-06-11", "black metal")
    )
    private var up = true
    private var asked = 0
    private val searched = java.util.Collections.synchronizedList(ArrayList<String>())

    private fun row(act: String, title: String, date: String, tag: String?, type: String = "Album") =
        """{"title":"$title","primary-type":"$type","first-release-date":"$date","artist-credit":[{"name":"$act"}],
            "tags":[${if (tag == null) "" else """{"count":3,"name":"$tag"}"""}]}"""

    private fun deezer(url: String): String {
        val list = Regex("playlist/(\\d)/tracks").find(url)?.groupValues?.get(1)?.toInt()
        val data = if (list == null) {
            val style = url.substringAfter("&q=").replace("%20", " ").replace("+", " ").also { searched += it }
            (1..2).joinToString { """{"id":$it,"title":"$style","nb_tracks":50}""" }
        } else kept.filter { it.third >= list }.joinToString { (act, album) ->
            """{"title":"A Song","artist":{"name":"$act"},"album":{"title":"$album","cover_big":"https://cdn/$act"}}"""
        }
        return """{"data":[$data]}"""
    }

    /** Every helping there is, together. */
    private fun shelf(
        focus: Focus, skip: Set<String> = emptySet(), last: Set<String> = emptySet()
    ): Catalogue.Shelf = helpings(focus, skip, last).toList().let { all ->
        Catalogue.Shelf(all.flatMap { it.picks }, all.all { it.whole })
    }

    private fun helpings(
        focus: Focus, skip: Set<String> = emptySet(), last: Set<String> = emptySet()
    ): Sequence<Catalogue.Shelf> = Catalogue(
        StylePlaylists(::deezer) {},
        GenreLookup({
            asked++
            if (!up) throw IOException("HTTP 503")
            JSONObject("""{"release-groups":[${rows.joinToString()}]}""")
        })
    ).picks(focus, 0, 2026, skip = { it.artist in skip }, last = { it.album in last })

    private val alt = Focus.parse("alt:Shoegaze,alt:Dream Pop", null)
    private fun List<NewMusic.Pick>.albums() = map { it.album }

    @Test
    fun `a record is shown by its own name with the day it came out, and why`() {
        val pick = shelf(alt).picks.first { it.artist == "Slowdive" }
        assertEquals("Souvlaki" to "1993-05-17", pick.album to pick.released)
        assertEquals("Dream Pop, 1993", pick.why)
        assertEquals("https://cdn/Slowdive" to true, pick.art to pick.ownCover)
    }

    @Test
    fun `what the tags say goes, whatever playlist it was in, and a single is no album`() {
        val shelf = shelf(alt)
        assertEquals(setOf("Loveless", "Souvlaki"), shelf.picks.albums().toSet())
        assertTrue(shelf.whole)
    }

    @Test
    fun `where nobody has tagged a record, two people who keep it under the style will do`() {
        rows = emptyList()
        kept = listOf(
            Triple("Resplandor", "Pleamar", 2), Triple("Whirr", "Sway", 1), Triple("Ride", "OX4_The Best Of", 2)
        )
        val pick = shelf(Focus.parse("alt:Shoegaze", null)).picks.single()
        assertEquals("Resplandor" to "Shoegaze", pick.artist to pick.why)
        assertEquals("nobody knows the day, so none is given", "", pick.released)
    }

    @Test
    fun `it still answers while MusicBrainz does not, and says that it is not whole`() {
        up = false
        val shelf = shelf(alt)
        assertTrue("loveless" in shelf.picks.albums())
        assertFalse(shelf.whole)
    }

    @Test
    fun `acts already played are left out, and what was just seen goes last`() {
        assertEquals(listOf("Souvlaki"), shelf(alt, skip = setOf("my bloody valentine")).picks.albums())
        val one = Focus.parse("alt", null)
        assertEquals("Loveless", shelf(one).picks.first().album)
        assertEquals("Souvlaki", shelf(one, last = setOf("loveless")).picks.first().album)
    }

    @Test
    fun `only records first released in the years asked for are shown`() {
        fun between(from: String, to: String?) =
            shelf(Focus.parse("alt:Shoegaze,alt:Dream Pop,metal", null, from, to)).picks
                .map { it.album to it.why }.toSet()
        val nineties = setOf("Loveless" to "Shoegaze, 1991", "Souvlaki" to "Dream Pop, 1993")
        assertEquals(nineties, between("1980", "2000"))
        assertEquals(setOf("Sunbather" to "Black Metal, 2013"), between("2010", null))
        rows = emptyList()
        assertTrue("nobody can say when these are from", between("1980", "2010").isEmpty())
    }

    @Test
    fun `an act with a better known record from another time is still found, and enough are looked through`() {
        val early = (1..100).map { "Act $it" to "Early $it" }
        kept = early.flatMap { (act, album) -> listOf(Triple(act, album, 2), Triple(act, "Late by $act", 2)) }
        rows = early.map { (act, _) -> row(act, "Late by $act", "1994", "shoegaze") }
        val nineties = Focus.parse("alt:Shoegaze", null, "1990", "1990")
        val first = helpings(nineties).first().picks
        assertEquals("forty at a time, half of them too early", 20, first.size)
        assertEquals("1994", first.first().released)
        asked = 0
        assertEquals("a hundred and sixty is as far as it goes", 80, shelf(nineties).picks.size)
        assertEquals("forty in a question", 4, asked)
    }

    @Test
    fun `nothing is looked for before it is asked for, and a few styles at a time`() {
        val helpings = helpings(Focus.parse("alt", null)).iterator()
        assertEquals(0, searched.size)
        assertTrue(helpings.next().picks.isNotEmpty())
        assertEquals(listOf(4, 1), listOf(searched.size, asked))
        helpings.next()
        assertEquals(8, searched.size)
    }

    @Test
    fun `a MusicBrainz that does not answer is not asked for more`() {
        up = false
        assertEquals(1, helpings(Focus.parse("alt", null)).count())
        assertEquals(1, asked)
    }

    @Test
    fun `each style is looked for in another decade, and all of them in time`() {
        shelf(Focus.parse("alt:Shoegaze,alt:Dream Pop", null, "1980", "2000"))
        val all = listOf("80s", "90s", "2000s").flatMap { listOf("Shoegaze $it", "Dream Pop $it") }
        assertEquals(all.toSet(), searched.toSet())
        searched.clear()
        shelf(Focus.parse("alt", null, "1980", "2010"))
        assertEquals("eight places at most, in every decade", 8, searched.size)
        assertEquals(setOf("80s", "90s", "2000s", "2010s"), searched.map { it.substringAfterLast(' ') }.toSet())
    }

    @Test
    fun `nothing asked for is nothing to look for`() {
        assertTrue(shelf(Focus.NONE).picks.isEmpty())
        assertTrue(searched.isEmpty())
    }

    @Test
    fun `with genres only left out, the others are looked through`() {
        val shelf = shelf(Focus.parse(null, "metal"))
        assertEquals(setOf("Loveless", "Souvlaki"), shelf.picks.albums().toSet())
        assertTrue("records are still found by their styles", searched.isNotEmpty())
    }
}
