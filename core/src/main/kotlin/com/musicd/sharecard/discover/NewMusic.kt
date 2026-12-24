package com.musicd.sharecard.discover

import com.musicd.sharecard.genre.Focus
import com.musicd.sharecard.library.AttemptLog
import com.musicd.sharecard.library.Normalize
import com.musicd.sharecard.meta.CacheStore
import com.musicd.sharecard.meta.Similar
import com.musicd.sharecard.meta.TtlCache
import okhttp3.OkHttpClient
import org.json.JSONObject
import java.time.LocalDate

/**
 * The Discover screen: new records, the ones by acts this house plays first.
 *
 * It is filled from the most personal source to the least, each one only taking
 * the room the one before left:
 *
 *  1. ListenBrainz's fresh releases, kept where the act is in [PlayHistory] or is
 *     like one that is. The whole window is one request, so matching it here is far
 *     cheaper than asking about each act.
 *  2. What the press has just reviewed, from [Editorial].
 *  3. Deezer's list of new releases, the same for everybody, so that a first run
 *     with no history is not an empty screen. It has been seen to answer with
 *     nothing at all, so this is a hope rather than a guarantee.
 *
 * With a [Focus] each of those is kept to the genres asked for, and MusicBrainz is
 * searched for more of them.
 *
 * Only albums are shown, and only names, sleeves and links: nobody's writing.
 */
class NewMusic(
    http: OkHttpClient,
    userAgent: String,
    private val history: PlayHistory,
    /** What the press has been reviewing. Null where the feeds are not wanted. */
    private val editorial: Editorial? = null,
    /** Finds acts like the ones played. Null leaves the played acts alone. */
    private val similar: Similar? = null,
    /** MusicBrainz's answer to a path. Null leaves records without a genre. */
    musicBrainz: ((String) -> JSONObject?)? = null,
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
        val readAtName: String? = null
    )

    /** What Discover shows. [whole] is false when a genre could not be asked about. */
    data class Screen(val picks: List<Pick>, val whole: Boolean = true)

    private val notes = AttemptLog(MAX_NOTES, TAG)
    private val fetch = NotedFetch(http, userAgent, fetchText, notes::note)
    private val sleeves = Sleeves(store, fetch::text, notes::note)
    private val genres = musicBrainz?.let { GenreLookup(it, store, notes::note) }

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
        val look = Look(focus)
        // A host that did not answer has not said there is nothing in a genre.
        return Screen(compute(heard, look, limit), look.answered).also { if (it.whole) cache.put(key, it) }
    }

    /** One filling of the screen, and whether every genre asked about was answered. */
    private class Look(val focus: Focus) {
        var answered = true
    }

    /** Makes the next look a fresh one, for Refresh. The sleeves are kept. */
    fun forget() {
        cache.clear()
        editorial?.forget()
    }

    /** The last few lookups, for /api/debug. */
    fun attempts(): List<String> = notes.all()

    private fun screenKey(heard: List<PlayHistory.Heard>, focus: Focus, limit: Int): String =
        limit.toString() + "/" + focus.key + "/" + heard.joinToString(",") { Normalize.text(it.artist) }

    // ---------------------------------------------------------- the ladder

    private fun compute(heard: List<PlayHistory.Heard>, look: Look, limit: Int): List<Pick> {
        val out = LinkedHashMap<String, Pick>()
        for (pick in inFocus(fromListenBrainz(heard), look)) out.putIfAbsent(keyOf(pick), pick)
        notes.note("listenbrainz -> ${out.size} album(s) by acts you have heard")

        if (out.size < limit) {
            val added = fill(out, inFocus(fromEditorial(), look), limit)
            notes.note("editorial -> $added reviewed lately")
        }
        for (days in GENRE_WINDOWS) {
            if (out.size >= limit) break
            val shown = out.values.map { Normalize.text(it.artist) }.toSet()
            fill(out, fromGenres(look, days).filter { Normalize.text(it.artist) !in shown }, limit)
        }
        if (out.size < limit) {
            val added = fill(out, inFocus(fromDeezer(), look), limit)
            notes.note("deezer -> $added new this week")
        }
        return sleeves.on(out.values.take(limit).map(::plainlyNamed))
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
        return picks.filter { focus.admits(known[keyOf(it)].orEmpty()) }
            .also { notes.note("focus ${focus.key} -> ${it.size} of ${picks.size} kept") }
    }

    /** Adds [picks] until there are [limit], and answers how many were new. */
    private fun fill(out: LinkedHashMap<String, Pick>, picks: List<Pick>, limit: Int): Int {
        var added = 0
        for (pick in picks) {
            if (out.size >= limit) break
            if (out.putIfAbsent(keyOf(pick), pick) == null) added++
        }
        return added
    }

    private fun keyOf(pick: Pick) = recordKey(pick.artist, pick.album)

    // --------------------------------------------------------- the sources

    private fun fromListenBrainz(heard: List<PlayHistory.Heard>): List<Pick> {
        val url = "$LISTENBRAINZ/1/explore/fresh-releases/?release_date=${today()}" +
            "&days=$WINDOW_DAYS&past=true&future=false"
        val body = fetch.text(url)
            ?: run { notes.note("listenbrainz: no answer"); return emptyList() }
        val seeds = seedsFrom(heard)
        return albumsOf("listenbrainz") { refused -> FreshReleases.parse(body, seeds, refused) }
    }

    /** New albums of the genres asked for, whoever made them. */
    private fun fromGenres(look: Look, days: Long): List<Pick> {
        val focus = look.focus
        val lookup = genres ?: return emptyList()
        if (focus.with.isEmpty()) return emptyList()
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

    private fun fromDeezer(): List<Pick> {
        val body = fetch.text("${DeezerAlbums.HOST}/editorial/0/releases?limit=$WANTED")
            ?: run { notes.note("deezer: no answer"); return emptyList() }
        return albumsOf("deezer") { refused -> DeezerAlbums.parseReleases(body, refused) }
    }

    /** Reads one answer, saying what was unreadable or left out for not being an album. */
    private fun albumsOf(source: String, read: (MutableMap<String, Int>) -> List<Pick>): List<Pick> {
        val refused = LinkedHashMap<String, Int>()
        val picks = runCatching { read(refused) }
            .onFailure { notes.note("$source: unreadable answer (${it.javaClass.simpleName})") }
            .getOrDefault(emptyList())
        if (refused.isNotEmpty()) {
            notes.note("$source: albums only, so " + AlbumsOnly.tally(refused) + " left out")
        }
        return picks
    }

    private fun fromEditorial(): List<Pick> {
        val source = editorial ?: return emptyList()
        return runCatching {
            source.recent().map {
                Pick(
                    artist = it.artist,
                    album = it.album,
                    released = "",
                    art = it.art,
                    why = "Reviewed by ${it.source}",
                    heard = false,
                    readAt = it.url,
                    readAtName = it.source
                )
            }
        }.onFailure { notes.note("editorial: ${it.javaClass.simpleName}") }.getOrDefault(emptyList())
    }

    /**
     * Whose new records may appear: the acts played, and acts like the most recent
     * [SEED_ACTS] of them. No more than that, because on a cold cache each one is a
     * rate-limited lookup.
     */
    private fun seedsFrom(heard: List<PlayHistory.Heard>): List<Seed> {
        val played = heard.filter { it.artist.isNotBlank() }
        val seeds = LinkedHashMap<String, Seed>()
        for (act in played) seeds.putIfAbsent(Normalize.text(act.artist), Seed(act.artist, act.artist, true))

        val engine = similar ?: return seeds.values.toList().also {
            notes.note("seeds -> ${it.size} act(s) played; no similar-artist lookup wired in")
        }
        var widened = 0
        for (act in played.take(SEED_ACTS)) {
            // The history holds no MusicBrainz id, so in practice Deezer answers this.
            val like = runCatching { engine.forArtist(act.artist, null) }
                .onFailure { notes.note("similar(${act.artist}): ${it.javaClass.simpleName}") }
                .getOrDefault(emptyList())
            for (other in like) {
                if (other.name.isBlank()) continue
                val seed = Seed(other.name, act.artist, false)
                if (seeds.putIfAbsent(Normalize.text(other.name), seed) == null) widened++
            }
        }
        notes.note("seeds -> ${played.size} act(s) played, widened by $widened like them")
        return seeds.values.toList()
    }

    companion object {
        private const val TAG = "NewMusic"
        private const val MAX_NOTES = 20

        /** How many screens are remembered, so that going between bookmarks is quick. */
        private const val SCREENS = 12

        /** How far back a genre is searched: the second only when the first is not enough. */
        private val GENRE_WINDOWS = listOf(60L, 180L)
        private const val LISTENBRAINZ = "https://api.listenbrainz.org"

        /** How many sleeves the screen holds: three columns, four rows. */
        const val WANTED = 12

        /** How far back "new" reaches: enough for somebody who looks once a fortnight. */
        const val WINDOW_DAYS = 21

        /** How many recently played acts are widened into acts like them. */
        const val SEED_ACTS = 8

        /** How many of the leading picks may be by acts already played. */
        const val MAX_SAME_ACT = 4

        /** How long a screenful stays true. The feeds behind it are hourly. */
        const val SCREEN_TTL_MS = 60L * 60_000L
    }
}
