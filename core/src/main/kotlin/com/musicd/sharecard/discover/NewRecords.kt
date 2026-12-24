package com.musicd.sharecard.discover

import com.musicd.sharecard.library.AttemptLog
import com.musicd.sharecard.library.Normalize
import com.musicd.sharecard.library.atOnce
import com.musicd.sharecard.meta.Deezer
import com.musicd.sharecard.meta.Similar
import com.musicd.sharecard.meta.TtlCache

/** What has just come out, or has just been written about, from each place that says so. */
internal class NewRecords(
    private val fetch: NotedFetch,
    private val editorial: Editorial?,
    private val similar: Similar?,
    private val notes: AttemptLog,
    private val today: () -> String
) {

    /** The window is the same for everybody, and a good deal to send and to read. */
    private val window = TtlCache<String, List<FreshReleases.Release>>(WINDOW_TTL_MS, 1)

    /**
     * New albums by the acts in [heard] and by acts like them. ListenBrainz sends the whole
     * window at once, so matching it here is far cheaper than asking about each act.
     */
    fun byActsLike(heard: List<PlayHistory.Heard>): List<NewMusic.Pick> {
        var releases = emptyList<FreshReleases.Release>()
        var seeds = emptyList<NewMusic.Seed>()
        atOnce(listOf({ releases = releases() }, { seeds = seedsFrom(heard) })).forEach { it.getOrThrow() }
        return albumsOf("listenbrainz") { refused -> FreshReleases.by(seeds, releases, refused) }
    }

    private fun releases(): List<FreshReleases.Release> {
        val day = today()
        window.peek(day)?.let { return it }
        val url = "$LISTENBRAINZ/1/explore/fresh-releases/?release_date=$day&days=$WINDOW_DAYS&past=true&future=false"
        val body = fetch.text(url)
            ?: run { notes.note("listenbrainz: no answer"); return emptyList() }
        return runCatching { FreshReleases.read(body) }
            .onFailure { notes.note("listenbrainz: unreadable answer (${it.javaClass.simpleName})") }
            .getOrDefault(emptyList())
            .also { if (it.isNotEmpty()) window.put(day, it) }
    }

    /** What the press has been reviewing. */
    fun reviewed(): List<NewMusic.Pick> {
        val source = editorial ?: return emptyList()
        return runCatching {
            source.recent().map {
                NewMusic.Pick(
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

    /** Deezer's new releases, the same for everybody. It has been seen to answer with none. */
    fun forEverybody(): List<NewMusic.Pick> {
        val body = fetch.text("${Deezer.HOST}/editorial/0/releases?limit=${NewMusic.WANTED}")
            ?: run { notes.note("deezer: no answer"); return emptyList() }
        return albumsOf("deezer") { refused -> DeezerAlbums.parseReleases(body, refused) }
    }

    /** Reads one answer, saying what was unreadable or left out for not being an album. */
    private fun albumsOf(source: String, read: (MutableMap<String, Int>) -> List<NewMusic.Pick>): List<NewMusic.Pick> {
        val refused = LinkedHashMap<String, Int>()
        val picks = runCatching { read(refused) }
            .onFailure { notes.note("$source: unreadable answer (${it.javaClass.simpleName})") }
            .getOrDefault(emptyList())
        if (refused.isNotEmpty()) {
            notes.note("$source: albums only, so " + AlbumsOnly.tally(refused) + " left out")
        }
        return picks
    }

    /**
     * Whose new records may appear: the acts played, and acts like the most recent
     * [SEED_ACTS] of them. No more than that, because on a cold cache each one is a
     * rate-limited lookup.
     */
    private fun seedsFrom(heard: List<PlayHistory.Heard>): List<NewMusic.Seed> {
        val played = heard.filter { it.artist.isNotBlank() }
        val seeds = LinkedHashMap<String, NewMusic.Seed>()
        for (act in played) seeds.putIfAbsent(Normalize.act(act.artist), NewMusic.Seed(act.artist, act.artist, true))

        val engine = similar ?: return seeds.values.toList().also {
            notes.note("seeds -> ${it.size} act(s) played; no similar-artist lookup wired in")
        }
        var widened = 0
        // The history holds no MusicBrainz id, so in practice Deezer answers this.
        val asked = played.take(SEED_ACTS)
        val like = atOnce(asked.map { act -> { engine.forArtist(act.artist, null) } })
        for ((act, found) in asked.zip(like)) {
            found.onFailure { notes.note("similar(${act.artist}): ${it.javaClass.simpleName}") }
            for (other in found.getOrDefault(emptyList()).take(LIKE_EACH)) {
                if (other.name.isBlank()) continue
                val seed = NewMusic.Seed(other.name, act.artist, false)
                if (seeds.putIfAbsent(Normalize.act(other.name), seed) == null) widened++
            }
        }
        notes.note("seeds -> ${played.size} act(s) played, widened by $widened like them")
        return seeds.values.toList()
    }

    private companion object {
        const val LISTENBRAINZ = "https://api.listenbrainz.org"

        /** How far back "new" reaches: enough for somebody who looks once a fortnight. */
        const val WINDOW_DAYS = 21

        /** It grows by the hour at most. */
        const val WINDOW_TTL_MS = 60L * 60_000L

        /** How many recently played acts are widened into acts like them, and into how many. */
        const val SEED_ACTS = 8
        const val LIKE_EACH = 6
    }
}
