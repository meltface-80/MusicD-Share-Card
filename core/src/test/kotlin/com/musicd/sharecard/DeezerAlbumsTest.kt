package com.musicd.sharecard

import com.musicd.sharecard.NewMusicFixtures.editorial
import com.musicd.sharecard.discover.DeezerAlbums
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Deezer's list of new releases, and a record's sleeve out of its album search. */
class DeezerAlbumsTest {

    // ----------------------------------------------------------- the new releases

    @Test
    fun `a single in Deezer's release list is not offered either`() {
        val mixed = """
            {"data":[
              {"title":"A Single","record_type":"single","artist":{"name":"Act"}},
              {"title":"An EP","record_type":"ep","artist":{"name":"Act"}},
              {"title":"Untyped","artist":{"name":"Act"}},
              {"title":"An Album","record_type":"album","artist":{"name":"Act"}}
            ]}
        """.trimIndent()
        val refused = LinkedHashMap<String, Int>()
        assertEquals(
            listOf("An Album"),
            DeezerAlbums.parseReleases(mixed, refused).map { it.album }
        )
        assertEquals(1, refused["single"])
        assertEquals(1, refused["ep"])
    }

    @Test
    fun `the editorial list is everybody's, and says so`() {
        val picks = DeezerAlbums.parseReleases(editorial)
        assertEquals(listOf("Out Now", "Small Cover Only"), picks.map { it.album })
        assertTrue(
            "this list is the same for every household, so it must not claim to " +
                "be about anybody's listening",
            picks.all { !it.heard && it.why == "New this week" }
        )
    }

    @Test
    fun `the biggest sleeve available is taken, and any beats none`() {
        val picks = DeezerAlbums.parseReleases(editorial)
        assertTrue(picks[0].art!!.endsWith("xl.jpg"))
        assertTrue(picks[1].art!!.endsWith("small.jpg"))
    }

    @Test
    fun `an unreadable editorial answer is empty rather than a throw`() {
        assertTrue(DeezerAlbums.parseReleases("{}").isEmpty())
    }

    // ----------------------------------------------------------------- the sleeve

    /** The right record is the second row on purpose. */
    private val albumSearch = """
        {"data":[
          {"title":"Spiderland Revisited","artist":{"name":"Somebody Else"},
           "record_type":"album",
           "cover_xl":"https://cdn.deezer.com/wrong_xl.jpg"},
          {"title":"Spiderland","artist":{"name":"Slint"},
           "record_type":"album",
           "cover_xl":"https://cdn.deezer.com/right_xl.jpg",
           "cover_big":"https://cdn.deezer.com/right_big.jpg"}
        ]}
    """.trimIndent()

    @Test
    fun `a sleeve is taken only when BOTH names match, never off the first row`() {
        assertEquals(
            "https://cdn.deezer.com/right_big.jpg",
            DeezerAlbums.pickSleeve(albumSearch, "Slint", "Spiderland")
        )
    }

    @Test
    fun `a record Deezer does not carry gets no sleeve rather than a wrong one`() {
        assertEquals("", DeezerAlbums.pickSleeve(albumSearch, "Low", "Things We Lost in the Fire"))
        assertEquals(
            "the act has to match too, or a record sharing a title takes the sleeve",
            "", DeezerAlbums.pickSleeve(albumSearch, "Static-X", "Spiderland")
        )
        assertEquals("", DeezerAlbums.pickSleeve("""{"data":[]}""", "Slint", "Spiderland"))
    }

    @Test
    fun `the album's own cover wins over the single named after it`() {
        val both = """
            {"data":[
              {"title":"Spiderland","artist":{"name":"Slint"},
               "record_type":"single",
               "cover_big":"https://cdn.deezer.com/single_big.jpg"},
              {"title":"Spiderland","artist":{"name":"Slint"},
               "record_type":"album",
               "cover_big":"https://cdn.deezer.com/album_big.jpg"}
            ]}
        """.trimIndent()
        assertEquals(
            "https://cdn.deezer.com/album_big.jpg",
            DeezerAlbums.pickSleeve(both, "Slint", "Spiderland")
        )
    }

    @Test
    fun `a sleeve is still taken where no row says what it is`() {
        val untyped = """
            {"data":[{"title":"Spiderland","artist":{"name":"Slint"},
                      "cover_big":"https://cdn.deezer.com/untyped.jpg"}]}
        """.trimIndent()
        assertEquals(
            "https://cdn.deezer.com/untyped.jpg",
            DeezerAlbums.pickSleeve(untyped, "Slint", "Spiderland")
        )
    }

    @Test
    fun `a tile-sized sleeve is taken, not a wall-sized one`() {
        assertEquals(
            "https://cdn.deezer.com/right_big.jpg",
            DeezerAlbums.pickSleeve(albumSearch, "Slint", "Spiderland")
        )
        val onlyXl = """
            {"data":[{"title":"Spiderland","artist":{"name":"Slint"},
                      "cover_xl":"https://cdn.deezer.com/x.jpg"}]}
        """.trimIndent()
        assertEquals(
            "a sleeve at any size beats a blank tile",
            "https://cdn.deezer.com/x.jpg", DeezerAlbums.pickSleeve(onlyXl, "Slint", "Spiderland")
        )
    }
}
