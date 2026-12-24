package com.musicd.sharecard.discover

import com.musicd.sharecard.library.Normalize
import com.musicd.sharecard.meta.CacheStore
import com.musicd.sharecard.meta.RateGate
import com.musicd.sharecard.meta.TtlCache
import java.net.URLEncoder

/** One record's name, folded, so two spellings of it are one record. */
internal fun recordKey(artist: String, album: String): String =
    listOf(artist, album).joinToString("|") { name ->
        // "÷" and "×" are both albums, and neither has a letter to fold.
        Normalize.text(name).ifEmpty { name.trim().lowercase() }
    }

/**
 * The cover of each record, found by the record's own name in Deezer's search.
 *
 * The picture beside a review is whatever the publisher put there, often a press
 * photo, so it is kept only for a record Deezer does not carry.
 */
internal class Sleeves(
    store: CacheStore,
    private val fetch: (String) -> String?,
    private val note: (String) -> Unit
) {

    /**
     * Written to disk, because a record's cover does not change. The empty string
     * means Deezer was asked and has none, so that is not asked again either.
     */
    private val shelf = TtlCache<String, String>(
        TTL_MS, 256,
        TtlCache.Persist(store, "sleeve", { it }, { it })
    )

    private val gate = RateGate(INTERVAL_MS)

    /** [picks], with the record's own cover wherever one was found. */
    fun on(picks: List<NewMusic.Pick>): List<NewMusic.Pick> {
        var found = 0
        val out = picks.map { pick ->
            val cover = coverOf(pick.artist, pick.album)
            if (cover != null) found++
            if (cover == null) pick else pick.copy(art = cover)
        }
        note("sleeves -> $found of ${picks.size} resolved from the record")
        return out
    }

    private fun coverOf(artist: String, album: String): String? {
        if (artist.isBlank() || album.isBlank()) return null
        val found = shelf.get(recordKey(artist, album)) { search(artist, album) }
        return found.takeIf { it.isNotEmpty() }
    }

    private fun search(artist: String, album: String): String {
        // The plain names, not a quoted field search: that finds nothing when the
        // spelling is one word out. The rows are what get checked strictly.
        val query = Normalize.primaryArtist(artist) + " " + Normalize.stripEdition(album)
        val url = "${DeezerAlbums.HOST}/search/album?limit=$ROWS&q=" + URLEncoder.encode(query, "UTF-8")
        val body = gate.run { fetch(url) }
        if (body == null) {
            note("sleeve($artist - $album) -> no answer")
            return ""
        }
        return runCatching { DeezerAlbums.pickSleeve(body, artist, album) }
            .onFailure { note("sleeve($artist - $album) -> unreadable (${it.javaClass.simpleName})") }
            .getOrDefault("")
    }

    private companion object {
        const val TTL_MS = 7L * 24 * 60 * 60_000L

        /** Deezer asks for a pause between calls. */
        const val INTERVAL_MS = 250L

        /** How many search rows to look through before giving up. */
        const val ROWS = 8
    }
}
