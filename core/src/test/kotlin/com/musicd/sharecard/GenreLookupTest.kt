package com.musicd.sharecard

import com.musicd.sharecard.discover.GenreLookup
import com.musicd.sharecard.genre.Focus
import com.musicd.sharecard.meta.CacheStore
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLDecoder

/** Genres out of MusicBrainz's search. The rows are ones it sent, without the fields not read. */
class GenreLookupTest {

    private val asked = ArrayList<String>()
    private val notes = ArrayList<String>()

    private fun lookup(store: CacheStore = CacheStore.NONE, answer: (String) -> String?) = GenreLookup(
        { path -> asked += URLDecoder.decode(path, "UTF-8"); answer(path)?.let(::JSONObject) }, store
    ) { notes += it }

    private fun row(title: String, act: String, tags: String, date: String = "2026-11-20", type: String = "Album",
        also: String = "null") = """
        {"id":"g-$title","title":"$title","primary-type":"$type","secondary-types":$also,"first-release-date":"$date",
         "artist-credit":[{"name":"$act","artist":{"id":"a-$act","name":"$act"}}],"tags":[$tags]}
    """

    private fun tag(name: String, count: Int = 1) = """{"count":$count,"name":"$name"}"""

    private fun groups(vararg rows: String) = """{"count":${rows.size},"release-groups":[${rows.joinToString()}]}"""

    private val snakes = row(
        "Snakes & Ladders", "Armand Hammer",
        listOf(tag("abstract hip hop", 1), tag("hip hop", 3), tag("experimental hip hop", 2)).joinToString()
    )

    @Test
    fun `many records are asked about at once, and the most agreed on comes first`() {
        val known = lookup { groups(snakes, row("ZIRP!", "DIIV", tag("shoegaze"))) }
            .of(listOf("Armand Hammer" to "Snakes & Ladders", "DIIV" to "ZIRP!"))
        assertEquals(1, asked.size)
        val inOrder = listOf("hip hop", "experimental hip hop", "abstract hip hop")
        assertEquals(inOrder, known["armand hammer|snakes ladders"])
        assertEquals(listOf("shoegaze"), known["diiv|zirp"])
    }

    @Test
    fun `an untagged record goes by what its act is tagged`() {
        val known = lookup { path ->
            val tags = tag("math rock", 9) + "," + tag("polka", 1)
            if ("/artist?" in path) """{"artists":[{"id":"a-Slint","tags":[$tags]}]}"""
            else groups(row("New One", "Slint", ""))
        }.of(listOf("Slint" to "New One"))
        assertEquals("one lone vote beside nine is noise", listOf("math rock"), known["slint|new one"])
        assertTrue(asked.last().contains("arid:(a-Slint)"))
    }

    @Test
    fun `another act's record of the same name is not the one`() {
        val theirs = groups(row("Cult", "Static-X", tag("industrial metal")))
        val known = lookup { theirs }.of(listOf("To Die For" to "Cult"))
        assertEquals(emptyList<String>(), known["to die for|cult"])
    }

    @Test
    fun `what was found is kept, and no answer is not`() {
        var up = false
        val lookup = lookup { if (up) groups(snakes) else throw java.io.IOException("HTTP 503") }
        val record = listOf("Armand Hammer" to "Snakes & Ladders")
        assertTrue("it could not be asked, which is not the same as untagged", lookup.of(record).isEmpty())
        up = true
        assertEquals(1, lookup.of(record).size)
        asked.clear()
        lookup.of(record)
        assertTrue("known already", asked.isEmpty())
        assertTrue(notes.any { "HTTP 503" in it })
    }

    @Test
    fun `new albums are searched for by genre and date, and checked when they come back`() {
        val found = lookup {
            groups(
                row("Older", "Aluminum", tag("shoegaze"), "2026-10-30"),
                row("Newer", "Bodywash", tag("shoegaze"), "2026-11-20"),
                row("Another by them", "Bodywash", tag("shoegaze"), "2026-11-01"),
                row("Loved", "DIIV", tag("shoegaze", 4), "2026-10-30"),
                row("With metal in it", "Blackgazers", tag("shoegaze") + "," + tag("black metal")),
                row("A sampler", "Various Artists", tag("shoegaze")),
                row("A song", "Somebody", tag("shoegaze"), type = "Single"),
                row("The hits", "Lush", tag("shoegaze"), also = """["Compilation"]"""),
                row("On stage", "Ride", tag("shoegaze"), "2026-10-29", also = """["Live"]""")
            )
        }.newAlbums(Focus.parse("alt:Shoegaze", "metal"), "2026-10-25", "2026-12-24")
        assertEquals(listOf("Loved", "Newer", "Older", "On stage"), found.map { it.album })
        val query = asked.single()
        for (part in listOf("primarytype:album", "firstreleasedate:[2026-10-25 TO 2026-12-24]", "tag:(\"shoegaze\")")) {
            assertTrue(part, part in query)
        }
    }

    @Test
    fun `leaving things out is nothing to search for`() {
        assertTrue(lookup { groups(snakes) }.newAlbums(Focus.parse("", "metal"), "2026-10-25", "2026-12-24").isEmpty())
        assertFalse("no request at all", asked.any())
    }

    @Test
    fun `records with no letter in their names are not one record`() {
        val known = lookup { groups(row("÷", "Ed Sheeran", tag("pop")), row("δρόνια", "Nadja", tag("drone metal"))) }
            .of(listOf("Ed Sheeran" to "÷", "Ed Sheeran" to "×", "Nadja" to "δρόνια"))
        assertEquals(setOf("ed sheeran|÷", "ed sheeran|×", "nadja|δρονια"), known.keys)
        assertEquals(listOf("drone metal"), known["nadja|δρονια"])
    }
}
