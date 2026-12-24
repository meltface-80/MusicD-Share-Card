package com.musicd.sharecard.lms

import com.musicd.sharecard.source.PlayState
import com.musicd.sharecard.str
import org.json.JSONObject

/**
 * Turns a `status` answer into what a card needs. Pure functions over JSON, so a
 * test can hand them a response without a server.
 */
object LmsStatus {

    /** What one player is playing, already flattened. */
    data class Now(
        val title: String = "",
        val artist: String = "",
        val album: String = "",
        val artUrl: String = "",
        val state: PlayState = PlayState.UNKNOWN,
        val isStream: Boolean = false
    ) {
        val isEmpty: Boolean get() = title.isEmpty() && artist.isEmpty() && album.isEmpty()
    }

    /**
     * The transport, which Lyrion spells in words. A word nobody has seen is
     * UNKNOWN rather than STOPPED, so it cannot hide a room that is playing.
     */
    internal fun stateOf(mode: String): PlayState = when (mode.lowercase()) {
        "play" -> PlayState.PLAYING
        "pause" -> PlayState.PAUSED
        "stop" -> PlayState.STOPPED
        else -> PlayState.UNKNOWN
    }

    /**
     * The track, wherever this server put it.
     *
     * For a radio stream `playlist_loop` holds what was queued (the station) and
     * `remoteMeta` what is playing (the song), so remoteMeta wins every field it
     * has. The other way round heads the card with the station's name.
     */
    internal fun trackOf(result: JSONObject): JSONObject {
        val loop = result.optJSONArray("playlist_loop")?.optJSONObject(0)
        val remote = result.optJSONObject("remoteMeta")
        if (loop == null) return remote ?: JSONObject()
        if (remote == null) return loop
        val merged = JSONObject()
        for (key in loop.keys()) merged.put(key, loop.get(key))
        for (key in remote.keys()) {
            // An empty field must not erase the station's own artwork.
            if (remote.str(key).isNotEmpty() || !merged.has(key)) merged.put(key, remote.get(key))
        }
        return merged
    }

    /** The first of these fields that says something: the names vary by plugin. */
    private fun firstOf(track: JSONObject, vararg keys: String): String {
        for (key in keys) {
            val value = track.str(key).trim()
            if (value.isNotEmpty()) return value
        }
        return ""
    }

    /**
     * Where the cover lives, as an absolute URL.
     *
     * `artwork_url` comes first and may be absolute or a path on the server.
     * Anything local is addressed by an id under `/music/<id>/cover.jpg`.
     */
    internal fun artUrl(base: String, track: JSONObject): String {
        val declared = track.str("artwork_url").trim()
        if (declared.isNotEmpty()) {
            if (declared.startsWith("http://") || declared.startsWith("https://")) return declared
            return base.trimEnd('/') + "/" + declared.removePrefix("/")
        }
        // The first usable id, not the first present one: an unusable coverid
        // must not stop the search before artwork_track_id is looked at.
        for (key in COVER_KEYS) {
            val id = track.str(key).trim()
            if (usableCoverId(id)) return base.trimEnd('/') + "/music/" + id + "/cover.jpg"
        }
        return ""
    }

    /**
     * An id that may be pasted into `/music/<id>/cover.jpg`. It is an opaque
     * token, often hex. A negative one, which is how Lyrion numbers anything
     * remote, has no cover there, and a slash or dot must not reach the path.
     */
    internal fun usableCoverId(id: String): Boolean =
        id.isNotEmpty() && id.length <= MAX_ID &&
            id.all { it in '0'..'9' || it in 'a'..'z' || it in 'A'..'Z' }

    /** Where a cover id hides, best first. */
    private val COVER_KEYS = listOf("coverid", "artwork_track_id", "id")

    /** Longer than any id Lyrion writes. */
    private const val MAX_ID = 64

    /** A whole `status` result, flattened. */
    fun read(result: JSONObject?, base: String): Now {
        if (result == null) return Now()
        val track = trackOf(result)
        return Now(
            title = firstOf(track, "title", "track", "name"),
            artist = firstOf(track, "artist", "trackartist", "albumartist", "artist_name"),
            album = firstOf(track, "album", "album_name"),
            artUrl = artUrl(base, track),
            state = stateOf(result.str("mode")),
            isStream = LmsClient.truthy(track.opt("remote"))
        )
    }
}
