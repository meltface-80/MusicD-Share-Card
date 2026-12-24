package com.musicd.sharecard.meta

import com.musicd.sharecard.genre.Genres
import com.musicd.sharecard.library.Normalize
import com.musicd.sharecard.meta.ReleaseGroups.dateOf
import com.musicd.sharecard.meta.ReleaseGroups.isBy
import com.musicd.sharecard.meta.ReleaseGroups.rowsOf
import com.musicd.sharecard.str
import com.musicd.sharecard.strOrNull
import org.json.JSONObject

/** When a record came out, what kind of music it is and which act made it. */
internal class MusicBrainz(private val host: JsonHost, private val note: (String) -> Unit) {

    /**
     * What a search answers. [released] is as precise as is known: "1991-09-23",
     * "1991-09" or "1991". [group] is the id of the record itself.
     */
    data class Release(
        val released: String? = null,
        val artistMbid: String? = null,
        val group: String? = null
    ) {
        val year: Int? get() = released?.take(4)?.toIntOrNull()
    }

    /**
     * The record itself, which MusicBrainz calls a release group and dates by the day it
     * first came out. The date is only ever that one: a pressing has the day of the
     * reissue. It is asked for by its plain name, since services sell "(Deluxe Edition)"
     * and nothing is filed under that.
     */
    fun release(title: String, artist: String): Release {
        if (title.isBlank()) return Release()
        val plain = Normalize.stripEdition(title)
        val row = searchGroups(plain, artist) ?: groupOfPressing(title, artist)
        note(
            when {
                row == null -> "nothing found for \"$plain\" by ${artist.ifBlank { "anyone" }}"
                else -> "\"$plain\" first released ${dateOf(row) ?: "on no known day"}, ${row.str("id")}"
            }
        )
        return Release(row?.let(::dateOf), row?.let { artistMbidOf(it, artist) }, row?.strOrNull("id"))
    }

    /** What kind of music the record is, in the broadest word for it: "Metal". */
    fun genre(group: String): String? {
        val json = host.get("/ws/2/release-group/${urlEncode(group)}?inc=genres&fmt=json") ?: return null
        val votes = readGenres(json)
        return Genres.parent(votes)?.title.also { genre ->
            val from = votes.joinToString { "${it.first} ${it.second}" }.ifEmpty { "nothing" }
            note("genre: ${genre ?: "none"}, from $from")
        }
    }

    private fun terms(record: String, artist: String): String =
        record + if (artist.isBlank()) "" else " AND " + ReleaseGroups.by(listOf(artist))

    private fun searchGroups(title: String, artist: String): JSONObject? {
        val json = host.get(ReleaseGroups.search(terms(ReleaseGroups.titled(title), artist)))
        return ReleaseGroups.original(rowsOf(json, "release-groups").filter(::isGood), title, artist)
    }

    /** The record a pressing of this name is of, for one that is filed under another name. */
    private fun groupOfPressing(title: String, artist: String): JSONObject? {
        val query = urlEncode(terms("release:" + ReleaseGroups.quoted(title), artist))
        val id = rowsOf(host.get("/ws/2/release/?query=$query&fmt=json&limit=$PRESSINGS"), "releases")
            .filter(::isGood)
            .filter { Normalize.namesOverlap(it.str("title"), title) && isBy(it, artist) }
            .firstNotNullOfOrNull { it.optJSONObject("release-group")?.strOrNull("id") } ?: return null
        return host.get("/ws/2/release-group/${urlEncode(id)}?inc=artists&fmt=json")
    }

    private fun isGood(row: JSONObject) = row.optInt("score", 0) >= GOOD_SCORE

    /** Each genre the record has been given, and by how many people. */
    private fun readGenres(json: JSONObject): List<Pair<String, Int>> =
        rowsOf(json, "genres").mapNotNull { row -> row.strOrNull("name")?.let { it to row.optInt("count", 0) } }

    /**
     * The id of the act the player named, and of nobody else: a wrong one would
     * fill "If you like this" with acts similar to a stranger.
     */
    private fun artistMbidOf(row: JSONObject, artist: String): String? =
        rowsOf(row, "artist-credit").mapNotNull { it.optJSONObject("artist") }
            .filter { artist.isBlank() || Normalize.namesOverlap(it.str("name"), artist) }
            .firstNotNullOfOrNull { it.strOrNull("id") }

    companion object {
        /** Below this the match is a different record that shares a word. */
        private const val GOOD_SCORE = 70

        private const val PRESSINGS = 5
    }
}
