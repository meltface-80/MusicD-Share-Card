package com.musicd.sharecard.discover

import com.musicd.sharecard.genre.Focus
import com.musicd.sharecard.library.Normalize
import com.musicd.sharecard.meta.CacheStore
import com.musicd.sharecard.meta.TtlCache
import com.musicd.sharecard.meta.urlEncode
import com.musicd.sharecard.str
import com.musicd.sharecard.strOrNull
import org.json.JSONArray
import org.json.JSONObject

/**
 * What kind of music a record is, and which new records are a kind of music, from the
 * tags people have put on MusicBrainz.
 *
 * Its search takes many records at once, so a screenful is one or two requests. [ask]
 * is that host: it answers null for nothing there and throws when it did not answer.
 */
internal class GenreLookup(
    private val ask: (String) -> JSONObject?,
    store: CacheStore,
    private val note: (String) -> Unit
) {

    /** A new record and its tags, the most agreed on first. */
    data class Found(val artist: String, val album: String, val released: String, val tags: List<String>)

    /** Not for long: a record is tagged in the weeks after it comes out. */
    private val shelf = TtlCache<String, List<String>>(
        TTL_MS, KEPT, TtlCache.Persist(store, "genre", { JSONArray(it).toString() }, ::readList)
    )

    /**
     * The tags of each of [records], an act and an album, under [recordKey]. One that is
     * missing could not be asked about; an empty list is a record nobody has tagged.
     */
    fun of(records: List<Pair<String, String>>): Map<String, List<String>> {
        val unknown = records.filter { (artist, album) -> shelf.peek(recordKey(artist, album)) == null }
        for (some in unknown.chunked(AT_ONCE)) {
            runCatching { look(some) }.onFailure { note("genres: no answer (${it.message})") }
        }
        val known = records.map { recordKey(it.first, it.second) }.distinct()
            .mapNotNull { key -> shelf.peek(key)?.let { key to it } }.toMap()
        note("genres -> ${known.count { it.value.isNotEmpty() }} of ${records.size} known")
        return known
    }

    private fun look(records: List<Pair<String, String>>) {
        val query = records.joinToString(" OR ") { (artist, album) ->
            val title = quoted(Normalize.stripEdition(album))
            "(releasegroup:$title AND artist:${quoted(Normalize.primaryArtist(artist))})"
        }
        val rows = groups(query)
        val matched = records.associateWith { (artist, album) ->
            rows.firstOrNull {
                Normalize.namesOverlap(it.str("title"), album) && Normalize.namesOverlap(actOf(it), artist)
            }
        }
        // New records are often untagged while the act has been tagged for years.
        val untagged = matched.values.filterNotNull().filter { strongTags(it).isEmpty() }.mapNotNull(::actId).distinct()
        val acts = if (untagged.isEmpty()) emptyMap() else tagsOfActs(untagged)
        for ((record, row) in matched) {
            val tags = row?.let { strongTags(it).ifEmpty { acts[actId(it)].orEmpty() } }.orEmpty()
            shelf.put(recordKey(record.first, record.second), tags)
        }
    }

    private fun tagsOfActs(ids: List<String>): Map<String, List<String>> {
        val json = ask("/ws/2/artist?query=${urlEncode("arid:(${ids.joinToString(" OR ")})")}&fmt=json&limit=$ROWS")
        return rowsOf(json, "artists").associate { it.str("id") to strongTags(it) }
    }

    /**
     * Albums first released from [from] to [to] that [focus] asks for, one to an act. Those
     * most people agree on come first, and the newest of them.
     */
    fun newAlbums(focus: Focus, from: String, to: String): List<Found> {
        if (focus.with.isEmpty()) return emptyList()
        val terms = focus.searchTerms().joinToString(" OR ", transform = ::quoted)
        val rows = groups("primarytype:album AND firstreleasedate:[$from TO $to] AND tag:($terms)")
        val found = rows
            .filter { AlbumsOnly.isAlbum(it.strOrNull("primary-type")) && isOneWork(it) }
            .sortedWith(
                compareByDescending<JSONObject> { agreed(it) }.thenByDescending { it.str("first-release-date") }
            )
            .map { Found(actOf(it), it.str("title"), it.str("first-release-date"), strongTags(it)) }
            .filter { it.artist.isNotBlank() && it.album.isNotBlank() && it.artist != NOBODY && focus.admits(it.tags) }
            .distinctBy { Normalize.text(it.artist) }
        note("genre search ${focus.key} from $from -> ${found.size} of ${rows.size} row(s)")
        return found
    }

    /** Not a collection of older songs, somebody's mix, or a book read aloud. */
    private fun isOneWork(row: JSONObject): Boolean {
        val also = row.optJSONArray("secondary-types") ?: return true
        return (0 until also.length()).none { also.opt(it) in NOT_ONE_WORK }
    }

    private fun groups(query: String): List<JSONObject> =
        rowsOf(ask("/ws/2/release-group?query=${urlEncode(query)}&fmt=json&limit=$ROWS"), "release-groups")

    private fun rowsOf(json: JSONObject?, name: String): List<JSONObject> {
        val rows = json?.optJSONArray(name) ?: return emptyList()
        return (0 until rows.length()).mapNotNull { rows.optJSONObject(it) }
    }

    /** The credit as MusicBrainz writes it: "Kurt Vile & Courtney Barnett". */
    private fun actOf(row: JSONObject): String {
        val credits = row.optJSONArray("artist-credit") ?: return ""
        return (0 until credits.length()).mapNotNull { credits.optJSONObject(it) }.joinToString("") {
            it.str("name") + it.str("joinphrase")
        }.trim()
    }

    private fun actId(row: JSONObject): String? =
        row.optJSONArray("artist-credit")?.optJSONObject(0)?.optJSONObject("artist")?.strOrNull("id")

    /**
     * The tags enough people agree on. An act played for decades has been called
     * everything by somebody, so one that few chose beside many is left out.
     */
    private fun strongTags(row: JSONObject): List<String> {
        val tags = rowsOf(row, "tags").filter { it.optInt("count", 0) > 0 }.sortedByDescending { it.optInt("count", 0) }
        val most = tags.firstOrNull()?.optInt("count", 0) ?: return emptyList()
        return tags.filter { it.optInt("count", 0) * FAINT >= most }.mapNotNull { it.strOrNull("name") }.take(MAX_TAGS)
    }

    private fun agreed(row: JSONObject): Int = rowsOf(row, "tags").maxOfOrNull { it.optInt("count", 0) } ?: 0

    private fun quoted(s: String) = "\"" + s.replace("\\", " ").replace("\"", " ") + "\""

    private companion object {
        const val TTL_MS = 3L * 24 * 60 * 60_000L
        const val KEPT = 512

        /** How many records go in one question: about as long an address as is safe. */
        const val AT_ONCE = 20

        /** The most rows MusicBrainz gives in one answer. */
        const val ROWS = 100
        const val MAX_TAGS = 8

        /** A tag this many times rarer than the commonest is noise. */
        const val FAINT = 4

        /** What a compilation is credited to. It is no act to discover. */
        const val NOBODY = "Various Artists"

        val NOT_ONE_WORK = setOf("Compilation", "DJ-mix", "Spokenword", "Interview", "Audiobook", "Audio drama")

        fun readList(json: String): List<String> =
            JSONArray(json).let { list -> (0 until list.length()).map { list.getString(it) } }
    }
}
