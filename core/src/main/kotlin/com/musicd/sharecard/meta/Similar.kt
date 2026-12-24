package com.musicd.sharecard.meta

import com.musicd.sharecard.Log
import com.musicd.sharecard.library.AttemptLog
import com.musicd.sharecard.library.Normalize
import com.musicd.sharecard.library.Once
import com.musicd.sharecard.library.atOnce
import com.musicd.sharecard.library.interleave
import com.musicd.sharecard.strOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Acts like an act, the closest first. Two services are asked and neither needs an account:
 *
 *  - ListenBrainz, by the MusicBrainz artist id: who the same people listen to.
 *  - Deezer, by the artist's name: who it files beside them.
 *
 * An act both of them name leads. Either is enough when the other does not answer.
 */
class Similar(
    private val http: OkHttpClient,
    private val userAgent: String,
    /** Only a test passes other hosts. */
    private val listenBrainz: String = LISTENBRAINZ,
    private val deezer: String = Deezer.HOST,
    /** Where answers are kept across a restart. */
    store: CacheStore = CacheStore.NONE
) {

    /** One act, and what the service that named it calls them by. */
    data class Act(val name: String, val mbid: String? = null, val deezerId: String? = null)

    /** Keeps the empty answers too: finding one out costs as much as a full one. */
    private val cache = TtlCache<String, List<Act>>(
        TTL_MS, 128,
        TtlCache.Persist(store, "similar", ::encode, ::decode)
    )

    private val notes = AttemptLog(MAX_NOTES, TAG)
    private val lbGate = RateGate(LB_INTERVAL_MS)

    /** ListenBrainz is the better for being there, and is not worth waiting long for. */
    private val impatient = http.newBuilder().callTimeout(LB_PATIENCE_MS, TimeUnit.MILLISECONDS).build()
    private val asking = Once<String, List<Act>>()

    /** The same for an act whose id is known already, or not at all. */
    fun forArtist(credit: String, mbid: String?): List<Act> = forArtist(credit) { mbid }

    /**
     * Up to [MOST] acts like the first act credited in [credit], or empty.
     *
     * Without an [mbid] ListenBrainz is not asked. Looking one up by name could find
     * another act that shares it, and every suggestion would then be about them. Finding the id
     * may take a while, and Deezer is asked meanwhile.
     */
    fun forArtist(credit: String, mbid: () -> String?): List<Act> {
        val artist = Normalize.primaryArtist(credit)
        if (artist.isBlank()) return emptyList()
        return cache.peek(key(artist)) ?: asking.get(key(artist)) {
            cache.peek(key(artist)) ?: lookUp(artist, mbid)
        }
    }

    private fun lookUp(artist: String, mbid: () -> String?): List<Act> {
        val (listenBrainz, deezer) =
            atOnce(listOf({ viaListenBrainz(artist, mbid()) }, { viaDeezer(artist) })).map { it.getOrNull() }
        val acts = together(listenBrainz.orEmpty(), deezer.orEmpty()).filter { key(it.name) != key(artist) }
        // Nobody answering is not the same as nobody being like them.
        if (acts.isNotEmpty() || deezer != null) cache.put(key(artist), acts)
        return acts
    }

    /**
     * The album of [act] most people on Deezer keep, or null. It is the one to start on when
     * nothing better is known. Its date is the edition's, so none is given.
     */
    fun bestKnownAlbum(act: Act): String? {
        val id = act.deezerId ?: return null
        return SimilarAnswers.bestKnownAlbum(askDeezer("artist/$id/albums?limit=100"))
    }

    /** One act once, under both their ids. Those both services name come first. */
    private fun together(one: List<Act>, other: List<Act>): List<Act> {
        val byName = LinkedHashMap<String, MutableList<Act>>()
        for (act in interleave(listOf(one, other))) byName.getOrPut(key(act.name)) { ArrayList() } += act
        return byName.values.sortedByDescending { it.size }.map { same ->
            val mbid = same.firstNotNullOfOrNull { it.mbid }
            Act(same.first().name, mbid, same.firstNotNullOfOrNull { it.deezerId })
        }.take(MOST)
    }

    /** The last few lookups, for /api/debug: an empty row has several causes. */
    fun attempts(): List<String> = notes.all()

    private fun key(artist: String): String = Normalize.act(artist)

    // ------------------------------------------------------- the two services

    private fun viaListenBrainz(artist: String, mbid: String?): List<Act> {
        if (mbid.isNullOrBlank()) {
            notes.note("$artist -> no MusicBrainz id, so ListenBrainz was not asked")
            return emptyList()
        }
        val url = "$listenBrainz/similar-artists/json?artist_mbids=" + urlEncode(mbid) +
            "&algorithm=" + urlEncode(ALGORITHM)
        val answer = lbGate.start { fetch(url, impatient) }
        if (!answer.ok) {
            notes.note(
                "listenbrainz($mbid) -> HTTP ${answer.status}" +
                    RefusalReason.of(answer.body, MAX_REASON) + ", so Deezer alone"
            )
            return emptyList()
        }
        val acts = SimilarAnswers.listenBrainzActs(answer.body.orEmpty())
        if (acts.isEmpty()) {
            notes.note("listenbrainz($mbid) -> answered, NOTHING USABLE IN IT")
            return emptyList()
        }
        notes.note("listenbrainz($mbid) -> ${acts.size} acts")
        return acts
    }

    /**
     * Tries the acts carrying this name, most followed first, until one of them has
     * related acts. The first row of a search is often somebody else of the same name,
     * and an empty answer about them says nothing about the act that was meant. Null when
     * Deezer could not be asked.
     */
    private fun viaDeezer(artist: String): List<Act>? {
        val search = "search/artist?limit=$SEARCH_ROWS&q=" + urlEncode(artist)
        val candidates = SimilarAnswers.deezerCandidates(askDeezer(search) ?: return null, artist)
        if (candidates.isEmpty()) {
            notes.note("deezer($artist) -> nobody on Deezer carries that name")
            return emptyList()
        }

        for (candidate in candidates.take(CANDIDATES)) {
            val related = SimilarAnswers.deezerRelated(
                askDeezer("artist/${candidate.id}/related?limit=$MOST") ?: return null
            )
            if (related.isEmpty()) continue
            notes.note(
                "deezer($artist) -> ${candidate.name} (id ${candidate.id}," +
                    " ${candidate.fans} fans) -> ${related.size} acts"
            )
            return related
        }
        notes.note("deezer($artist) -> ${candidates.size} candidate(s), none with related acts")
        return emptyList()
    }

    /** Null for no answer, which Deezer also gives as a 200 with an error in it: "Quota limit exceeded". */
    private fun askDeezer(path: String): JSONObject? =
        Deezer.gate.start { getJson("$deezer/$path") }?.takeIf { it.has("data") }

    // ---------------------------------------------------------- the requests

    /**
     * One answer. A refusal keeps the start of its body, which says what was refused,
     * so it is [ok] that tells the two apart. Status 0 means nothing answered.
     */
    private data class Answer(val status: Int, val body: String?, val ok: Boolean)

    private fun fetch(url: String, by: OkHttpClient = http): Answer {
        val request = Request.Builder().url(url).header("User-Agent", userAgent).build()
        return try {
            by.newCall(request).execute().use { response ->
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
            JSONObject().put("n", it.name).put("m", it.mbid ?: JSONObject.NULL).put("d", it.deezerId ?: JSONObject.NULL)
        }
        return JSONObject().put("like", JSONArray(rows)).toString()
    }

    /** Null for what an older version wrote, which held three acts and an album by each. */
    private fun decode(text: String): List<Act>? {
        val array = runCatching { JSONObject(text).getJSONArray("like") }.getOrNull() ?: return null
        return (0 until array.length()).mapNotNull { i ->
            val o = array.optJSONObject(i) ?: return@mapNotNull null
            Act(o.strOrNull("n") ?: return@mapNotNull null, o.strOrNull("m"), o.strOrNull("d"))
        }
    }

    companion object {
        private const val TAG = "Similar"
        private const val MAX_NOTES = 12

        const val LISTENBRAINZ = "https://labs.api.listenbrainz.org"

        /** How many acts are kept: enough to choose among, and to fill a screen from. */
        const val MOST = 24

        /**
         * The name of a ListenBrainz dataset, from the list in its own refusal of another. The
         * names change with the datasets. A wrong one is answered with a 400 whose body lists
         * the right ones, and [attempts] shows it.
         */
        const val ALGORITHM =
            "session_based_days_1800_session_300_contribution_3_threshold_10_limit_100_filter_True_skip_30"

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

        /** Seen: half a second as a rule, and now and then nearly five. */
        const val LB_PATIENCE_MS = 2_500L

        /** How many search rows to look through for the name. */
        const val SEARCH_ROWS = 10

        /** How many of those to ask for related acts. Each one is a request. */
        const val CANDIDATES = 3
    }
}
