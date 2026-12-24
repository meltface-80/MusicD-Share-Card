package com.musicd.sharecard.discover

import com.musicd.sharecard.library.Normalize
import com.musicd.sharecard.strOrNull
import org.json.JSONArray
import org.json.JSONObject

/**
 * Reads ListenBrainz's fresh-releases window: every release in a range of dates.
 *
 * Lenient on purpose. The rows and the names are each looked for under more than
 * one key, and a row that lacks something costs that row and not the screen.
 */
internal object FreshReleases {

    /** The Cover Art Archive, where a MusicBrainz release's sleeve lives. */
    private const val COVER_ART = "https://archive.org/download"

    /** What may go into a cover's path: no slash or dot that could walk out of it. */
    private val PATH_SAFE = Regex("[A-Za-z0-9-]{1,64}")

    /**
     * The albums in [body] by one of the [seeds], one per act.
     *
     * Acts already played lead, but only [NewMusic.MAX_SAME_ACT] of them; the rest
     * of theirs go behind the similar acts so the screen is not all one library.
     * [refused] counts what was left out for not being an album.
     */
    fun parse(
        body: String,
        seeds: List<NewMusic.Seed>,
        refused: MutableMap<String, Int>? = null
    ): List<NewMusic.Pick> {
        val wanted = seeds.filter { it.artist.isNotBlank() }
        val played = ArrayList<NewMusic.Pick>()
        val like = ArrayList<NewMusic.Pick>()
        val seen = HashSet<String>()
        val rows = rowsOf(JSONObject(body))
        for (i in 0 until rows.length()) {
            val row = rows.optJSONObject(i) ?: continue
            val artist = row.strOrNull("artist_credit_name") ?: row.strOrNull("artist_name") ?: continue
            val album = row.strOrNull("release_name") ?: row.strOrNull("title") ?: continue
            if (artist.isBlank() || album.isBlank()) continue
            val seed = wanted.firstOrNull { Normalize.namesOverlap(it.artist, artist) } ?: continue
            // Before the one-per-act rule, or an act's single would use up the place
            // of the album they released in the same week. A live record or a
            // soundtrack has "Album" here and says the rest in a secondary type, so
            // those are kept.
            if (!AlbumsOnly.accepts(row.strOrNull("release_group_primary_type"), refused)) continue
            if (!seen.add(Normalize.text(artist))) continue
            val pick = NewMusic.Pick(
                artist = artist,
                album = album,
                released = row.strOrNull("release_date").orEmpty(),
                art = coverArtUrl(row),
                why = if (seed.played) "Because you played ${seed.because}"
                else "Similar to ${seed.because}",
                heard = seed.played
            )
            if (seed.played) played += pick else like += pick
        }
        return played.take(NewMusic.MAX_SAME_ACT) + like + played.drop(NewMusic.MAX_SAME_ACT)
    }

    private fun rowsOf(root: JSONObject): JSONArray =
        root.optJSONObject("payload")?.optJSONArray("releases")
            ?: root.optJSONArray("releases")
            ?: JSONArray()

    /**
     * The sleeve's address, or null where there is none. It takes both ids: the
     * image's own and the release's, because one alone builds an address that 404s.
     */
    fun coverArtUrl(row: JSONObject): String? {
        val mbid = row.strOrNull("caa_release_mbid") ?: return null
        val id = row.opt("caa_id")?.toString()?.takeIf { it.isNotBlank() && it != "null" }
            ?: return null
        if (!PATH_SAFE.matches(mbid) || !PATH_SAFE.matches(id)) return null
        return "$COVER_ART/mbid-$mbid/mbid-$mbid-${id}_thumb500.jpg"
    }
}
