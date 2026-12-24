package com.musicd.sharecard.meta

import com.musicd.sharecard.str
import org.json.JSONArray
import org.json.JSONObject

/**
 * Reads the two lists Pitchfork publishes: its page of recent reviews, which carries
 * the scores, and its RSS feed, which carries only titles and links.
 */
internal object PitchforkListings {

    /** One listed review. Out of the feed it has no artist and no score. */
    data class Listed(
        val url: String,
        val album: String,
        val artist: String? = null,
        val score: Double? = null,
        val isBestNewMusic: Boolean = false
    )

    /**
     * The page of recent reviews, and [why] it is empty when it is.
     *
     * The reason is kept with the answer because the answer is cached for an hour and
     * shared by every album: each lookup can then say why it found nothing, not only
     * the one that made the request.
     */
    data class Index(val reviews: List<Listed>, val why: String = "")

    /** [html] is null when the page could not be fetched. */
    fun readIndex(html: String?, host: String): Index {
        if (html == null) return unusable("the reviews index could not be fetched at all")
        val state = extractPreloadedState(html)
            ?: return unusable("the reviews index has no preloaded state in it")
        val json = runCatching { JSONObject(state) }.getOrElse {
            return unusable("the reviews index would not parse: ${it.message}")
        }
        val reviews = collectReviews(json, host)
        return if (reviews.isEmpty()) unusable("the reviews index parsed but held no reviews")
        else Index(reviews)
    }

    private fun unusable(why: String) = Index(emptyList(), why)

    /**
     * The object in `window.__PRELOADED_STATE__ = {…}`, found by matching braces.
     *
     * No regex can balance braces over a couple of megabytes. Strings are followed
     * too, so that a brace in a review's own text does not end the search early.
     */
    fun extractPreloadedState(html: String): String? {
        val marker = html.indexOf("__PRELOADED_STATE__")
        if (marker == -1) return null
        val start = html.indexOf('{', marker)
        if (start == -1) return null
        var depth = 0
        var inString = false
        var escaped = false
        for (i in start until html.length) {
            val c = html[i]
            when {
                inString -> when {
                    escaped -> escaped = false
                    c == '\\' -> escaped = true
                    c == '"' -> inString = false
                }
                c == '"' -> inString = true
                c == '{' -> depth++
                c == '}' -> if (--depth == 0) return html.substring(start, i + 1)
            }
        }
        return null
    }

    /**
     * Every review anywhere in [state]. They are recognised by their shape and not by
     * a path, so that Pitchfork rearranging its page does not empty the list.
     */
    fun collectReviews(state: JSONObject, host: String): List<Listed> {
        val out = LinkedHashMap<String, Listed>()
        val stack = ArrayDeque<Any>()
        stack.addLast(state)
        var visited = 0
        while (stack.isNotEmpty() && visited++ < MAX_NODES) {
            when (val node = stack.removeLast()) {
                is JSONArray ->
                    for (i in 0 until node.length()) node.opt(i)?.let { pushNode(stack, it) }
                is JSONObject -> {
                    reviewIn(node, host)?.let { out.putIfAbsent(it.url, it) }
                    for (key in node.keys()) node.opt(key)?.let { pushNode(stack, it) }
                }
            }
        }
        return out.values.toList()
    }

    private fun pushNode(stack: ArrayDeque<Any>, value: Any) {
        if (value is JSONObject || value is JSONArray) stack.addLast(value)
    }

    private fun reviewIn(node: JSONObject, host: String): Listed? {
        val rating = node.optJSONObject("ratingValue") ?: return null
        val url = node.str("url")
        if (node.str("contentType") != "review" || url.isEmpty()) return null
        return Listed(
            url = withoutQuery(if (url.startsWith("http")) url else host + url),
            album = albumIn(node),
            artist = node.optJSONObject("subHed")?.str("name")?.trim()?.takeIf { it.isNotEmpty() },
            score = rating.str("score").toDoubleOrNull()?.takeIf { it in 0.0..10.0 },
            isBestNewMusic = rating.optBoolean("isBestNewMusic") ||
                rating.optBoolean("isBestNewReissue")
        )
    }

    /** The heading is HTML; its plain source is used when nothing is left of that. */
    private fun albumIn(node: JSONObject): String =
        stripTags(node.str("dangerousHed")).trim().ifEmpty {
            node.optJSONObject("source")?.str("hed")?.replace("*", "")?.trim().orEmpty()
        }

    /** The album reviews in the RSS feed. */
    fun readFeed(xml: String): List<Listed> {
        val out = ArrayList<Listed>()
        for (block in ITEM.findAll(xml)) {
            val item = block.value
            val link = LINK.find(item)?.groupValues?.get(1)?.let(::unCdata)?.trim() ?: continue
            if (!link.contains("/reviews/albums/")) continue
            val album = TITLE.find(item)?.groupValues?.get(1)?.let(::unCdata)
                ?.let(::stripTags)?.trim().orEmpty()
            if (album.isEmpty()) continue
            out += Listed(withoutQuery(link), album)
        }
        return out
    }

    private fun withoutQuery(url: String): String = url.substringBefore('?').substringBefore('#')

    private fun unCdata(s: String): String = CDATA.find(s)?.groupValues?.get(1) ?: s

    private fun stripTags(s: String): String = s.replace(TAGS, "")
        .replace("&amp;", "&").replace("&#39;", "'").replace("&quot;", "\"")
        .replace("&lt;", "<").replace("&gt;", ">")

    /** Where to stop walking somebody else's JSON. */
    private const val MAX_NODES = 60_000

    private val ITEM = Regex("<item\\b[\\s\\S]*?</item>", RegexOption.IGNORE_CASE)
    private val LINK = Regex("<link>([\\s\\S]*?)</link>", RegexOption.IGNORE_CASE)
    private val TITLE = Regex("<title>([\\s\\S]*?)</title>", RegexOption.IGNORE_CASE)
    private val CDATA = Regex("<!\\[CDATA\\[([\\s\\S]*?)\\]\\]>")
    private val TAGS = Regex("<[^>]+>")
}
