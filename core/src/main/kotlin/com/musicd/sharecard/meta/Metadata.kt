package com.musicd.sharecard.meta

import com.musicd.sharecard.str
import com.musicd.sharecard.strOrNull
import com.musicd.sharecard.Log
import com.musicd.sharecard.library.Normalize
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/**
 * The facts the card carries that a Sonos player does not know.
 *
 * A player answers with what its source handed it — a title, an artist, an
 * album and a cover — and nothing else. No release year and no words. Both
 * come from outside, and both sources here need no API key and no account:
 *
 *   - release date, from MusicBrainz
 *   - album blurb, from Wikipedia
 *
 * Ported from MusicD Remote Lite, where this same pair feeds the same card.
 * The artist biography it also fetches is kept because the lookup is one
 * request either way, but the card never draws it: this is a card about a
 * record.
 */
class Metadata(
    private val http: OkHttpClient,
    private val userAgent: String,
    /** Where an answer is written down so the next play does not pay for it. */
    private val store: CacheStore = CacheStore.NONE,
    /**
     * THE TWO HOSTS, INJECTED, AND ONLY A TEST EVER PASSES THEM.
     *
     * Both answer 403 to the CONNECT from the working environment this app is
     * written in, so the REQUEST THIS APP BUILDS is the part most likely to be
     * wrong and the part nothing could look at. Same seam [com.musicd.sharecard
     * .lms.LmsSource] takes for discovery, for the same reason: a test should
     * not need a socket to somebody else's server to check the question.
     */
    private val musicBrainzBase: String = "https://musicbrainz.org",
    private val wikipediaBase: String = "https://en.wikipedia.org"
) {

    private companion object {
        const val TAG = "Meta"
        const val CACHE_MS = 7L * 24 * 60 * 60 * 1000

        /**
         * MusicBrainz asks for at most one request per second from a single
         * client, and enforces it. Wikipedia is more relaxed but gets the same
         * courtesy.
         */
        const val MB_INTERVAL_MS = 1100L
        const val MB_TRIES = 3

        /** Enough to cover a card and the one before it, and no more. */
        const val MAX_NOTES = 24

        /**
         * WHAT IS ON DISK, AND WHETHER IT IS STILL WORTH ANYTHING. Bumped when
         * a stored answer would be WRONG rather than merely thin — see
         * [decodeExtras]. A field that is simply absent does not need this;
         * `artistMbid` decodes to null and costs one search to fill.
         *
         * 3 IS THE EXCEPTION. An entry holding only a year is thin and not
         * wrong, but the day was the thing reported missing, and it would have
         * stayed missing for a week on every record already played.
         */
        const val EXTRAS_SHAPE = 3

        /** Every group a title shares, the single and the live record included. */
        const val GROUPS = 25
        const val WIKI_INTERVAL_MS = 200L
    }

    /**
     * THE ONE WORTH KEEPING ACROSS A RESTART. Filling this costs five requests
     * to two outside hosts behind a rate gate — seconds, with a spinner in
     * front of somebody — and the answer for a record released in 1977 does not
     * change. A miss is written down too: "MusicBrainz has never heard of it"
     * is an answer, and re-asking for it on every play is the same seconds.
     */
    private val cache = TtlCache<String, AlbumExtras>(
        CACHE_MS, 512,
        TtlCache.Persist(store, "extras", ::encodeExtras, ::decodeExtras)
    )
    private val mbGate = RateGate(MB_INTERVAL_MS)
    private val wikiGate = RateGate(WIKI_INTERVAL_MS)

    /**
     * [image] is the article's lead thumbnail, which the artist view draws as a
     * round portrait. Absent for most album articles and plenty of artists.
     */
    data class Bio(
        val description: String,
        val source: String,
        val url: String?,
        val image: String? = null
    )

    /**
     * [artistMbid] is MusicBrainz's id for the act, and it is FREE: the release
     * search that finds the year already answers with the artist credited on
     * every match, and this used to read the date and throw the rest away. It
     * is what the similar-artist lookup is keyed on, so having it here is the
     * difference between that costing nothing and costing a search of its own.
     */
    data class AlbumExtras(
        /** As precisely as it is known: "1991-09-23", "1991-09" or "1991". */
        val released: String?,
        val album: Bio?,
        val artist: Bio?,
        val artistMbid: String? = null
    ) {
        val year: Int? get() = released?.take(4)?.toIntOrNull()
    }

    /**
     * [credit] is what the speaker said; the lookups ask about its FIRST ACT.
     * A Roon card credited "Bruce Springsteen / Scott Tibbs" (an arranger)
     * asked MusicBrainz for an act by that name, needed that whole run of
     * words in the Wikipedia article, and so drew no year and no blurb — the
     * rule the links row got after the Stan Getz credit, never applied here.
     * See [Normalize.primaryArtist] and `CreditedActTest`.
     */
    fun extras(title: String, credit: String): AlbumExtras {
        val artist = Normalize.primaryArtist(credit)
        val key = cacheKey(title, artist) ?: return AlbumExtras(null, null, null)
        cache.peek(key)?.let { return it }

        var answered = true
        fun <T> part(ask: () -> T?): T? = try {
            ask()
        } catch (e: NoAnswer) {
            answered = false
            null
        } catch (t: Throwable) {
            null
        }

        val release = part { musicBrainzRelease(title, artist) }
        val extras = AlbumExtras(
            released = release?.released,
            album = part { wikipediaAlbum(title, artist) },
            artist = part { wikipediaArtist(artist, title) },
            artistMbid = release?.artistMbid
        )
        // A host that did not answer has not said there is nothing. Kept, one
        // busy moment or one tunnel was a record with no date for a week.
        if (answered) cache.put(key, extras)
        return extras
    }

    /**
     * What [extras] would answer without going near the network, or null when
     * this album has not been looked up recently enough to say. A name with
     * nothing in it answers empty rather than null: there is nothing to find,
     * as opposed to nothing found yet.
     *
     * The card is the only caller, and it is holding a spinner in front of
     * somebody while it waits, where [extras] is five sequential requests to
     * two outside hosts behind a rate gate. "What do we already know" is a
     * different question from "go and find out", and only the second one is
     * worth seconds — so the card draws on the cached answer and redraws if
     * the slow one turns up while it is still on screen.
     */
    fun cachedExtras(title: String, credit: String): AlbumExtras? {
        val key = cacheKey(title, Normalize.primaryArtist(credit)) ?: return AlbumExtras(null, null, null)
        return cache.peek(key)
    }

    /** Null when there is not enough of a name here to key anything on. */
    private fun cacheKey(title: String, artist: String): String? =
        (Normalize.text(title) + "||" + Normalize.text(artist)).takeIf { it != "||" }

    // ---------------------------------------------------------- MusicBrainz

    /** MusicBrainz's Lucene syntax needs quotes escaped, not stripped. */
    private fun mbQuote(s: String): String = s.replace("\"", "\\\"")

    /** What one MusicBrainz release search is worth, which is two things. */
    data class Release(val released: String?, val artistMbid: String?) {
        val year: Int? get() = released?.take(4)?.toIntOrNull()
    }

    fun musicBrainzYear(title: String, artist: String): Int? =
        musicBrainzRelease(title, artist).year

    /**
     * THE RECORD FIRST, ITS PRESSINGS ONLY IF THAT FAILS.
     *
     * A RELEASE search answers with pressings — every CD, LP and remaster — and
     * this took the earliest of the first five that came back. Five is nothing
     * for a record reissued over fifty years, and the search is ordered by text
     * relevance rather than by date: every pressing of one album scores the
     * same, so which five arrive is arbitrary and the original is routinely not
     * among them. Reported with a photograph of Big Star's "#1 Record", a 1972
     * record, drawn as **RELEASED 2003**.
     *
     * A RELEASE GROUP is the record itself, and `first-release-date` is
     * MusicBrainz's own answer to this exact question. No window and no
     * arithmetic over pressings.
     *
     * THE OLD QUESTION IS KEPT BEHIND IT, because the shape of a release-group
     * SEARCH result is documented rather than observed — musicbrainz.org
     * answers 403 to the CONNECT from where this was written, so nothing here
     * could confirm that `first-release-date` is carried on a search hit as
     * well as on a lookup. If it is not, this costs one extra request and the
     * card is exactly as well off as it was before; [attempts] says which of
     * the two answered, so one reading of /api/debug settles it.
     *
     * THE GROUP IS ASKED FOR BY ITS PLAIN NAME. Streaming services sell the
     * remaster and say so in the title, and the record is not filed under that,
     * so "(Deluxe Edition)" on the end found no group at all. The pressings
     * keep the full title, because a pressing really is called that.
     */
    fun musicBrainzRelease(title: String, artist: String): Release {
        if (title.isBlank()) return Release(null, null)
        val group = releaseGroupSearch(Normalize.stripEdition(title), artist)
        if (group.released != null && group.artistMbid != null) return group
        val pressings = pressingSearch(title, artist)
        return Release(
            group.released ?: pressings.released,
            group.artistMbid ?: pressings.artistMbid
        )
    }

    /** Asked again when it says it is busy, which it does several times an hour. */
    private fun askMusicBrainz(url: String): JSONObject? {
        repeat(MB_TRIES - 1) {
            try {
                return mbGate.run { getJson(url) }
            } catch (e: Busy) {
                note("musicbrainz: busy, asking again")
            }
        }
        return mbGate.run { getJson(url) }
    }

    private fun releaseGroupSearch(title: String, artist: String): Release {
        val query = buildString {
            append("releasegroup:\"").append(mbQuote(title)).append('"')
            if (artist.isNotBlank()) append(" AND artist:\"").append(mbQuote(artist)).append('"')
        }
        val url = "$musicBrainzBase/ws/2/release-group/?query=" +
            urlEncode(query) + "&fmt=json&limit=$GROUPS"
        val json = askMusicBrainz(url) ?: return Release(null, null)
        val found = readReleaseGroups(json, title, artist)
        note(
            if (found.released != null)
                "musicbrainz: \"$title\" first released ${found.released} (release group)"
            else "musicbrainz: no release group dated \"$title\" by ${artist.ifBlank { "anyone" }}"
        )
        return found
    }

    private fun pressingSearch(title: String, artist: String): Release {
        val query = buildString {
            append("release:\"").append(mbQuote(title)).append('"')
            if (artist.isNotBlank()) append(" AND artist:\"").append(mbQuote(artist)).append('"')
        }
        val url = "$musicBrainzBase/ws/2/release/?query=" +
            urlEncode(query) + "&fmt=json&limit=5"
        val json = askMusicBrainz(url) ?: return Release(null, null)
        val found = readReleases(json, artist)
        note(
            if (found.released != null)
                "musicbrainz: fell back to pressings for \"$title\" -> ${found.released}, a year only"
            else "musicbrainz: nothing found for \"$title\""
        )
        return found
    }

    /**
     * The release groups a search came back with, and which of them is the
     * record that is playing.
     *
     * Split out for [readReleases]' reason: the shape of this response is the
     * part that can quietly change, not the fetch.
     *
     * THE FIRST ROW IS NOT TAKEN ON TRUST — the same rule [QobuzAlbum.pick] and
     * the Deezer artist search are written from. MusicBrainz orders by text
     * relevance, and a phrase search for "#1 Record" also matches the "#1
     * Record / Radio City" twofer, which is a different record with a different
     * date. The title has to overlap before its date is believed.
     *
     * THE RECORD OF EXACTLY THIS NAME FIRST, AND AN ALBUM BEFORE A SINGLE. A
     * title track shares its album's name and comes out weeks earlier, and a
     * live or expanded record begins with it. While only the year was drawn the
     * two usually agreed and nothing showed; a day gives the wrong one away.
     * It is a PREFERENCE and not a filter, because a single is sometimes all
     * there is. Beyond that MusicBrainz's own order stands.
     */
    internal fun readReleaseGroups(json: JSONObject, title: String, artist: String): Release {
        val groups = json.optJSONArray("release-groups") ?: return Release(null, null)
        val wanted = Normalize.text(title)
        val matches = (0 until groups.length()).mapNotNull { groups.optJSONObject(it) }
            // Below ~70 the match is a different record that shares a word.
            .filter { it.optInt("score", 0) >= 70 }
            .filter { Normalize.namesOverlap(it.str("title"), title) }
            .sortedWith(
                compareByDescending<JSONObject> { Normalize.text(it.str("title")) == wanted }
                    .thenByDescending { it.str("primary-type").equals("Album", ignoreCase = true) }
            )
        return Release(
            matches.firstNotNullOfOrNull { dateOf(it.str("first-release-date")) },
            matches.firstNotNullOfOrNull { artistMbidOf(it, artist) }
        )
    }

    /**
     * Split out so it can be tested without MusicBrainz being up — the shape
     * of this response is the part that can quietly change, not the fetch.
     */
    internal fun readReleases(json: JSONObject, artist: String): Release {
        val releases = json.optJSONArray("releases") ?: return Release(null, null)

        // The earliest dated release is the release YEAR; a later reissue is a
        // different pressing of the same record, not a different album.
        //
        // AND ONLY THE YEAR, though every one of these carries a day. It is
        // the day THAT pressing came out, picked from an arbitrary five.
        var best = Int.MAX_VALUE
        var mbid: String? = null
        for (i in 0 until releases.length()) {
            val r = releases.optJSONObject(i) ?: continue
            // Below ~70 the match is a different record that shares a word.
            if (r.optInt("score", 0) < 70) continue
            val year = yearOf(r.str("date"))
            if (year != null && year < best) best = year
            // The FIRST credited act on the best-scoring match whose name we
            // recognise. Taking it off any match would hand back the featured
            // guest on a compilation, and taking it without the name check
            // would hand back whoever MusicBrainz scored highest for a title
            // two records share.
            if (mbid == null) mbid = artistMbidOf(r, artist)
        }
        return Release(best.takeIf { it != Int.MAX_VALUE }?.toString(), mbid)
    }

    /**
     * The credited artist's MusicBrainz id, but only when it is the artist the
     * speaker named. A wrong id here is worse than none: it seeds a row of
     * "similar artists" for somebody else entirely, and nothing downstream
     * could tell.
     */
    private fun artistMbidOf(release: JSONObject, artist: String): String? {
        val credits = release.optJSONArray("artist-credit") ?: return null
        for (i in 0 until credits.length()) {
            val act = credits.optJSONObject(i)?.optJSONObject("artist") ?: continue
            val id = act.strOrNull("id") ?: continue
            if (artist.isBlank() || Normalize.namesOverlap(act.str("name"), artist)) return id
        }
        return null
    }

    private fun yearOf(date: String?): Int? {
        if (date.isNullOrBlank()) return null
        val y = date.take(4).toIntOrNull() ?: return null
        return if (y in 1880..2100) y else null
    }

    /**
     * MusicBrainz's date, as far as it holds up: "1991-09-23", "1991-09" or
     * "1991". It knows some records only to the month or the year, and a part
     * that is not a date ends it there rather than costing the parts before it.
     */
    private fun dateOf(raw: String?): String? {
        val year = yearOf(raw) ?: return null
        val parts = raw.orEmpty().trim().split("-")
        val month = parts.getOrNull(1)?.toIntOrNull()?.takeIf { it in 1..12 } ?: return "$year"
        val upToMonth = "$year-" + month.toString().padStart(2, '0')
        val day = parts.getOrNull(2)?.toIntOrNull()?.takeIf { it in 1..31 } ?: return upToMonth
        return "$upToMonth-" + day.toString().padStart(2, '0')
    }

    // ------------------------------------------------------------ Wikipedia

    private fun wikiSearch(query: String, limit: Int = 5): List<String> {
        val url = "$wikipediaBase/w/api.php?action=query&list=search&srsearch=" +
            urlEncode(query) + "&srlimit=$limit&format=json"
        val json = wikiGate.run { getJson(url) } ?: return emptyList()
        val hits = json.optJSONObject("query")?.optJSONArray("search") ?: return emptyList()
        return (0 until hits.length()).mapNotNull { hits.optJSONObject(it)?.str("title") }
            .filter { it.isNotEmpty() }
    }

    /** An article summary: the lead paragraph and, when it has one, a portrait. */
    private data class Summary(val extract: String, val image: String?)

    private fun wikiSummary(pageTitle: String): Summary? {
        val url = "$wikipediaBase/api/rest_v1/page/summary/" +
            urlEncode(pageTitle.replace(' ', '_'))
        val json = wikiGate.run { getJson(url) } ?: return null
        if (json.str("type") == "disambiguation") return null
        val extract = json.str("extract").takeIf { it.length > 40 } ?: return null
        // The thumbnail is a few hundred pixels wide; originalimage can be a
        // multi-megabyte scan, which is not what a 96px avatar wants.
        val image = json.optJSONObject("thumbnail")?.strOrNull("source")
        return Summary(extract, image)
    }

    /**
     * EVERY STEP SAYS WHY IT STOPPED, AND UNTIL NOW NONE OF THEM DID.
     *
     * Reported as "generally review retrieval is poor", with Big Star's "#1
     * Record" as the example: no blurb, no Wikipedia chip, and nothing
     * anywhere to say whether Wikipedia had never heard of the record, had
     * been asked the wrong question, or had answered with an article this
     * guard then refused. Those are three different fixes and they are the
     * same silence from outside — which is the `Pitchfork.Outcome` lesson,
     * repeated in the one lookup it had not reached.
     *
     * So the search, the candidates it came back with and the reason each was
     * turned down all land in [attempts], and /api/debug draws them.
     */
    fun wikipediaAlbum(title: String, artist: String): Bio? {
        if (title.isBlank()) return null
        val query = "$title $artist album"
        val candidates = wikiSearch(query)
        if (candidates.isEmpty()) {
            note("wikipedia: \"$query\" -> nothing came back")
            return null
        }
        for (page in candidates) {
            // Cheap half of [albumArticleFits], applied first only so a page
            // that cannot be the record costs no summary request.
            if (!Normalize.namesOverlap(page, title)) continue
            val summary = wikiSummary(page) ?: run {
                note("wikipedia: \"$page\" has no readable summary")
                null
            } ?: continue
            if (!albumArticleFits(page, summary.extract, title, artist)) {
                note("wikipedia: \"$page\" never names ${artist.ifBlank { "the artist" }}")
                continue
            }
            note("wikipedia: \"$title\" -> $page")
            return Bio(summary.extract, "Wikipedia", "$wikipediaBase/wiki/" +
                urlEncode(page.replace(' ', '_')), summary.image)
        }
        // NAMING THE ROWS, NOT JUST THE COUNT. "not in Wikipedia" and "it is
        // right there and the title match refused it" are the same sentence
        // from outside, and they are the two halves the #1 Record report could
        // not be told apart by.
        note("wikipedia: no article matched \"$title\" in ${candidates.joinToString(", ")}")
        return null
    }

    /**
     * [albumTitle] is not decoration — it is what tells two acts of the same
     * name apart. The upstream UI dropped its artist bio precisely because the
     * lookup "was prone to returning wrong articles for less-famous artists",
     * and the album the user is actually looking at is the strongest available
     * disambiguator, so the search leads with it when there is one.
     */
    fun wikipediaArtist(artist: String, albumTitle: String): Bio? {
        if (artist.isBlank()) return null
        val queries = if (albumTitle.isBlank()) listOf("$artist band musician")
        else listOf("$artist $albumTitle album", "$artist band musician")
        for (query in queries) {
            for (page in wikiSearch(query)) {
                // "The Who" vs "The Guess Who" is exactly the mismatch this
                // rejects: matching on a first token alone puts a stranger's
                // biography on the page. Fail safe — drop the bio rather than
                // show the wrong one.
                if (!Normalize.namesOverlap(page, artist)) continue
                val summary = wikiSummary(page) ?: continue
                return Bio(summary.extract, "Wikipedia", "$wikipediaBase/wiki/" +
                    urlEncode(page.replace(' ', '_')), summary.image)
            }
        }
        return null
    }

    // ------------------------------------------------------------- plumbing

    /** The host could not be asked, as opposed to having nothing to say. */
    private open class NoAnswer(why: String) : java.io.IOException(why)

    /** And said it was busy, which is worth asking again. */
    private class Busy(why: String) : NoAnswer(why)

    /** Null when the host answered and there is nothing there. Throws [NoAnswer]. */
    private fun getJson(url: String): JSONObject? {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent)
            .header("Accept", "application/json")
            .build()
        try {
            http.newCall(request).execute().use { response ->
                if (response.code == 429 || response.code >= 500) throw Busy("HTTP ${response.code}")
                if (!response.isSuccessful) return null
                return response.body?.string()?.takeIf { it.isNotEmpty() }?.let { JSONObject(it) }
            }
        } catch (e: Exception) {
            note("${request.url.host}: no answer (${e.message})")
            throw e as? NoAnswer ?: NoAnswer(e.message.orEmpty())
        }
    }

    private fun urlEncode(s: String): String =
        java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    // --------------------------------------------------------- what happened

    /**
     * The last few lookups, for /api/debug. A missing blurb and a wrong year
     * are both silent on the card, and both were reported as exactly that.
     *
     * The lines name their source — "musicbrainz:" or "wikipedia:" — because
     * they share a section with Pitchfork's, and "nothing found" is the same
     * sentence from three services with the fix in three different files. Same
     * rule the Roon and Lyrion queue attempts already follow.
     */
    fun attempts(): List<String> = synchronized(notes) { notes.toList() }

    private fun note(line: String) {
        synchronized(notes) {
            notes += line
            while (notes.size > MAX_NOTES) notes.removeAt(0)
        }
    }

    private val notes = ArrayList<String>()

    // --------------------------------------------------------------- on disk

    /**
     * An album's extras as one line of JSON.
     *
     * Only what the card draws is kept — the date, the album blurb and where it
     * came from. The artist Bio and the lead images are not written: nothing
     * draws them here, and a cache file is not a place to accumulate things
     * nobody reads.
     */
    private fun encodeExtras(extras: AlbumExtras): String = JSONObject()
        .put("v", EXTRAS_SHAPE)
        .put("date", extras.released ?: JSONObject.NULL)
        .put("bio", extras.album?.description ?: JSONObject.NULL)
        .put("src", extras.album?.source ?: JSONObject.NULL)
        .put("url", extras.album?.url ?: JSONObject.NULL)
        .put("amb", extras.artistMbid ?: JSONObject.NULL)
        .toString()

    private fun decodeExtras(text: String): AlbumExtras? {
        val json = runCatching { JSONObject(text) }.getOrNull() ?: return null
        // A YEAR WORKED OUT THE OLD WAY IS NOT WORTH KEEPING, and every entry
        // on every disk was. Shape 1 dated a record by the earliest of the
        // first five PRESSINGS a search happened to return, which is how a
        // 1972 album came out as 2003 — so an entry that does not say which
        // shape it is, is read as no entry at all and looked up again. It is
        // then overwritten in place, which is why this is a version marker
        // rather than a new namespace: a renamed shelf would leave the old
        // file sitting in the data directory for ever, unread.
        if (json.optInt("v", 1) < EXTRAS_SHAPE) return null
        val description = json.strOrNull("bio")
        return AlbumExtras(
            released = json.strOrNull("date"),
            album = description?.let {
                Bio(it, json.str("src"), json.strOrNull("url"))
            },
            artist = null,
            // Absent from every entry written before the similar-artist
            // lookup existed, which decodes to null and costs one search to
            // fill again. A shelf that fails to load is the one thing a cache
            // may never do.
            artistMbid = json.strOrNull("amb")
        )
    }
}

/**
 * Is this Wikipedia article about THIS record, by THIS act.
 *
 * THE PAGE TITLE ALONE WAS THE WHOLE GUARD, AND THE PAGE TITLE IS THE HALF
 * THAT CANNOT ANSWER THE QUESTION. "Cult" by To/Die/For drew the blurb for
 * "Cult of Static" — a Static-X record — because [Normalize.namesOverlap]
 * anchors at the front and deliberately accepts a name qualified on the
 * RIGHT, which is the same rule that makes "Spiderland" match "Spiderland
 * (Slint album)" and is wanted there. The artist was used to build the search
 * QUERY and then never checked against the answer, so Wikipedia's own ranking
 * was the only thing deciding, and it put a stranger's record on the card in
 * confident prose. Reported from the field as the wrong blurb.
 *
 * An album page rarely names the artist in its TITLE and almost always does
 * in its first sentence — "…is the sixth studio album by American industrial
 * metal band Static-X" — so the extract is what gets read, with the title
 * taken as well for the "(To/Die/For album)" shape. A spelling the article
 * does not carry costs the blurb, which is this app's standing trade: a
 * missing blurb is honest and a confident wrong one is not.
 *
 * What it CANNOT do is tell "Eagles" from "Eagles of Death Metal" — the
 * article for either names a run of words the other is inside — and
 * [AlbumArticleTest] asserts that limit rather than pretending otherwise.
 */
internal fun albumArticleFits(
    page: String,
    extract: String,
    title: String,
    artist: String
): Boolean {
    if (!Normalize.namesOverlap(page, title)) return false
    // The speaker named no artist, so there is nothing to disagree with. The
    // title match is all this can ever be, exactly as it was before.
    if (artist.isBlank()) return true
    return Normalize.mentions(extract, artist) || Normalize.mentions(page, artist)
}
