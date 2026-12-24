package com.musicd.sharecard.discover

import com.musicd.sharecard.genre.Focus
import com.musicd.sharecard.genre.Genres
import com.musicd.sharecard.library.AttemptLog
import com.musicd.sharecard.library.Normalize
import com.musicd.sharecard.library.recordKey
import com.musicd.sharecard.meta.CacheStore
import com.musicd.sharecard.meta.ReleaseGroups
import com.musicd.sharecard.meta.TtlCache
import com.musicd.sharecard.meta.urlEncode
import com.musicd.sharecard.str
import com.musicd.sharecard.strOrNull
import org.json.JSONArray
import org.json.JSONObject

/**
 * What kind of music a record is, and which records are a kind of music, from the tags
 * people have put on MusicBrainz.
 *
 * Its search takes many records at once, so a screenful is one or two requests. [ask]
 * is that host: it answers null for nothing there and throws when it did not answer.
 */
class GenreLookup(
    private val ask: (String) -> JSONObject?,
    store: CacheStore = CacheStore.NONE
) {

    /** A record and its tags, the most agreed on first. [votes] is how many people chose each. */
    data class Found(
        val artist: String,
        val album: String,
        val released: String,
        val tags: List<String>,
        val votes: Map<String, Int> = emptyMap()
    ) {
        /** How many people have filed it under any of [styles], which says how well known it is too. */
        fun agreedOn(styles: Set<String>): Int = votes.filterKeys { Genres.fold(it) in styles }.values.sum()
    }

    /** What is known of a record that was asked about by name. [Known.NOTHING] is not on file. */
    data class Known(
        val tags: List<String>,
        /** Its own name and first day, whatever the edition asked about calls itself. */
        val title: String? = null,
        val released: String? = null,
        /** One new work in a studio: not a single, a concert or a collection. */
        val isAlbum: Boolean = false
    ) {
        companion object {
            val NOTHING = Known(emptyList())
        }
    }

    private val notes = AttemptLog(MAX_NOTES, "Genres")

    /** The last few questions, for /api/debug. */
    fun attempts(): List<String> = notes.all()

    /** Not for long: a record is tagged in the weeks after it comes out. */
    private val shelf = TtlCache<String, Known>(TTL_MS, KEPT, TtlCache.Persist(store, "genre", ::encode, ::decode))

    /**
     * What is known of each of [records], an act and an album, under [recordKey]. One that is
     * missing could not be asked about.
     *
     * New records are often untagged while the act has been tagged for years, so one without
     * tags goes by its act's when [byAct] says so. That is another question.
     */
    fun of(records: List<Pair<String, String>>, byAct: Boolean = true): Map<String, Known> {
        val known = HashMap<String, Known>()
        val unknown = records.distinctBy { (artist, album) -> recordKey(artist, album) }.filter { (artist, album) ->
            val key = recordKey(artist, album)
            shelf.peek(key)?.also { known[key] = it } == null
        }
        // It has been asked more than once by the time it is given up on, so the rest would wait for nothing.
        unknown.chunked(AT_ONCE).all { some ->
            runCatching { look(some, byAct, known) }
                .onFailure { notes.note("genres: no answer (${it.message})") }.isSuccess
        }
        notes.note("genres -> ${known.count { it.value.tags.isNotEmpty() }} of ${records.size} known")
        return records.map { (artist, album) -> recordKey(artist, album) }.distinct()
            .mapNotNull { key -> known[key]?.let { key to it } }.toMap()
    }

    /** Adds what is found to [known], and throws when something was not answered. */
    private fun look(records: List<Pair<String, String>>, byAct: Boolean, known: MutableMap<String, Known>) {
        val query = records.joinToString(" OR ") { (artist, album) ->
            val title = ReleaseGroups.titled(Normalize.stripEdition(album))
            "($title AND ${ReleaseGroups.by(listOf(Normalize.primaryArtist(artist)))})"
        }
        val rows = groups(query)
        val untagged = HashMap<String, JSONObject>()
        for ((artist, album) in records) {
            val key = recordKey(artist, album)
            val row = ReleaseGroups.original(rows, Normalize.stripEdition(album), Normalize.primaryArtist(artist))
            val tags = row?.let(ReleaseGroups::strongTags).orEmpty()
            if (row != null && tags.isEmpty()) untagged[key] = row
            else known[key] = (row?.let { knownFrom(it, tags) } ?: Known.NOTHING).also { shelf.put(key, it) }
        }
        val ids = untagged.values.mapNotNull(::actId).distinct()
        val acts = if (byAct && ids.isNotEmpty()) tagsOfActs(ids) else emptyMap()
        for ((key, row) in untagged) {
            known[key] = knownFrom(row, acts[actId(row)].orEmpty()).also { if (byAct) shelf.put(key, it) }
        }
    }

    private fun knownFrom(row: JSONObject, tags: List<String>) =
        Known(tags, row.strOrNull("title"), ReleaseGroups.dateOf(row), isStudioAlbum(row))

    /** What people call the music of one act, by its MusicBrainz id. Throws when there was no answer. */
    fun tagsOfAct(id: String): List<String> =
        ask("/ws/2/artist/${urlEncode(id)}?inc=tags&fmt=json")?.let(ReleaseGroups::strongTags).orEmpty()

    private fun tagsOfActs(ids: List<String>): Map<String, List<String>> {
        val json = ask("/ws/2/artist?query=${urlEncode("arid:(${ids.joinToString(" OR ")})")}&fmt=json&limit=$ROWS")
        return ReleaseGroups.rowsOf(json, "artists").associate { it.str("id") to ReleaseGroups.strongTags(it) }
    }

    /**
     * Albums first released from [from] to [to] that [focus] asks for, one to an act. Those
     * most people agree on come first, and the newest of them.
     */
    fun newAlbums(focus: Focus, from: String, to: String): List<Found> {
        if (focus.with.isEmpty()) return emptyList()
        val rows = groups("primarytype:album AND firstreleasedate:[$from TO $to] AND ${tagged(focus.searchTerms())}")
        val found = rows.filter(ReleaseGroups::isAlbum).map(::found)
            .sortedWith(
                compareByDescending<Found> { it.votes.values.maxOrNull() ?: 0 }.thenByDescending { it.released }
            )
            .filter { it.artist.isNotBlank() && it.album.isNotBlank() && it.artist != NOBODY }
            .filter { focus.admits(it.tags) }
            .distinctBy { Normalize.act(it.artist) }
        notes.note("genre search ${focus.key} from $from -> ${found.size} of ${rows.size} row(s)")
        return found
    }

    /**
     * Studio albums by any of [acts], from any year, that are tagged with one of [styles], or
     * with anything at all when there are none to go by. A record made with somebody else is
     * passed over: it may be more theirs.
     *
     * There is room for a hundred rows, so it is for a handful of acts at a time, and the
     * concerts, collections and bootlegs are left out by the question. An act played for
     * decades has more of those than albums.
     */
    fun albumsBy(acts: List<String>, styles: List<String>): List<Found> {
        if (acts.isEmpty()) return emptyList()
        val names = acts.map(Normalize::act).toSet()
        val alike = if (styles.isEmpty()) "" else " AND " + tagged(styles)
        val rows = groups("$STUDIO_ALBUM AND ${ReleaseGroups.by(acts)}$alike")
        val found = rows.filter(::isStudioAlbum).map(::found)
            .filter { it.album.isNotBlank() && Normalize.act(it.artist) in names }
        notes.note("albums by ${acts.size} act(s), of ${styles.size} style(s) -> ${found.size} of ${rows.size}")
        return found
    }

    private fun isStudioAlbum(row: JSONObject) = ReleaseGroups.isAlbum(row) && !ReleaseGroups.isLive(row)

    private fun tagged(terms: List<String>) =
        "tag:(" + terms.joinToString(" OR ", transform = ReleaseGroups::quoted) + ")"

    private fun found(row: JSONObject) = Found(
        actOf(row), row.str("title"), ReleaseGroups.dateOf(row).orEmpty(),
        ReleaseGroups.strongTags(row), ReleaseGroups.votes(row)
    )

    private fun groups(query: String): List<JSONObject> =
        ReleaseGroups.rowsOf(ask(ReleaseGroups.search(query)), "release-groups")

    /** The credit as MusicBrainz writes it: "Kurt Vile & Courtney Barnett". */
    private fun actOf(row: JSONObject): String {
        val credits = row.optJSONArray("artist-credit") ?: return ""
        return (0 until credits.length()).mapNotNull { credits.optJSONObject(it) }.joinToString("") {
            it.str("name") + it.str("joinphrase")
        }.trim()
    }

    private fun actId(row: JSONObject): String? =
        row.optJSONArray("artist-credit")?.optJSONObject(0)?.optJSONObject("artist")?.strOrNull("id")

    companion object {
        private const val TTL_MS = 3L * 24 * 60 * 60_000L
        private const val KEPT = 1024
        private const val MAX_NOTES = 20

        /** How many records go in one question: half as long an address as is taken, and room for all in the answer. */
        internal const val AT_ONCE = 40

        /** The most rows MusicBrainz gives in one answer. */
        private const val ROWS = 100

        private const val STUDIO_ALBUM = "primarytype:album AND status:official AND NOT secondarytype:" +
            "(live OR compilation OR demo OR remix OR interview OR spokenword OR audiobook)"

        /** What a compilation is credited to. It is no act to discover. */
        private const val NOBODY = "Various Artists"

        private fun encode(known: Known): String = JSONObject()
            .put("tags", JSONArray(known.tags)).put("title", known.title ?: JSONObject.NULL)
            .put("date", known.released ?: JSONObject.NULL).put("album", known.isAlbum)
            .toString()

        /** Null for the bare list of tags an older version wrote. */
        private fun decode(text: String): Known? {
            val json = runCatching { JSONObject(text) }.getOrNull() ?: return null
            val tags = json.optJSONArray("tags") ?: return null
            return Known(
                (0 until tags.length()).map { tags.getString(it) },
                json.strOrNull("title"), json.strOrNull("date"), json.optBoolean("album")
            )
        }
    }
}
