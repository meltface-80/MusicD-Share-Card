package com.musicd.sharecard.discover

import com.musicd.sharecard.library.AttemptLog
import com.musicd.sharecard.meta.TtlCache
import okhttp3.OkHttpClient

/**
 * What the press has been reviewing, as records rather than as articles.
 *
 * All this takes out of a feed is an artist, an album and a link to the review. The
 * headline is used to identify the record and is then dropped, and the text of an
 * item is never read at all: the writing belongs to its publisher, and the safest
 * way not to republish it is not to hold it.
 *
 * Only feeds whose headlines follow a fixed [Companion.Shape] are used. Elsewhere
 * a headline is prose, and guessing a record out of it would put the wrong sleeve
 * under somebody's review. The shapes are documented, not seen on the wire.
 */
class Editorial(
    http: OkHttpClient,
    userAgent: String,
    /** For the tests, which open no socket. */
    fetchText: (String) -> String? = { null }
) {

    /** One record somebody has just reviewed, and where to read it. */
    data class Reviewed(
        val artist: String,
        val album: String,
        val art: String?,
        val source: String,
        val url: String
    )

    private val notes = AttemptLog(MAX_NOTES, TAG)
    private val fetch = NotedFetch(http, userAgent, fetchText, notes::note)

    /** In memory only: this is a window of recent reviews and must stay fresh. */
    private val cache = TtlCache<String, List<Reviewed>>(TTL_MS, 2)

    fun recent(): List<Reviewed> = cache.get("all") { read() }

    /** Makes the next look a fresh one, for Refresh. */
    fun forget() = cache.clear()

    /** The last few feed reads, for /api/debug. */
    fun attempts(): List<String> = notes.all()

    private fun read(): List<Reviewed> {
        val out = ArrayList<Reviewed>()
        for (feed in FEEDS) {
            val xml = fetch.text(feed.url)
            if (xml == null) {
                notes.note("${feed.name}: no answer")
                continue
            }
            val rows = runCatching { parse(xml, feed) }
                .onFailure { notes.note("${feed.name}: unreadable (${it.javaClass.simpleName})") }
                .getOrDefault(emptyList())
            notes.note("${feed.name} -> ${rows.size} record(s)")
            out += rows
        }
        return out
    }

    companion object {
        private const val TAG = "Editorial"
        private const val MAX_NOTES = 8

        /** How long a read of the feeds stays true. They publish hourly at most. */
        const val TTL_MS = 60L * 60_000L

        /** How a publisher writes a review's headline: declared, never guessed. */
        enum class Shape {
            /** "Artist: Album", Pitchfork's. */
            COLON,

            /** "Artist - 'Album' review: something", NME's. */
            QUOTED
        }

        /**
         * One album-review feed. A link without [mustContain] is not a review:
         * publishers put news items and lists in these feeds too.
         */
        data class Feed(val name: String, val url: String, val shape: Shape, val mustContain: String)

        val FEEDS = listOf(
            Feed(
                "Pitchfork", "https://pitchfork.com/feed/feed-album-reviews/rss",
                Shape.COLON, "/reviews/albums/"
            ),
            Feed(
                "NME", "https://www.nme.com/reviews/album/feed",
                Shape.QUOTED, "/reviews/"
            )
        )

        /** The records in one feed. An item that names none is skipped. */
        internal fun parse(xml: String, feed: Feed): List<Reviewed> {
            val out = ArrayList<Reviewed>()
            for (block in ITEM.findAll(xml)) {
                val item = block.value
                val link = tag(item, LINK)?.substringBefore('?')?.substringBefore('#') ?: continue
                if (!link.contains(feed.mustContain)) continue
                val title = tag(item, TITLE) ?: continue
                val (artist, album) = split(title, feed.shape) ?: continue
                out += Reviewed(artist, album, imageIn(item), feed.name, link)
            }
            return out
        }

        /** The artist and the album in a headline, or null when it names no record. */
        internal fun split(title: String, shape: Shape): Pair<String, String>? {
            val clean = title.trim()
            if (clean.isEmpty()) return null
            return when (shape) {
                Shape.COLON -> splitAtColon(clean)
                Shape.QUOTED -> splitAtQuote(clean)
            }
        }

        /** At the first colon: an album often has one of its own, an artist hardly ever. */
        private fun splitAtColon(title: String): Pair<String, String>? {
            val at = title.indexOf(':')
            if (at <= 0 || at >= title.length - 1) return null
            val artist = title.substring(0, at).trim()
            val album = title.substring(at + 1).trim()
            return if (artist.isEmpty() || album.isEmpty()) null else artist to album
        }

        /** The album is what is quoted; the artist is what precedes the dash before it. */
        private fun splitAtQuote(title: String): Pair<String, String>? {
            val quoted = QUOTED.find(title) ?: return null
            val album = quoted.groupValues.drop(1).firstOrNull { it.isNotBlank() }?.trim() ?: return null
            val before = title.substring(0, quoted.range.first)
            val artist = before.trimEnd().trimEnd('-', '–', '—').trim()
            return if (artist.isEmpty() || album.isEmpty()) null else artist to album
        }

        /** The item's picture, from any of the places feeds put one. https only. */
        internal fun imageIn(item: String): String? {
            for (pattern in IMAGE_ATTRS) {
                val url = pattern.find(item)?.groupValues?.get(1)?.trim()
                if (!url.isNullOrEmpty() && url.startsWith("https://")) return url
            }
            return null
        }

        private fun tag(item: String, pattern: Regex): String? =
            pattern.find(item)?.groupValues?.get(1)
                ?.let { CDATA.find(it)?.groupValues?.get(1) ?: it }
                ?.replace(TAGS, "")
                ?.replace("&amp;", "&")
                ?.replace("&#8216;", "'")
                ?.replace("&#8217;", "'")
                ?.replace("&#039;", "'")
                ?.replace("&#39;", "'")
                ?.replace("&quot;", "\"")
                ?.replace("&lt;", "<")
                ?.replace("&gt;", ">")
                ?.trim()
                ?.takeIf { it.isNotEmpty() }

        // Every literal brace and bracket is escaped: Android's regex engine refuses
        // one this JVM accepts, and here that would stop the class from loading.
        private val ITEM = Regex("<item[\\s>][\\s\\S]*?</item>", RegexOption.IGNORE_CASE)
        private val LINK = Regex("<link[^>]*>([\\s\\S]*?)</link>", RegexOption.IGNORE_CASE)
        private val TITLE = Regex("<title[^>]*>([\\s\\S]*?)</title>", RegexOption.IGNORE_CASE)
        private val CDATA = Regex("<!\\[CDATA\\[([\\s\\S]*?)\\]\\]>")
        private val TAGS = Regex("<[^>]+>")

        /** Straight and curly quotes both, because publishers use both. */
        private val QUOTED = Regex("[‘'\"]([^’'\"]{1,120})[’'\"]")

        private val IMAGE_ATTRS = listOf(
            Regex("<media:content[^>]*url=\"([^\"]+)\"", RegexOption.IGNORE_CASE),
            Regex("<media:thumbnail[^>]*url=\"([^\"]+)\"", RegexOption.IGNORE_CASE),
            Regex("<enclosure[^>]*url=\"([^\"]+)\"[^>]*type=\"image", RegexOption.IGNORE_CASE)
        )
    }
}
