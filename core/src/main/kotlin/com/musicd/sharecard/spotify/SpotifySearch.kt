package com.musicd.sharecard.spotify

import com.musicd.sharecard.library.Normalize
import com.musicd.sharecard.meta.urlEncode
import com.musicd.sharecard.str
import org.json.JSONObject

/** The albums Spotify has, whoever has saved them. */
internal class SpotifySearch(
    private val api: SpotifyApi,
    private val clock: () -> Long = System::currentTimeMillis
) {

    /** The albums with what each is where it is no album, and whether there are more after them. */
    class Found(val albums: List<Pair<Kept, String>>, val isMore: Boolean)

    private class Asked(val found: Found, val at: Long)

    /** Somebody who takes a letter back, or comes back from a record, asks for the same again. */
    private val known = object : LinkedHashMap<Pair<String, Int>, Asked>() {
        override fun removeEldestEntry(eldest: Map.Entry<Pair<String, Int>, Asked>) = size > KEPT
    }

    /** The [MANY] that go with what was [typed], from place [from] on. */
    fun albums(typed: String, from: Int): Found {
        val words = typed.trim().replace(SPACES, " ")
        if (Normalize.text(words).length < SHORTEST) return Found(emptyList(), isMore = false)
        val asked = words.lowercase() to from
        synchronized(known) { known[asked] }?.takeIf { clock() - it.at < KEPT_MS }?.let { return it.found }
        val question = "/search?type=album&limit=$MANY&offset=$from&q=${urlEncode(words)}"
        val answer = api.get(question)?.optJSONObject("albums")
        val rows = objects(answer?.optJSONArray("items"))
        val albums = rows.map { Kept.album(it) to kindOf(it) }
            .filter { (album, _) -> album.uri.isNotEmpty() && album.name.isNotEmpty() }
        val next = from + MANY
        val found = Found(albums, isMore = rows.isNotEmpty() && next < minOf(answer?.optInt("total") ?: 0, FURTHEST))
        synchronized(known) { known[asked] = Asked(found, clock()) }
        return found
    }

    /** Spotify has one word for a single and an EP, and tells them apart by how many songs there are. */
    private fun kindOf(album: JSONObject) = when {
        album.str("album_type") != "single" -> ""
        album.optInt("total_tracks") > ON_A_SINGLE -> "EP"
        else -> "Single"
    }

    companion object {
        /** As many as Spotify gives an app of one's own at a time. */
        const val MANY = 10

        /** Spotify tells of no more than the first thousand. */
        private const val FURTHEST = 1000

        /** One letter finds anything. */
        private const val SHORTEST = 2
        private const val ON_A_SINGLE = 3
        private const val KEPT = 40
        private const val KEPT_MS = 60 * 60 * 1000L
        private val SPACES = Regex("\\s+")
    }
}
