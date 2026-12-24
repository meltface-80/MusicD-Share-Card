package com.musicd.sharecard.meta

import com.musicd.sharecard.genre.Genres
import com.musicd.sharecard.library.Normalize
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

    /**
     * The year each of [records], an album and its act, first came out, in one question.
     * Null for one that is not found.
     */
    fun originalYears(records: List<Pair<String, String>>): List<Int?> {
        if (records.isEmpty()) return emptyList()
        val query = records.joinToString(" OR ") { (title, artist) -> "(${terms("releasegroup", title, artist)})" }
        val rows = groups(query)
        return records.map { (title, artist) -> original(rows, title, artist)?.let(::dateOf)?.take(4)?.toInt() }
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

    private fun terms(what: String, title: String, artist: String): String {
        fun quoted(s: String) = "\"" + s.replace("\"", "\\\"") + "\""
        val act = if (artist.isBlank()) "" else " AND artist:" + quoted(artist)
        return "$what:" + quoted(title) + act
    }

    private fun groups(query: String): List<JSONObject> =
        rowsOf(host.get("/ws/2/release-group/?query=${urlEncode(query)}&fmt=json&limit=$ROWS"), "release-groups")

    private fun searchGroups(title: String, artist: String): JSONObject? =
        original(groups(terms("releasegroup", title, artist)).filter(::isGood), title, artist)

    /** The record a pressing of this name is of, for one that is filed under another name. */
    private fun groupOfPressing(title: String, artist: String): JSONObject? {
        val query = urlEncode(terms("release", title, artist))
        val id = rowsOf(host.get("/ws/2/release/?query=$query&fmt=json&limit=$PRESSINGS"), "releases")
            .filter(::isGood)
            .filter { Normalize.namesOverlap(it.str("title"), title) && isBy(it, artist) }
            .firstNotNullOfOrNull { it.optJSONObject("release-group")?.strOrNull("id") } ?: return null
        return host.get("/ws/2/release-group/${urlEncode(id)}?inc=artists&fmt=json")
    }

    /**
     * Which of [rows] is the record of this name. An act has several: the album, the single
     * named after it, a collection, a bootleg with no more than a year. So exactly this name
     * and this act come first, then an album, then one that is not a live record or a
     * collection, and of those still alike the one that came out first.
     */
    private fun original(rows: List<JSONObject>, title: String, artist: String): JSONObject? {
        val wanted = Normalize.text(title)
        val act = Normalize.text(artist)
        return rows.filter { Normalize.namesOverlap(it.str("title"), title) && isBy(it, artist) }.minWithOrNull(
            compareBy<JSONObject> { Normalize.text(it.str("title")) != wanted }
                .thenBy { row -> credits(row).none { Normalize.text(it.str("name")) == act } }
                .thenByDescending { TYPES.indexOf(it.str("primary-type").lowercase()) }
                .thenBy { (it.optJSONArray("secondary-types")?.length() ?: 0) > 0 }
                .thenBy { dateOf(it)?.take(4)?.toInt() ?: Int.MAX_VALUE }
                .thenByDescending { dateOf(it)?.length ?: 0 }
        )
    }

    private fun isGood(row: JSONObject) = row.optInt("score", 0) >= GOOD_SCORE

    /** Whether [artist] is credited. A row that credits nobody is not refused for it. */
    private fun isBy(row: JSONObject, artist: String): Boolean {
        val names = credits(row).map { it.str("name") }
        return artist.isBlank() || names.isEmpty() || names.any { Normalize.namesOverlap(it, artist) } ||
            Normalize.mentions(names.joinToString(" "), artist)
    }

    private fun credits(row: JSONObject): List<JSONObject> =
        rowsOf(row, "artist-credit").mapNotNull { it.optJSONObject("artist") }

    private fun rowsOf(json: JSONObject?, name: String): List<JSONObject> {
        val rows = json?.optJSONArray(name) ?: return emptyList()
        return (0 until rows.length()).mapNotNull { rows.optJSONObject(it) }
    }

    /** Each genre the record has been given, and by how many people. */
    private fun readGenres(json: JSONObject): List<Pair<String, Int>> =
        rowsOf(json, "genres").mapNotNull { row -> row.strOrNull("name")?.let { it to row.optInt("count", 0) } }

    /**
     * The id of the act the player named, and of nobody else: a wrong one would
     * fill "If you like this" with acts similar to a stranger.
     */
    private fun artistMbidOf(row: JSONObject, artist: String): String? =
        credits(row).filter { artist.isBlank() || Normalize.namesOverlap(it.str("name"), artist) }
            .firstNotNullOfOrNull { it.strOrNull("id") }

    /** As far as the date holds up: a part that is not one ends it there. */
    private fun dateOf(row: JSONObject): String? {
        val raw = row.str("first-release-date")
        val year = raw.take(4).toIntOrNull()?.takeIf { it in YEARS } ?: return null
        val parts = raw.trim().split("-")
        val month = parts.getOrNull(1)?.toIntOrNull()?.takeIf { it in 1..12 } ?: return "$year"
        val upToMonth = "$year-" + month.toString().padStart(2, '0')
        val day = parts.getOrNull(2)?.toIntOrNull()?.takeIf { it in 1..31 } ?: return upToMonth
        return "$upToMonth-" + day.toString().padStart(2, '0')
    }

    companion object {
        /** Below this the match is a different record that shares a word. */
        private const val GOOD_SCORE = 70

        /** As many as it gives: an act's own name is in the title of dozens of its records. */
        private const val ROWS = 100
        private const val PRESSINGS = 5

        /** What a record named by a player is likeliest to be, last. */
        private val TYPES = listOf("ep", "album")
        private val YEARS = 1880..2100
    }
}
