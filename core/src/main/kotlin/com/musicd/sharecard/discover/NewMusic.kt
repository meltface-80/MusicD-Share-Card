package com.musicd.sharecard.discover

import com.musicd.sharecard.genre.Focus
import com.musicd.sharecard.library.AttemptLog
import com.musicd.sharecard.library.Normalize
import com.musicd.sharecard.library.asTheyCome
import com.musicd.sharecard.library.recordKey
import com.musicd.sharecard.meta.CacheStore
import com.musicd.sharecard.meta.RecordFacts
import com.musicd.sharecard.meta.Similar
import com.musicd.sharecard.meta.TtlCache
import okhttp3.OkHttpClient
import java.time.LocalDate
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/**
 * The Discover screen: more of what the card suggests, new and old, a few from each place.
 *
 *  1. New albums by acts this house plays, and by acts like them ([NewRecords]).
 *  2. Records like the ones played last, from any year ([Alike]).
 *  3. Records of the genres chosen, from any year ([Catalogue]).
 *  4. New albums of those genres, whoever made them ([GenreLookup]).
 *  5. What the press has just reviewed ([Editorial]).
 *
 * They take turns, so none of them can fill the screen ([Shares]). Some answer at once and others
 * take ten seconds, so it is shown while it is being filled ([Filling]). With a [Focus] every one
 * of them is kept to it. Only albums are shown, and only names, sleeves and links: nobody's writing.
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
    alike: Alike? = null,
    /** What is known of a record that was played, or null when nobody answers. */
    facts: (PlayHistory.Heard) -> RecordFacts? = { null },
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
    ) {
        internal val key: String get() = recordKey(artist, album)

        /** Named as the record itself. The day an edition of it came out is not its date. */
        internal fun plainlyNamed(): Pick {
            val name = Normalize.albumName(album)
            return if (name == album.trim()) this else copy(album = name, released = "")
        }
    }

    /**
     * What Discover shows. [whole] is false when a genre could not be asked about, and there is
     * [more] to come while it is being filled.
     */
    data class Screen(val picks: List<Pick>, val whole: Boolean = true, val more: Boolean = false)

    private val notes = AttemptLog(MAX_NOTES, TAG)
    private val fetch = NotedFetch(http, userAgent, fetchText, notes::note)
    private val sleeves = Sleeves(store, fetch::text, notes::note)
    private val places = Places(
        NewRecords(fetch, editorial, similar, notes, today), alike, genres,
        genres?.let { Catalogue(StylePlaylists(fetch::text, notes::note), it) }, facts, notes
    )

    /** What was on the screen when Refresh was pressed. It makes way for what was not. */
    private val seen = Collections.synchronizedSet(HashSet<String>())
    private val onScreen = Collections.synchronizedSet(HashSet<String>())
    private val refreshes = AtomicInteger()

    /** The finished screens, in memory only: it is a this-week question. */
    private val cache = TtlCache<String, Screen>(SCREEN_TTL_MS, SCREENS)

    /** The screens being filled, and what came of the last one that could not be finished. */
    private val fillings = HashMap<String, Filling>()

    /**
     * The screen, remembered. The key is the acts that have been played, so playing
     * something new rebuilds it at once rather than when the hour is up.
     *
     * It is answered as soon as it holds more than [have] records, and whoever has those asks
     * again for the rest while there is [Screen.more].
     */
    fun screen(focus: Focus = Focus.NONE, limit: Int = WANTED, have: Int = ALL): Screen {
        val heard = history.recent()
        val key = screenKey(heard, focus, limit)
        val filling = fillingOf(key, isFollowUp = have in 1 until ALL) { mine ->
            fill(mine, key, limit, look(focus, heard))
        }
        val screen = filling.after(have, PATIENCE_MS)
        onScreen += screen.picks.map { it.key }
        return screen
    }

    private fun look(focus: Focus, heard: List<PlayHistory.Heard>): Look {
        val day = LocalDate.parse(today())
        // The day moves it on as well as Refresh, so tomorrow is not today again.
        val turn = day.toEpochDay().toInt() + refreshes.get()
        return Look(focus, heard, day, turn, synchronized(seen) { seen.toSet() })
    }

    /**
     * The remembered one, the one that is going on, or a new one. Only who has a part of one is
     * told how it ended. All under one lock: a finished one goes from [fillings] to [cache], and
     * whoever looked in between would find it in neither and have everybody asked again.
     */
    private fun fillingOf(key: String, isFollowUp: Boolean, fill: (Filling) -> Unit): Filling =
        synchronized(fillings) {
            cache.peek(key)?.let(::Filling) ?: fillings[key]?.takeIf { isFollowUp || !it.isOver } ?: Filling().also {
                fillings.values.removeAll(Filling::isOver)
                fillings[key] = it
                thread(isDaemon = true, name = "discover") { fill(it) }
            }
        }

    /** Makes the next look a fresh one, for Refresh. The sleeves are kept. */
    fun forget() {
        synchronized(fillings) {
            cache.clear()
            fillings.clear()
        }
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

    private fun fill(filling: Filling, key: String, limit: Int, look: Look) {
        runCatching { fill(filling, limit, look) }.onFailure {
            look.answered = false
            notes.note("the screen could not be finished: $it")
        }
        synchronized(fillings) {
            val screen = filling.finish(look.answered)
            // Refresh may have thrown it away, and then it is not what is shown next.
            if (screen.whole && fillings.remove(key, filling)) cache.put(key, screen)
        }
    }

    private fun fill(filling: Filling, limit: Int, look: Look) {
        val shares = Shares(limit, Places.NAMES.size, look.seen)
        fun show() = filling.show(sleeves.on(shares.next()))
        val catalogued = places.catalogued(look)

        asTheyCome(places.first(look, catalogued), GATHER_MS) { some ->
            for ((place, found) in some) {
                found.onFailure { notes.note("${Places.NAMES[place]} failed: $it") }
                shares.add(place, found.getOrDefault(emptyList()).map { it.plainlyNamed() })
            }
            notes.note(some.joinToString { (place, found) -> "${Places.NAMES[place]}: ${found.getOrNull()?.size}" })
            show()
        }
        val further = places.further(look, catalogued).iterator()
        while (!shares.isFull && further.hasNext()) {
            val (place, picks) = further.next()
            notes.note("further ${Places.NAMES[place]}: ${picks.size}")
            shares.add(place, picks.map { it.plainlyNamed() })
            show()
        }
        shares.addSeen()
        show()
    }

    companion object {
        private const val TAG = "NewMusic"
        private const val MAX_NOTES = 20

        /** How many screens are remembered, so that going between bookmarks is quick. */
        private const val SCREENS = 12

        /** How many records are remembered as seen before all of them may come back. */
        private const val SEEN = 600

        /** How many sleeves the screen holds: three columns, six rows. */
        const val WANTED = 18

        /** How many of the leading picks may be by acts already played. */
        const val MAX_SAME_ACT = 4

        /** Asks for all of the screen, however long that takes. */
        const val ALL = Int.MAX_VALUE

        /** How long the quick places are waited for, so that the screen begins with some of each. */
        private const val GATHER_MS = 600L

        /** How long an answer is held back for want of anything new to say. */
        private const val PATIENCE_MS = 25_000L

        /** How long a screenful stays true. The feeds behind it are hourly. */
        const val SCREEN_TTL_MS = 60L * 60_000L
    }
}
