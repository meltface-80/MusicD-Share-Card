package com.musicd.sharecard.meta

import com.musicd.sharecard.library.Normalize
import com.musicd.sharecard.str
import com.musicd.sharecard.strOrNull
import org.json.JSONObject

/** Reads MusicBrainz's release groups: records, as distinct from the pressings of them. */
internal object ReleaseGroups {

    /** The path of a search. It gives a hundred rows at most, and an act's name is in dozens of titles. */
    fun search(query: String): String = "/ws/2/release-group/?query=${urlEncode(query)}&fmt=json&limit=100"

    /** The part of a search that names a record. */
    fun titled(title: String): String = "releasegroup:" + quoted(title)

    /**
     * The part that names an act, or any of several. Without its "The": a search finds a run
     * of words, and there are sleeves that credit "Smashing Pumpkins".
     */
    fun by(acts: List<String>): String =
        "artist:(" + acts.joinToString(" OR ") { quoted(ARTICLE.replace(it, "")) } + ")"

    fun quoted(s: String): String = "\"" + s.replace("\\", " ").replace("\"", " ") + "\""

    fun rowsOf(json: JSONObject?, name: String): List<JSONObject> {
        val rows = json?.optJSONArray(name) ?: return emptyList()
        return (0 until rows.length()).mapNotNull { rows.optJSONObject(it) }
    }

    /**
     * Which of [rows] is the record of this name. An act has several: the album, the single
     * named after it, a collection, a bootleg with no more than a year. So exactly this name
     * and this act come first, then an album, then one that is not a live record or a
     * collection, and of those still alike the one that came out first.
     */
    fun original(rows: List<JSONObject>, title: String, artist: String): JSONObject? {
        val wanted = Normalize.text(title)
        val act = Normalize.act(artist)
        return rows.filter { Normalize.namesOverlap(it.str("title"), title) && isBy(it, artist) }.minWithOrNull(
            compareBy<JSONObject> { Normalize.text(it.str("title")) != wanted }
                .thenBy { row -> credited(row).none { Normalize.act(it) == act } }
                .thenByDescending { TYPES.indexOf(it.str("primary-type").lowercase()) }
                .thenBy { alsoIs(it).isNotEmpty() }
                .thenBy { dateOf(it)?.take(4)?.toInt() ?: Int.MAX_VALUE }
                .thenByDescending { dateOf(it)?.length ?: 0 }
        )
    }

    /** Whether [artist] is credited. A row that credits nobody is not refused for it. */
    fun isBy(row: JSONObject, artist: String): Boolean {
        val names = credited(row)
        return artist.isBlank() || names.isEmpty() || names.any { Normalize.namesOverlap(it, artist) } ||
            Normalize.mentions(names.joinToString(" "), artist)
    }

    /** An album, and not a collection of older songs, somebody's mix, or a book read aloud. */
    fun isAlbum(row: JSONObject): Boolean =
        row.str("primary-type").equals("album", ignoreCase = true) && alsoIs(row).none { it in NOT_ONE_WORK }

    fun isLive(row: JSONObject): Boolean = "Live" in alsoIs(row)

    /** What people have called a record or an act, and how many of them. */
    fun votes(row: JSONObject): Map<String, Int> = rowsOf(row, "tags")
        .filter { it.optInt("count", 0) > 0 && it.strOrNull("name") != null }
        .associate { it.str("name") to it.optInt("count", 0) }

    /**
     * The tags enough people agree on. An act played for decades has been called
     * everything by somebody, so one that few chose beside many is left out.
     */
    fun strongTags(row: JSONObject): List<String> {
        val votes = votes(row).entries.sortedByDescending { it.value }
        val most = votes.firstOrNull()?.value ?: return emptyList()
        return votes.filter { it.value * FAINT >= most }.map { it.key }.take(MAX_TAGS)
    }

    /** When it first came out, as far as the date holds up: a part that is not one ends it there. */
    fun dateOf(row: JSONObject): String? {
        val raw = row.str("first-release-date")
        val year = raw.take(4).toIntOrNull()?.takeIf { it in YEARS } ?: return null
        val parts = raw.trim().split("-")
        val month = parts.getOrNull(1)?.toIntOrNull()?.takeIf { it in 1..12 } ?: return "$year"
        val upToMonth = "$year-" + month.toString().padStart(2, '0')
        val day = parts.getOrNull(2)?.toIntOrNull()?.takeIf { it in 1..31 } ?: return upToMonth
        return "$upToMonth-" + day.toString().padStart(2, '0')
    }

    /** Each act under the name on the sleeve, and under its own. */
    private fun credited(row: JSONObject): List<String> = rowsOf(row, "artist-credit")
        .flatMap { listOf(it.str("name"), it.optJSONObject("artist")?.str("name").orEmpty()) }
        .filter { it.isNotBlank() }.distinct()

    private fun alsoIs(row: JSONObject): List<String> {
        val also = row.optJSONArray("secondary-types") ?: return emptyList()
        return (0 until also.length()).map { also.opt(it).toString() }
    }

    private val ARTICLE = Regex("^the +(?=[^ ])", RegexOption.IGNORE_CASE)

    /** What a record named by a player is likeliest to be, last. */
    private val TYPES = listOf("ep", "album")
    private val NOT_ONE_WORK = setOf("Compilation", "DJ-mix", "Spokenword", "Interview", "Audiobook", "Audio drama")
    private val YEARS = 1880..2100

    private const val MAX_TAGS = 8

    /** A tag this many times rarer than the commonest is noise. */
    private const val FAINT = 4
}
