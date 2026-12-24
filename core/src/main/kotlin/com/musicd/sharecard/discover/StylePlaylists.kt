package com.musicd.sharecard.discover

import com.musicd.sharecard.genre.Genres
import com.musicd.sharecard.library.Normalize
import com.musicd.sharecard.library.atOnce
import com.musicd.sharecard.library.recordKey
import com.musicd.sharecard.meta.Deezer
import com.musicd.sharecard.meta.TtlCache
import com.musicd.sharecard.meta.urlEncode
import com.musicd.sharecard.str
import com.musicd.sharecard.strOrNull
import org.json.JSONObject
import java.util.Locale

/**
 * What people file under a style, from any year: the records in the playlists on Deezer that
 * are named after it. One in several of them is a record of that style to several people.
 */
internal class StylePlaylists(private val fetch: (String) -> String?, private val note: (String) -> Unit) {

    /** [lists] is how many playlists it is in. [isSong] is one known only by its title track. */
    data class Filed(val artist: String, val album: String, val art: String?, val lists: Int, val isSong: Boolean)

    /** In memory only: it is a good deal of text, and a day old is as good as new. */
    private val shelf = TtlCache<String, List<Filed>>(TTL_MS, KEPT)

    /**
     * The records of [style], the most agreed on first. Empty when Deezer did not answer. With
     * a [decade] the playlists are named after that too, unless there are none that are.
     */
    fun of(style: String, decade: Int? = null): List<Filed> {
        val name = if (decade == null) style else "$style ${spellings(decade).first()}"
        shelf.peek(name)?.let { return it }
        val found = rowsOf("search/playlist?limit=$SEARCH_ROWS&q=${urlEncode(name)}").orEmpty()
            .filter { isNamedAfter(listOf(style), it.str("title")) && it.optInt("nb_tracks", 0) in SIZES }
            .filter { decade == null || isNamedAfter(spellings(decade), it.str("title")) }
            // One named after the style and nothing else is the likeliest to hold nothing else.
            .sortedByDescending { Genres.fold(it.str("title")) == Genres.fold(name) }
            .take(READ)
        if (decade != null && found.isEmpty()) return of(style)
        val lists = atOnce(found.map { { rowsOf("playlist/${it.optLong("id")}/tracks?limit=$TRACKS") } })
            .mapNotNull { it.getOrNull() }
        val filed = count(lists)
        note("playlists($name) -> ${lists.size} read, ${filed.size} records")
        if (filed.isNotEmpty()) shelf.put(name, filed)
        return filed
    }

    private fun isNamedAfter(names: List<String>, title: String) =
        names.any { " ${Genres.fold(title)} ".contains(" ${Genres.fold(it)} ") }

    /** What people call a [decade], the usual way first: "80s", "1980s", "80's", and "2010s". */
    private fun spellings(decade: Int): List<String> {
        val short = "%02d".format(Locale.ROOT, decade % 100)
        val both = listOf("${short}s", "${decade}s", "$short's")
        return if (decade < 2000) both else both.sortedByDescending { it.length }
    }

    private fun count(lists: List<List<JSONObject>>): List<Filed> {
        val tracks = lists.flatMapIndexed { at, rows -> rows.mapNotNull { track(it, at) } }
        return tracks.groupBy { it.key }.values.map { same ->
            val first = same.first()
            Filed(first.artist, first.album, first.art, same.distinctBy { it.list }.size, same.all { it.isTitle })
        }.sortedByDescending { it.lists }
    }

    private class Track(
        val key: String, val artist: String, val album: String, val art: String?, val isTitle: Boolean, val list: Int
    )

    private fun track(row: JSONObject, list: Int): Track? {
        val artist = row.optJSONObject("artist")?.strOrNull("name") ?: return null
        val on = row.optJSONObject("album") ?: return null
        val album = Normalize.albumName(on.str("title")).ifBlank { return null }
        val isTitle = Normalize.text(Normalize.albumName(row.str("title"))) == Normalize.text(album)
        return Track(recordKey(artist, album), artist, album, on.strOrNull("cover_big"), isTitle, list)
    }

    /** Null when Deezer did not answer, which it also says in the body of a 200. */
    private fun rowsOf(path: String): List<JSONObject>? {
        val body = Deezer.gate.start { fetch("${Deezer.HOST}/$path") } ?: return null
        val rows = runCatching { JSONObject(body).optJSONArray("data") }.getOrNull() ?: return null
        return (0 until rows.length()).mapNotNull { rows.optJSONObject(it) }
    }

    private companion object {
        const val TTL_MS = 24L * 60 * 60_000L
        const val KEPT = 48

        const val SEARCH_ROWS = 25
        const val TRACKS = 100

        /** How many playlists are read for a style. */
        const val READ = 5

        /** Fewer tracks say little, and more are somebody's whole collection. */
        val SIZES = 15..400
    }
}
