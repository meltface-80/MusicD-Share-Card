package com.musicd.sharecard.meta

import com.musicd.sharecard.library.AttemptLog
import com.musicd.sharecard.library.Normalize
import com.musicd.sharecard.meta.PitchforkListings.Index
import com.musicd.sharecard.meta.PitchforkListings.Listed
import com.musicd.sharecard.meta.PitchforkPage.Outcome
import com.musicd.sharecard.strOrNull
import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject

/**
 * One album's Pitchfork score: the number, the Best New Music flag and the link. The
 * review itself is Pitchfork's writing and is never carried.
 *
 * There is no search to ask, so [lookUp] tries three places in turn. An old review
 * whose URL has a number in it cannot be found by any of them.
 */
class Pitchfork(
    private val http: OkHttpClient,
    private val userAgent: String,
    /** Only a test passes another host. */
    private val host: String = HOST,
    /** Where scores are kept across a restart. */
    store: CacheStore = CacheStore.NONE
) {

    data class Review(
        val url: String,
        val score: Double?,
        val isBestNewMusic: Boolean
    )

    private val gate = RateGate(INTERVAL_MS)
    private val notes = AttemptLog(MAX_NOTES, "Pitchfork")

    /** Keeps the misses too, as an empty list: finding out costs as much either way. */
    private val cache = TtlCache<String, List<Review>>(
        REVIEW_TTL_MS, 256,
        TtlCache.Persist(store, "reviews", ::encodeReviews, ::decodeReviews)
    )

    // In memory only, because these are the recent reviews and must stay fresh. One
    // fetch of each answers every album for an hour.
    private val indexCache = TtlCache<String, Index>(FEED_TTL_MS, 2)
    private val feedCache = TtlCache<String, List<Listed>>(FEED_TTL_MS, 2)

    /**
     * The score for one album. Only the first credited act is asked about, because a
     * review is not filed under "Bruce Springsteen / Scott Tibbs".
     */
    fun reviewFor(title: String, credit: String): Review? {
        val artist = Normalize.primaryArtist(credit)
        if (title.isBlank() || artist.isBlank()) return null
        if (PitchforkNames.slugify(artist).isEmpty()) return null
        if (PitchforkNames.slugify(title).isEmpty()) return null
        return cache.get(key(title, artist)) {
            listOfNotNull(lookUp(title, artist))
        }.firstOrNull()
    }

    /** What is already known, without a request. Null also when nothing was found. */
    fun cachedReviewFor(title: String, credit: String): Review? =
        cache.peek(key(title, Normalize.primaryArtist(credit)))?.firstOrNull()

    /** Whether this record has been looked up lately, whatever was found. */
    fun hasLookedUp(title: String, credit: String): Boolean =
        cache.peek(key(title, Normalize.primaryArtist(credit))) != null

    /** The last few lookups, for /api/debug. */
    fun attempts(): List<String> = notes.all()

    private fun key(title: String, artist: String): String =
        Normalize.text(title) + "||" + Normalize.text(artist)

    // ---------------------------------------------------------- the ladder

    /**
     * Each step runs only when the one before it found nothing, with the title as the
     * speaker spells it and then without an edition such as "(Deluxe Edition)":
     *
     *  1. Pitchfork's page of recent reviews, which has the score in it.
     *  2. The review page at the URL these names would make, for an older record. It
     *     often has no score when it is not a browser that asks.
     *  3. The RSS feed, for a review whose URL is not the one these names make.
     */
    private fun lookUp(title: String, artist: String): Review? {
        val stripped = Normalize.stripEdition(title).ifEmpty { title }
        val titles = listOf(title, stripped).distinct()

        val index = index()
        if (index.reviews.isEmpty()) {
            notes.note(index.why)
        } else {
            for (form in titles) fromIndex(index, form, artist)?.let { return it }
        }
        for (form in titles) fromSlug(form, artist)?.let { return it }
        return fromFeed(stripped, artist)
    }

    private fun fromIndex(index: Index, title: String, artist: String): Review? {
        val want = Normalize.text(title)
        if (want.isEmpty()) return null

        val hit = index.reviews.firstOrNull { want in PitchforkNames.titleForms(it.album) }
        if (hit == null) {
            notes.note("the index (${index.reviews.size}) has no \"$title\"")
            return null
        }
        if (hit.artist != null && !PitchforkNames.sameArtist(hit.artist, artist)) {
            notes.note("${hit.url} -> the index says that is ${hit.artist}, not this artist")
            return null
        }
        if (hit.score == null) {
            notes.note("${hit.url} -> in the index with no score")
            return null
        }
        notes.note("${hit.url} -> ${hit.score} (from the index)")
        return Review(hit.url, hit.score, hit.isBestNewMusic)
    }

    private fun fromSlug(title: String, artist: String): Review? {
        val artistSlug = PitchforkNames.slugify(artist)
        val albumSlug = PitchforkNames.slugify(title)
        if (artistSlug.isEmpty() || albumSlug.isEmpty()) return null
        val url = "$host/reviews/albums/$artistSlug-$albumSlug/"
        val html = page(url) ?: run { notes.note("$url -> not found"); return null }
        return noted(url, PitchforkPage.read(html, url, title, artist), "")
    }

    private fun fromFeed(title: String, artist: String): Review? {
        val want = Normalize.text(title)
        if (want.isEmpty()) return null
        val feed = feed()
        if (feed.isEmpty()) {
            notes.note("recent reviews: nothing to search")
            return null
        }
        val hit = feed.firstOrNull { want in PitchforkNames.titleForms(it.album) }
        if (hit == null) {
            notes.note("recent reviews (${feed.size}): no \"$title\"")
            return null
        }
        val html = page(hit.url) ?: run { notes.note("${hit.url} -> unreadable"); return null }
        // Pitchfork's own title for the album, so that taking it off the URL leaves
        // the artist to compare.
        return noted(hit.url, PitchforkPage.read(html, hit.url, hit.album, artist), " (from the feed)")
    }

    /** The review in [outcome], with a line in the diagnostics saying what it was. */
    private fun noted(url: String, outcome: Outcome, where: String): Review? = when (outcome) {
        is Outcome.Found -> {
            notes.note("$url -> ${outcome.review.score}$where")
            outcome.review
        }
        is Outcome.NoScore -> {
            notes.note("$url -> page read, NO SCORE IN IT$where")
            null
        }
        is Outcome.WrongArtist -> {
            val whose = outcome.onPage.ifEmpty { "somebody else" }
            notes.note("$url -> that is $whose, not this artist$where")
            null
        }
    }

    // -------------------------------------------------------- the requests

    private fun index(): Index = indexCache.get("reviews-index") {
        PitchforkListings.readIndex(page("$host/reviews/albums/"), host)
    }

    private fun feed(): List<Listed> = feedCache.get("album-reviews") {
        page("$host/feed/feed-album-reviews/rss")?.let(PitchforkListings::readFeed).orEmpty()
    }

    private fun page(url: String): String? = gate.run { fetchPage(http, userAgent, url, TAG) }

    // ------------------------------------------------------------- on disk

    private fun encodeReviews(reviews: List<Review>): String =
        JSONArray(
            reviews.map {
                JSONObject()
                    .put("url", it.url)
                    .put("score", it.score ?: JSONObject.NULL)
                    .put("bnm", it.isBestNewMusic)
            }
        ).toString()

    private fun decodeReviews(text: String): List<Review>? {
        val array = runCatching { JSONArray(text) }.getOrNull() ?: return null
        val out = ArrayList<Review>(array.length())
        for (i in 0 until array.length()) {
            val o = array.optJSONObject(i) ?: continue
            val url = o.strOrNull("url") ?: continue
            out += Review(
                url = url,
                score = if (o.isNull("score")) null else o.optDouble("score").takeIf { !it.isNaN() },
                isBestNewMusic = o.optBoolean("bnm")
            )
        }
        return out
    }

    companion object {
        private const val TAG = "Pitchfork"
        private const val MAX_NOTES = 12

        const val HOST = "https://pitchfork.com"

        /** A score does not move, but a record with none may get its review. */
        const val REVIEW_TTL_MS = 7L * 24 * 60 * 60 * 1000

        /** A handful of reviews come out a day, so an hour is fresh enough. */
        const val FEED_TTL_MS = 60L * 60 * 1000

        /** Pitchfork throttles, so requests go one at a time and spaced out. */
        const val INTERVAL_MS = 1500L
    }
}
