package com.musicd.sharecard.meta

import com.musicd.sharecard.Log
import com.musicd.sharecard.library.AttemptLog
import com.musicd.sharecard.library.Normalize
import com.musicd.sharecard.strOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

/**
 * Acts worth hearing next, given the one that is playing, with one record by each.
 *
 * They are acts like this act: nothing that needs no account can say which albums are
 * like this album. Two services are asked, in this order:
 *
 *  1. ListenBrainz, by the MusicBrainz artist id. It names acts by the same ids, so
 *     MusicBrainz can then name a record by each. [ALGORITHM] is a guess, so any answer
 *     that cannot be used falls through to the second.
 *  2. Deezer, by the artist's name.
 */
class Similar(
    private val http: OkHttpClient,
    private val userAgent: String,
    /** Only a test passes other hosts. */
    private val listenBrainz: String = LISTENBRAINZ,
    private val musicBrainz: String = MUSICBRAINZ,
    private val deezer: String = DEEZER,
    /** Where answers are kept across a restart. */
    store: CacheStore = CacheStore.NONE,
    /**
     * The year each album and its act first came out, or null. Deezer dates the edition it
     * sells, so its own year is never shown. Throws when nobody could be asked.
     */
    private val originalYears: (List<Pair<String, String>>) -> List<Int?> = { it.map { null } }
) {

    /** One suggestion. An act whose records could not be named has no [album]. */
    data class Act(
        val name: String,
        val mbid: String?,
        val album: String?,
        val year: Int?
    )

    /** One answer, and whether it is all there: one that is not is not remembered. */
    private class Found(val acts: List<Act>, val whole: Boolean = true)

    /** Keeps the empty answers too: finding one out costs as much as a full one. */
    private val cache = TtlCache<String, List<Act>>(
        TTL_MS, 128,
        TtlCache.Persist(store, "similar", ::encode, ::decode)
    )

    private val notes = AttemptLog(MAX_NOTES, TAG)
    private val lbGate = RateGate(LB_INTERVAL_MS)
    private val mbGate = RateGate(MB_INTERVAL_MS)
    private val dzGate = RateGate(DZ_INTERVAL_MS)

    /**
     * Up to [WANTED] acts like the first act credited in [credit], or empty.
     *
     * Without an [mbid] ListenBrainz is not asked. Looking one up by name could find
     * another act that shares it, and the whole row would then be about them.
     */
    fun forArtist(credit: String, mbid: String?): List<Act> {
        val artist = Normalize.primaryArtist(credit)
        if (artist.isBlank()) return emptyList()
        cache.peek(key(artist))?.let { return it }
        val fromListenBrainz = if (mbid.isNullOrBlank()) {
            notes.note("$artist -> no MusicBrainz id, so ListenBrainz was not asked")
            emptyList()
        } else {
            runCatching { viaListenBrainz(mbid) }.getOrElse { emptyList() }
        }
        val found = if (fromListenBrainz.isNotEmpty()) Found(fromListenBrainz)
        else dated(runCatching { viaDeezer(artist) }.getOrElse { emptyList() })
        if (found.whole) cache.put(key(artist), found.acts)
        return found.acts
    }

    /** What [forArtist] would answer without going near the network. */
    fun cachedForArtist(credit: String): List<Act>? {
        val artist = Normalize.primaryArtist(credit)
        return if (artist.isBlank()) emptyList() else cache.peek(key(artist))
    }

    /** The last few lookups, for /api/debug: an empty row has several causes. */
    fun attempts(): List<String> = notes.all()

    private fun key(artist: String): String = Normalize.text(artist)

    // ------------------------------------------------------- the two services

    private fun viaListenBrainz(mbid: String): List<Act> {
        val url = "$listenBrainz/similar-artists/json?artist_mbids=" + urlEncode(mbid) +
            "&algorithm=" + urlEncode(ALGORITHM)
        val answer = lbGate.run { fetch(url) }
        if (!answer.ok) {
            notes.note(
                "listenbrainz($mbid) -> HTTP ${answer.status}" +
                    RefusalReason.of(answer.body, MAX_REASON) + ", falling through to Deezer"
            )
            return emptyList()
        }
        val acts = SimilarAnswers.listenBrainzActs(answer.body.orEmpty())
        if (acts.isEmpty()) {
            notes.note("listenbrainz($mbid) -> answered, NOTHING USABLE IN IT, falling through")
            return emptyList()
        }
        notes.note("listenbrainz($mbid) -> ${acts.size} acts")
        return acts.map(::withMusicBrainzAlbum)
    }

    private fun withMusicBrainzAlbum(act: Act): Act {
        val id = act.mbid ?: return act
        val url = "$musicBrainz/ws/2/release-group?artist=" + urlEncode(id) +
            "&type=album&fmt=json&limit=100"
        val json = mbGate.run { getJson(url) } ?: return act
        val (title, year) = SimilarAnswers.musicBrainzAlbum(json)
        return act.copy(album = title, year = year)
    }

    /**
     * Tries the acts carrying this name, most followed first, until one of them has
     * related acts. The first row of a search is often somebody else of the same name,
     * and an empty answer about them says nothing about the act that was meant.
     */
    private fun viaDeezer(artist: String): List<Act> {
        val search = "$deezer/search/artist?limit=$SEARCH_ROWS&q=" + urlEncode(artist)
        val candidates = SimilarAnswers.deezerCandidates(dzGate.run { getJson(search) }, artist)
        if (candidates.isEmpty()) {
            notes.note("deezer($artist) -> nobody on Deezer carries that name")
            return emptyList()
        }

        for (candidate in candidates.take(CANDIDATES)) {
            val related = SimilarAnswers.deezerRelated(
                dzGate.run { getJson("$deezer/artist/${candidate.id}/related?limit=$WANTED") }
            )
            if (related.isEmpty()) continue
            notes.note(
                "deezer($artist) -> ${candidate.name} (id ${candidate.id}," +
                    " ${candidate.fans} fans) -> ${related.size} acts"
            )
            return related.map { (id, name) -> withDeezerAlbum(id, name) }
        }
        notes.note("deezer($artist) -> ${candidates.size} candidate(s), none with related acts")
        return emptyList()
    }

    private fun withDeezerAlbum(id: String, name: String): Act {
        val json = dzGate.run { getJson("$deezer/artist/$id/albums?limit=50") }
        return Act(name, null, SimilarAnswers.deezerAlbum(json), year = null)
    }

    private fun dated(acts: List<Act>): Found {
        val named = acts.filter { it.album != null }
        if (named.isEmpty()) return Found(acts)
        val years = runCatching { originalYears(named.map { it.album.orEmpty() to it.name }) }
            .onFailure { notes.note("no year for the suggestions (${it.message})") }
            .getOrNull() ?: return Found(acts, whole = false)
        val known = named.zip(years).toMap()
        return Found(acts.map { it.copy(year = known[it]) })
    }

    // ---------------------------------------------------------- the requests

    /**
     * One answer. A refusal keeps the start of its body, which says what was refused,
     * so it is [ok] that tells the two apart. Status 0 means nothing answered.
     */
    private data class Answer(val status: Int, val body: String?, val ok: Boolean)

    private fun fetch(url: String): Answer {
        val request = Request.Builder().url(url).header("User-Agent", userAgent).build()
        return try {
            http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    Log.d(TAG, "$url -> ${response.code}")
                    val why = runCatching { response.peekBody(MAX_ERROR_BYTES).string() }.getOrNull()
                    Answer(response.code, why, ok = false)
                } else {
                    Answer(response.code, response.body?.string(), ok = true)
                }
            }
        } catch (e: Exception) {
            Log.d(TAG, "$url failed: ${e.message}")
            Answer(0, null, ok = false)
        }
    }

    private fun getJson(url: String): JSONObject? {
        val answer = fetch(url)
        if (!answer.ok || answer.body == null) return null
        return runCatching { JSONObject(answer.body) }.getOrNull()
    }

    private fun urlEncode(s: String): String =
        java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    // --------------------------------------------------------------- on disk

    private fun encode(acts: List<Act>): String {
        val rows = acts.map {
            JSONObject()
                .put("n", it.name)
                .put("m", it.mbid ?: JSONObject.NULL)
                .put("a", it.album ?: JSONObject.NULL)
                .put("y", it.year ?: JSONObject.NULL)
        }
        return JSONObject().put("acts", JSONArray(rows)).toString()
    }

    /** A bare list was written when the years were Deezer's, so it is asked for again. */
    private fun decode(text: String): List<Act>? {
        val array = runCatching { JSONObject(text).getJSONArray("acts") }.getOrNull() ?: return null
        return (0 until array.length()).mapNotNull { i ->
            val o = array.optJSONObject(i) ?: return@mapNotNull null
            val name = o.strOrNull("n") ?: return@mapNotNull null
            Act(name, o.strOrNull("m"), o.strOrNull("a"), o.optInt("y", 0).takeIf { it > 0 })
        }
    }

    companion object {
        private const val TAG = "Similar"
        private const val MAX_NOTES = 12

        const val LISTENBRAINZ = "https://labs.api.listenbrainz.org"
        const val MUSICBRAINZ = "https://musicbrainz.org"
        const val DEEZER = "https://api.deezer.com"

        /** How many acts the row shows, which keeps the page to one screen. */
        const val WANTED = 3

        /**
         * The name of a ListenBrainz dataset, and known to be wrong: it is answered
         * with a 400. The names change with the datasets, and the right one is whatever
         * that answer's body lists, which [attempts] shows.
         */
        const val ALGORITHM =
            "session_based_days_7500_session_300_contribution_5_threshold_15_limit_50_skip_30"

        /** How much of a refusal's body to read. An error page can be large. */
        const val MAX_ERROR_BYTES = 2048L

        /**
         * How much of a refusal's reason goes in the diagnostics: enough for the list
         * of accepted values ListenBrainz gives, and not only for its heading.
         */
        const val MAX_REASON = 500

        /** Who sounds like whom does not change in a week. */
        const val TTL_MS = 7L * 24 * 60 * 60 * 1000

        const val LB_INTERVAL_MS = 250L

        /** MusicBrainz allows one request a second and enforces it. */
        const val MB_INTERVAL_MS = 1100L
        const val DZ_INTERVAL_MS = 250L

        /** How many search rows to look through for the name. */
        const val SEARCH_ROWS = 10

        /** How many of those to ask for related acts. Each one is a request. */
        const val CANDIDATES = 3
    }
}
