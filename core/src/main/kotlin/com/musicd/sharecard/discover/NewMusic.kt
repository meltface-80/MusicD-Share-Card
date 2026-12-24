package com.musicd.sharecard.discover

import com.musicd.sharecard.genre.Focus
import com.musicd.sharecard.library.AttemptLog
import com.musicd.sharecard.library.Normalize
import com.musicd.sharecard.library.atOnce
import com.musicd.sharecard.library.interleave
import com.musicd.sharecard.library.recordKey
import com.musicd.sharecard.meta.CacheStore
import com.musicd.sharecard.meta.RecordFacts
import com.musicd.sharecard.meta.Similar
import com.musicd.sharecard.meta.TtlCache
import okhttp3.OkHttpClient
import java.time.LocalDate
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger

/**
 * The Discover screen: more of what the card suggests, new and old, a few from each place.
 *
 *  1. New albums by acts this house plays, and by acts like them ([NewRecords]).
 *  2. Records like the ones played last, from any year ([Alike]).
 *  3. Records of the genres chosen, from any year ([Catalogue]).
 *  4. New albums of those genres, whoever made them ([GenreLookup]).
 *  5. What the press has just reviewed ([Editorial]).
 *
 * They take turns, so none of them can fill the screen. With a [Focus] every one of them is
 * kept to it. Only albums are shown, and only names, sleeves and links: nobody's writing.
 */
class NewMusic(
    http: OkHttpClient,
    userAgent: String,
    private val history: PlayHistory,
    /** What the press has been reviewing. Null where the feeds are not wanted. */
    private val editorial: Editorial? = null,
    /** Finds acts like the ones played. Null leaves the played acts alone. */
    similar: Similar? = null,
    /** What kind of music a record is. Null leaves records without a genre. */
    private val genres: GenreLookup? = null,
    /** Finds records like the ones played. Null leaves them out. */
    private val alike: Alike? = null,
    /** What is known of a record that was played, or null when nobody answers. */
    private val facts: (PlayHistory.Heard) -> RecordFacts? = { null },
    /** Where sleeves are kept across a restart. */
    store: CacheStore = CacheStore.NONE,
    /** For the tests: an answer without a request, and a fixed date. */
    fetchText: (String) -> String? = { null },
    private val today: () -> String = { LocalDate.now().toString() }
) {

    /**
     * An act whose new record may appear. [because] is the act the user really
     * played, which is somebody else when [played] is false, and is what the tile
     * credits.
     */
    data class Seed(val artist: String, val because: String, val played: Boolean)

    /**
     * One record worth knowing about. [why] is printed under the sleeve; [heard]
     * is true only when the act itself has been played.
     */
    data class Pick(
        val artist: String,
        val album: String,
        val released: String,
        val art: String?,
        val why: String,
        val heard: Boolean,
        /** The review this record came from: the link and the publisher's name only. */
        val readAt: String? = null,
        val readAtName: String? = null,
        /** Whether [art] is known to be the record's own sleeve. */
        val ownCover: Boolean = false
    )

    /** What Discover shows. [whole] is false when a genre could not be asked about. */
    data class Screen(val picks: List<Pick>, val whole: Boolean = true)

    private val notes = AttemptLog(MAX_NOTES, TAG)
    private val fetch = NotedFetch(http, userAgent, fetchText, notes::note)
    private val sleeves = Sleeves(store, fetch::text, notes::note)
    private val new = NewRecords(fetch, editorial, similar, notes, today)
    private val catalogue = genres?.let { Catalogue(StylePlaylists(fetch::text, notes::note), it) }

    /** What was on the screen when Refresh was pressed. It makes way for what was not. */
    private val seen = Collections.synchronizedSet(HashSet<String>())
    private val onScreen = Collections.synchronizedSet(HashSet<String>())
    private val refreshes = AtomicInteger()

    /** The finished screen, in memory only: it is a this-week question. */
    private val cache = TtlCache<String, Screen>(SCREEN_TTL_MS, SCREENS)

    /**
     * The screen, remembered. The key is the acts that have been played, so playing
     * something new rebuilds it at once rather than when the hour is up.
     */
    fun screen(focus: Focus = Focus.NONE, limit: Int = WANTED): Screen {
        val heard = history.recent()
        val key = screenKey(heard, focus, limit)
        cache.peek(key)?.let { return it }
        val look = Look(focus, heard)
        // A host that did not answer has not said there is nothing in a genre.
        return Screen(compute(heard, look, limit), look.answered).also { if (it.whole) cache.put(key, it) }
    }

    /** One filling of the screen, and whether every genre asked about was answered. */
    private inner class Look(val focus: Focus, heard: List<PlayHistory.Heard>) {
        @Volatile var answered = true
        private val played = heard.map { Normalize.act(it.artist) }.toSet()

        /** False when the years asked for are over, and what has just come out cannot be from them. */
        val wantsNew = focus.years.admit(today())

        fun isPlayed(artist: String) = Normalize.act(artist) in played
    }

    /** Makes the next look a fresh one, for Refresh. The sleeves are kept. */
    fun forget() {
        cache.clear()
        editorial?.forget()
        if (seen.size > SEEN) seen.clear()
        seen += onScreen
        onScreen.clear()
        refreshes.incrementAndGet()
    }

    /** The last few lookups, for /api/debug. */
    fun attempts(): List<String> = notes.all() + genres?.attempts().orEmpty()

    private fun screenKey(heard: List<PlayHistory.Heard>, focus: Focus, limit: Int): String =
        limit.toString() + "/" + focus.key + "/" + heard.joinToString(",") { Normalize.text(it.artist) }

    // ---------------------------------------------------------- the screen

    private fun compute(heard: List<PlayHistory.Heard>, look: Look, limit: Int): List<Pick> {
        val places = listOf(
            "new by acts like yours" to { if (look.wantsNew) inFocus(new.byActsLike(heard), look) else emptyList() },
            "like what you played" to { likeWhatWasPlayed(heard, look) },
            "of the genres chosen" to { fromCatalogue(look) },
            "new in the genres chosen" to { fromGenres(look, GENRE_DAYS) },
            "reviewed lately" to { inFocus(new.reviewed(), look) }
        )
        // Each is on another host, or waits its turn there, so they are asked together.
        val found = atOnce(places.map { it.second }, places.size).map { place ->
            place.onFailure { notes.note("a place failed: $it") }.getOrDefault(emptyList())
        }
        notes.note(places.zip(found).joinToString { (place, picks) -> "${place.first}: ${picks.size}" })
        val out = LinkedHashMap<String, Pick>()
        fill(out, interleave(found.map { picks -> picks.sortedBy { keyOf(plainlyNamed(it)) in seen } }), limit)
        if (out.size < limit) fill(out, fromGenres(look, GENRE_DAYS_AT_MOST), limit)
        if (out.size < limit && look.wantsNew) {
            val added = fill(out, inFocus(new.forEverybody(), look), limit)
            notes.note("deezer -> $added new this week")
        }
        onScreen += out.keys
        return sleeves.on(out.values.toList())
    }

    /** Named as the record itself. The day an edition of it came out is not its date. */
    private fun plainlyNamed(pick: Pick): Pick {
        val name = Normalize.albumName(pick.album)
        return if (name == pick.album.trim()) pick else pick.copy(album = name, released = "")
    }

    /** The [picks] whose genre the focus lets in. */
    private fun inFocus(picks: List<Pick>, look: Look): List<Pick> {
        val focus = look.focus
        if (focus.isEmpty || picks.isEmpty()) return picks
        val known = genres?.of(picks.map { it.artist to it.album }).orEmpty()
        if (picks.any { keyOf(it) !in known }) look.answered = false
        return picks.filter { focus.admits(known[keyOf(it)]?.tags.orEmpty()) }
            .filter { focus.years.admit(known[keyOf(it)]?.released ?: plainlyNamed(it).released) }
            .also { notes.note("focus ${focus.key} -> ${it.size} of ${picks.size} kept") }
    }

    /** Adds [picks] until there are [limit], one to an act, and answers how many were new. */
    private fun fill(out: LinkedHashMap<String, Pick>, picks: List<Pick>, limit: Int): Int {
        val before = out.size
        val shown = out.values.map { Normalize.act(it.artist) }.toMutableSet()
        for (pick in picks.map(::plainlyNamed)) {
            if (out.size >= limit) break
            if (shown.add(Normalize.act(pick.artist))) out[keyOf(pick)] = pick
        }
        return out.size - before
    }

    private fun keyOf(pick: Pick) = recordKey(pick.artist, pick.album)

    // ---------------------------------------------------------- the places

    /** More of what the card suggests, for each of the last few records in turn. */
    private fun likeWhatWasPlayed(heard: List<PlayHistory.Heard>, look: Look): List<Pick> {
        val engine = alike ?: return emptyList()
        val lists = heard.filter { it.album.isNotBlank() }.take(ALIKE_TO).map { played ->
            engine.to(played.album, played.artist) { facts(played) }.mapNotNull { record ->
                val fits = look.focus.isEmpty ||
                    look.focus.admits(record.tags) && look.focus.years.admit(record.released)
                val album = record.album?.takeIf { fits && !look.isPlayed(record.artist) } ?: return@mapNotNull null
                val why = "Similar to ${played.artist}"
                Pick(record.artist, album, record.released.orEmpty(), art = null, why = why, heard = false)
            }
        }
        return interleave(lists)
    }

    private fun fromCatalogue(look: Look): List<Pick> {
        val shelf = catalogue?.picks(
            look.focus,
            // The day moves it on as well as Refresh, so tomorrow is not today again.
            turn = LocalDate.parse(today()).toEpochDay().toInt() + refreshes.get(),
            year = LocalDate.parse(today()).year,
            skip = { look.isPlayed(it.artist) },
            last = { recordKey(it.artist, it.album) in seen }
        ) ?: return emptyList()
        if (!shelf.whole) look.answered = false
        return shelf.picks
    }

    /** New albums of the genres asked for, whoever made them. */
    private fun fromGenres(look: Look, days: Long): List<Pick> {
        val focus = look.focus
        val lookup = genres ?: return emptyList()
        if (focus.with.isEmpty() || !look.wantsNew) return emptyList()
        val now = LocalDate.parse(today())
        return runCatching { lookup.newAlbums(focus, now.minusDays(days).toString(), now.toString()) }
            .onFailure {
                look.answered = false
                notes.note("genre search: no answer (${it.message})")
            }
            .getOrDefault(emptyList())
            .map {
                val why = "New in ${focus.nameFor(it.tags)}"
                Pick(it.artist, it.album, it.released, art = null, why = why, heard = false)
            }
    }

    companion object {
        private const val TAG = "NewMusic"
        private const val MAX_NOTES = 20

        /** How many screens are remembered, so that going between bookmarks is quick. */
        private const val SCREENS = 12

        /** How far back a genre is searched: the second only when all the rest is not enough. */
        private const val GENRE_DAYS = 60L
        private const val GENRE_DAYS_AT_MOST = 180L

        /** How many of the records played last are followed up. Each is a question or two. */
        private const val ALIKE_TO = 3

        /** How many records are remembered as seen before all of them may come back. */
        private const val SEEN = 600

        /** How many sleeves the screen holds: three columns, six rows. */
        const val WANTED = 18

        /** How many of the leading picks may be by acts already played. */
        const val MAX_SAME_ACT = 4

        /** How long a screenful stays true. The feeds behind it are hourly. */
        const val SCREEN_TTL_MS = 60L * 60_000L
    }
}
