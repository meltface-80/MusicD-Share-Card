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

    /** One row that names a record. [act] is the first word of who made it, to look it up by. */
    class Release(
        val artist: String, val album: String, val released: String, val type: String?, val art: String?,
        val act: String
    )

    /** Every release in [body], whoever made it. Throws when it cannot be read at all. */
    fun read(body: String): List<Release> {
        val rows = rowsOf(JSONObject(body))
        return (0 until rows.length()).mapNotNull { rows.optJSONObject(it)?.let(::releaseIn) }
    }

    /** Null for a row that names no record. */
    private fun releaseIn(row: JSONObject): Release? {
        val artist = named(row, "artist_credit_name", "artist_name") ?: return null
        val album = named(row, "release_name", "title") ?: return null
        return Release(
            artist, album, row.strOrNull("release_date").orEmpty(),
            row.strOrNull("release_group_primary_type"), coverArtUrl(row), Normalize.firstWord(artist)
        )
    }

    /**
     * The albums among [releases] by one of the [seeds], one per act.
     *
     * Acts already played lead, but only [NewMusic.MAX_SAME_ACT] of them; the rest
     * of theirs go behind the similar acts so the screen is not all one library.
     * [refused] counts what was left out for not being an album.
     */
    fun by(
        seeds: List<NewMusic.Seed>,
        releases: List<Release>,
        refused: MutableMap<String, Int>? = null
    ): List<NewMusic.Pick> {
        val wanted = seeds.filter { it.artist.isNotBlank() }.groupBy { Normalize.firstWord(it.artist) }
        val played = ArrayList<NewMusic.Pick>()
        val like = ArrayList<NewMusic.Pick>()
        val seen = HashSet<String>()
        for (release in releases) {
            val seed = wanted[release.act]?.firstOrNull { Normalize.namesOverlap(it.artist, release.artist) }
            val pick = seed?.let { pickFrom(release, it, refused) } ?: continue
            if (!seen.add(Normalize.act(pick.artist))) continue
            if (pick.heard) played += pick else like += pick
        }
        return played.take(NewMusic.MAX_SAME_ACT) + like + played.drop(NewMusic.MAX_SAME_ACT)
    }

    /** Null when it is not an album. */
    private fun pickFrom(release: Release, seed: NewMusic.Seed, refused: MutableMap<String, Int>?): NewMusic.Pick? {
        // Before the one-per-act rule, or an act's single would use up the place of
        // the album they released in the same week. A live record or a soundtrack has
        // "Album" here and says the rest in a secondary type, so those are kept.
        if (!AlbumsOnly.accepts(release.type, refused)) return null
        return NewMusic.Pick(
            artist = release.artist,
            album = release.album,
            released = release.released,
            art = release.art,
            why = if (seed.played) "Because you played ${seed.because}"
            else "Similar to ${seed.because}",
            heard = seed.played
        )
    }

    private fun named(row: JSONObject, vararg fields: String): String? =
        fields.firstNotNullOfOrNull { row.strOrNull(it) }?.takeIf { it.isNotBlank() }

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
