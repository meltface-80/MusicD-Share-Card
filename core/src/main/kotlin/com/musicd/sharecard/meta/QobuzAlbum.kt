package com.musicd.sharecard.meta

import com.musicd.sharecard.library.Normalize
import okhttp3.OkHttpClient
import java.util.Locale

/**
 * The Qobuz album id for the record on the card, so the link opens the Qobuz app on it.
 *
 * Only an id can do that. The app takes every link to open.qobuz.com and to
 * play.qobuz.com, and has a screen for an album, artist, track or playlist id but none
 * for a search, so a search link there opens it on its home screen. [StreamingLinks]
 * holds the search link that is used until an id is found.
 *
 * The id is read off Qobuz's public search page, which needs no account.
 */
class QobuzAlbum(
    private val http: OkHttpClient,
    private val userAgent: String,
    /** Where ids are kept across a restart. */
    store: CacheStore = CacheStore.NONE
) {

    private val gate = RateGate(INTERVAL_MS)

    /** Keeps the misses too, as the empty string. */
    private val cache = TtlCache<String, String>(
        TTL_MS, 200, TtlCache.Persist(store, "qobuz", { it }, { it })
    )

    /** The link to [album] by [artist], or null when Qobuz has nothing that is clearly it. */
    fun deepLink(artist: String?, album: String?, locale: Locale = Locale.getDefault()): String? {
        if (album.isNullOrBlank()) return null
        val storefront = StreamingLinks.storefront(locale)
        val id = cache.get(key(storefront, artist, album)) { resolve(storefront, artist, album) ?: "" }
        return if (id.isEmpty()) null else OPEN + id
    }

    /** What has already been looked up, for a page that must not wait. */
    fun cachedDeepLink(artist: String?, album: String?, locale: Locale = Locale.getDefault()): String? {
        if (album.isNullOrBlank()) return null
        return cache.peek(key(StreamingLinks.storefront(locale), artist, album))
            ?.takeIf { it.isNotEmpty() }
            ?.let { OPEN + it }
    }

    private fun key(storefront: String, artist: String?, album: String): String =
        "$storefront|${artist.orEmpty()}|$album"

    private fun resolve(storefront: String, artist: String?, album: String): String? {
        val query = StreamingLinks.searchQuery(artist, album) ?: return null
        val url = "https://www.qobuz.com/$storefront/search/albums/$query"
        val html = gate.run { fetchPage(http, userAgent, url, TAG) } ?: return null
        return pick(html, storefront, artist, album)
    }

    /**
     * The id of the result that is clearly the record asked for, or null.
     *
     * Qobuz answers a search it cannot place with its nearest guess, so the first
     * result is never taken on trust: a wrong album is worse than a search page. An
     * address holds "<album>-<artist>", and a result with exactly that wins wherever it
     * is in the list. Failing that, one that starts with the album and mentions the
     * artist will do, which is how a remaster or a deluxe edition is filed.
     */
    internal fun pick(html: String, store: String, artist: String?, album: String): String? {
        val wantAlbum = canon(album)
        if (wantAlbum.isEmpty()) return null
        val wantArtist = canon(artist.orEmpty())
        val exact = wantAlbum + wantArtist

        var loose: String? = null
        for (m in HREF.findAll(html)) {
            if (m.groupValues[1] != store) continue
            val slug = canon(m.groupValues[2])
            val id = m.groupValues[3]
            if (slug == exact) return id
            if (loose == null && slug.startsWith(wantAlbum) && slug.contains(wantArtist)) {
                loose = id
            }
        }
        return loose
    }

    /**
     * Letters and digits only. Qobuz drops some punctuation and makes a separator of
     * other, so the two sides agree only once every separator is gone.
     */
    private fun canon(s: String): String = Normalize.text(s).replace(" ", "")

    companion object {
        private const val TAG = "QobuzAlbum"

        /** The host whose links open the app. */
        const val OPEN = "https://open.qobuz.com/album/"

        /** The Qobuz app on Android, so an intent can be sent to it and nobody else. */
        const val APP_PACKAGE = "com.qobuz.music"

        /**
         * The same album as a `qobuzapp://` link, or null if [url] is not one of ours.
         *
         * The https link opens an app that is not yet running on its home screen, with
         * the album lost. This is the link Qobuz's own page uses on a phone.
         *
         * It is handed to startActivity, so it is strict: our host, our path and an id
         * of plain letters and digits, with no room for a query or a fragment.
         */
        fun appUri(url: String?): String? {
            val id = url?.removePrefix(OPEN)?.takeIf { it != url } ?: return null
            return if (id.isNotEmpty() && id.all { it.isLetterOrDigit() && it.code < 128 }) {
                "qobuzapp://album/$id"
            } else {
                null
            }
        }

        /** `href="/us-en/album/mezzanine-massive-attack/0724384559953"` */
        private val HREF =
            Regex("href=\"/([a-z]{2}-[a-z]{2})/album/([a-z0-9-]+)/([A-Za-z0-9]+)\"")

        private const val TTL_MS = 7L * 24 * 60 * 60 * 1000

        /** One request at a time, spaced out: it is somebody else's server. */
        private const val INTERVAL_MS = 1500L
    }
}
