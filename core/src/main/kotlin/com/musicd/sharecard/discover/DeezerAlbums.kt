package com.musicd.sharecard.discover

import com.musicd.sharecard.library.Normalize
import com.musicd.sharecard.strOrNull
import org.json.JSONArray
import org.json.JSONObject

/** Reads the album rows of Deezer's API: its new-release list and its search. */
internal object DeezerAlbums {

    const val HOST = "https://api.deezer.com"

    /** Deezer's list of new releases, the same for everybody, albums only. */
    fun parseReleases(
        body: String,
        refused: MutableMap<String, Int>? = null
    ): List<NewMusic.Pick> {
        val rows = rowsOf(body)
        val out = ArrayList<NewMusic.Pick>()
        for (i in 0 until rows.length()) {
            val row = rows.optJSONObject(i) ?: continue
            val album = row.strOrNull("title") ?: continue
            val artist = artistOf(row) ?: continue
            if (artist.isBlank() || album.isBlank()) continue
            if (!AlbumsOnly.accepts(row.strOrNull("record_type"), refused)) continue
            out += NewMusic.Pick(
                artist = artist,
                album = album,
                released = row.strOrNull("release_date").orEmpty(),
                art = row.strOrNull("cover_xl")
                    ?: row.strOrNull("cover_big")
                    ?: row.strOrNull("cover_medium")
                    ?: row.strOrNull("cover"),
                why = "New this week",
                heard = false
            )
        }
        return out
    }

    /**
     * The cover of one record out of an album search, or the empty string.
     *
     * Both names must match, because the first row of a search is not the answer.
     * A single is often named after its album, so albums are tried first; any other
     * matching row still beats a blank tile.
     */
    fun pickSleeve(body: String, artist: String, album: String): String {
        val rows = rowsOf(body)
        return sleeveIn(rows, artist, album, albumsOnly = true)
            .ifEmpty { sleeveIn(rows, artist, album, albumsOnly = false) }
    }

    private fun sleeveIn(
        rows: JSONArray,
        artist: String,
        album: String,
        albumsOnly: Boolean
    ): String {
        for (i in 0 until rows.length()) {
            val row = rows.optJSONObject(i) ?: continue
            val title = row.strOrNull("title") ?: continue
            val act = artistOf(row) ?: continue
            if (!Normalize.namesOverlap(album, title)) continue
            if (!Normalize.namesOverlap(artist, act)) continue
            if (albumsOnly && !AlbumsOnly.isAlbum(row.strOrNull("record_type"))) continue
            // "big" (500px) before "xl" (1000px): nothing here draws a sleeve that
            // large, and a screenful of them would crowd out the art proxy's cache.
            val cover = row.strOrNull("cover_big")
                ?: row.strOrNull("cover_xl")
                ?: row.strOrNull("cover_medium")
                ?: row.strOrNull("cover")
            if (!cover.isNullOrBlank()) return cover
        }
        return ""
    }

    private fun rowsOf(body: String): JSONArray =
        JSONObject(body).optJSONArray("data") ?: JSONArray()

    private fun artistOf(row: JSONObject): String? =
        row.optJSONObject("artist")?.strOrNull("name")
}
