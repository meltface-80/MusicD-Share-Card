package com.musicd.sharecard.discover

import com.musicd.sharecard.genre.Genres
import com.musicd.sharecard.library.AttemptLog
import com.musicd.sharecard.library.Normalize
import com.musicd.sharecard.library.interleave
import com.musicd.sharecard.library.recordKey
import com.musicd.sharecard.meta.CacheStore
import com.musicd.sharecard.meta.NoAnswer
import com.musicd.sharecard.meta.Similar
import com.musicd.sharecard.meta.TtlCache
import com.musicd.sharecard.str
import com.musicd.sharecard.strOrNull
import org.json.JSONArray
import org.json.JSONObject

/**
 * Records like a record: albums from any year by acts like its act, and of the same styles as
 * the record itself. The best one of each act comes first and then their others, for somebody
 * who wants another decade.
 *
 * The card shows three of them by three acts. Discover carries on from there.
 */
class Alike(
    private val similar: Similar,
    private val genres: GenreLookup,
    /** Where answers are kept across a restart. */
    store: CacheStore = CacheStore.NONE
) {

    /** An act whose records could not be named has no [album]. [tags] are the album's. */
    data class Record(
        val artist: String,
        val album: String?,
        val released: String? = null,
        val tags: List<String> = emptyList()
    ) {
        val year: Int? get() = released?.take(4)?.toIntOrNull()
    }

    private val notes = AttemptLog(MAX_NOTES, "Alike")

    /** Which records are alike does not change in a week. */
    private val cache =
        TtlCache<String, List<Record>>(TTL_MS, KEPT, TtlCache.Persist(store, "alike", ::encode, ::decode))

    /** One of each act, the closest first. [mbid] is the act's MusicBrainz id, where it is known. */
    fun oneEach(album: String, credit: String, mbid: String?): List<Record> = firsts(to(album, credit, mbid))

    /** Several of each act. */
    fun to(album: String, credit: String, mbid: String?): List<Record> {
        val key = keyOf(album, credit)
        cache.peek(key)?.let { return it }
        val acts = similar.forArtist(credit, mbid)
        val named = runCatching { named(album, credit, acts) }
            .onFailure { notes.note("alike($credit - $album): no answer (${it.message})") }
        val found = named.getOrDefault(emptyList())
        val some = firsts(found)
        val out = if (some.size < SHOWN) some + bestKnown(acts, some) + (found - some.toSet()) else found
        notes.note("alike($credit - $album) -> ${some.size} of ${acts.size} acts by style, ${out.size} records")
        // What was filled in for want of an answer is not worth a week.
        if (named.isSuccess && out.isNotEmpty()) cache.put(key, out)
        return out
    }

    /** What [oneEach] would answer without asking anybody, or null. */
    fun cached(album: String, credit: String): List<Record>? = cache.peek(keyOf(album, credit))?.let(::firsts)

    private fun firsts(records: List<Record>) = records.distinctBy { Normalize.act(it.artist) }

    /** The last few lookups, for /api/debug. */
    fun attempts(): List<String> = notes.all()

    private fun keyOf(album: String, credit: String) =
        recordKey(Normalize.primaryArtist(credit), Normalize.albumName(album))

    /** Asks about a few acts at a time, the closest first, until there are [ENOUGH] records. */
    private fun named(album: String, credit: String, acts: List<Similar.Act>): List<Record> {
        if (acts.isEmpty()) return emptyList()
        // Going on without its styles would find the acts' best albums and call them alike.
        val playing = genres.of(listOf(credit to album)).values.firstOrNull() ?: throw NoAnswer("no styles to go by")
        val styles = playing.tags.filter { Genres.place(it) != null }
        val out = ArrayList<List<Record>>()
        for (some in acts.map { it.name }.chunked(AT_ONCE)) {
            if (out.size < ENOUGH) out += ofEach(genres.albumsBy(some, styles), some, styles)
        }
        return interleave(out)
    }

    /** The albums of each act that most people have filed under the same [styles]. */
    private fun ofEach(found: List<GenreLookup.Found>, names: List<String>, styles: List<String>): List<List<Record>> {
        val wanted = styles.map(Genres::fold).toSet()
        val byAct = found.groupBy { Normalize.act(it.artist) }.mapValues { (_, theirs) ->
            theirs.sortedWith(
                compareByDescending<GenreLookup.Found> { it.agreedOn(wanted) }
                    .thenByDescending { it.votes.values.sum() }
                    .thenBy { it.released.ifEmpty { UNDATED } }
            ).take(OF_ONE_ACT)
        }
        return names.mapNotNull { name ->
            byAct[Normalize.act(name)]?.map { Record(name, it.album, it.released.ifEmpty { null }, it.tags) }
        }
    }

    /** Enough of the closest acts that are not in [found], each with the album most people keep. */
    private fun bestKnown(acts: List<Similar.Act>, found: List<Record>): List<Record> {
        val taken = found.map { Normalize.act(it.artist) }.toSet()
        return acts.filter { Normalize.act(it.name) !in taken }.take(SHOWN - found.size)
            .map { Record(it.name, similar.bestKnownAlbum(it)) }
    }

    private fun encode(records: List<Record>): String = JSONArray(
        records.map {
            JSONObject().put("n", it.artist).put("a", it.album ?: JSONObject.NULL)
                .put("d", it.released ?: JSONObject.NULL).put("t", JSONArray(it.tags))
        }
    ).toString()

    private fun decode(text: String): List<Record>? {
        val rows = runCatching { JSONArray(text) }.getOrNull() ?: return null
        return (0 until rows.length()).mapNotNull { rows.optJSONObject(it) }.map { row ->
            val tags = row.optJSONArray("t") ?: JSONArray()
            Record(
                row.str("n"), row.strOrNull("a"), row.strOrNull("d"), (0 until tags.length()).map { tags.getString(it) }
            )
        }
    }

    companion object {
        /** How many the card shows, which keeps the page to one screen. */
        const val SHOWN = 3

        /** How many albums of one act are kept. */
        private const val OF_ONE_ACT = 5

        /** How many acts are looked for, so that Discover has some to choose among. */
        private const val ENOUGH = 6

        /** How many acts go in one question. Their albums have to fit in one answer. */
        private const val AT_ONCE = 8

        private const val TTL_MS = 7L * 24 * 60 * 60_000L
        private const val KEPT = 256
        private const val MAX_NOTES = 12

        /** Sorts after any year there is. */
        private const val UNDATED = "9999"
    }
}
