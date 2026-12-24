package com.musicd.sharecard.discover

import com.musicd.sharecard.library.Normalize
import com.musicd.sharecard.strOrNull
import org.json.JSONObject

/** Reads the album rows of Deezer's API: its new-release list and its search. */
internal object DeezerAlbums {

    const val HOST = "https://api.deezer.com"

    /** Deezer's list of new releases, the same for everybody, albums only. */
    fun parseReleases(
        body: String,
        refused: MutableMap<String, Int>? = null
    ): List<NewMusic.Pick> {
        return rowsOf(body).mapNotNull { row ->
            val album = row.strOrNull("title").orEmpty()
            val artist = artistOf(row)
            val named = artist.isNotBlank() && album.isNotBlank()
            if (!named || !AlbumsOnly.accepts(row.strOrNull("record_type"), refused)) null
            else NewMusic.Pick(
                artist = artist,
                album = album,
                released = row.strOrNull("release_date").orEmpty(),
                art = cover(row, "cover_xl", "cover_big", "cover_medium", "cover"),
                why = "New this week",
                heard = false
            )
        }
    }

    /**
     * The cover of one record out of an album search, or the empty string.
     *
     * Both names must match, because the first row of a search is not the answer.
     * A single is often named after its album, so albums are tried first; any other
     * matching row still beats a blank tile.
     */
    fun pickSleeve(body: String, artist: String, album: String): String {
        val rows = rowsOf(body).filter {
            Normalize.namesOverlap(album, it.strOrNull("title").orEmpty()) &&
                Normalize.namesOverlap(artist, artistOf(it))
        }
        val albumsFirst = rows.sortedByDescending { AlbumsOnly.isAlbum(it.strOrNull("record_type")) }
        // "big" (500px) before "xl" (1000px): nothing here draws a sleeve that large,
        // and a screenful of them would crowd out the art proxy's cache.
        return albumsFirst
            .firstNotNullOfOrNull { cover(it, "cover_big", "cover_xl", "cover_medium", "cover") }
            .orEmpty()
    }

    private fun cover(row: JSONObject, vararg sizes: String): String? =
        sizes.firstNotNullOfOrNull { size -> row.strOrNull(size)?.takeIf { it.isNotBlank() } }

    private fun rowsOf(body: String): List<JSONObject> {
        val rows = JSONObject(body).optJSONArray("data") ?: return emptyList()
        return (0 until rows.length()).mapNotNull { rows.optJSONObject(it) }
    }

    private fun artistOf(row: JSONObject): String =
        row.optJSONObject("artist")?.strOrNull("name").orEmpty()
}
