package com.musicd.sharecard.spotify

import com.musicd.sharecard.bool
import com.musicd.sharecard.library.Normalize
import com.musicd.sharecard.library.SoundQuality
import com.musicd.sharecard.str
import org.json.JSONObject

/** The songs that come after this one. [queued] when they come out of Spotify's own queue. */
internal data class Next(val songs: List<String>, val queued: Boolean)

/** Whether the song this phone has [heard] is the one Spotify [told]. It is when none was heard. */
internal fun isSameSong(heard: String, told: String): Boolean =
    heard.isBlank() || Normalize.text(SoundQuality.strip(heard)) == Normalize.text(told)

/** What Spotify says it is playing, at one moment. */
internal data class NowOn(
    val song: Song,
    val title: String,
    /** What was pressed play on: an album, a playlist, or nothing for a list this app gave it. */
    val from: String,
    /** The record the song is on, which is not always what is being played. */
    val album: String,
    val playing: Boolean,
    val shuffled: Boolean,
    val atMs: Long,
    val lengthMs: Long,
    val readAt: Long,
    /** What plays starts over when it is through. */
    val repeats: Boolean = false
) {

    /**
     * The songs that follow without being asked for again, or null when nobody can say.
     *
     * The [playing] album answers for itself, and what this app lined up is only for a song that
     * is not on it. On its last song the album does not know what was queued behind it; that is
     * believed when it was done during this song, and not when the album was played before.
     */
    fun followedBy(playing: List<Song>, linedUp: LinedUp): Next? {
        val lined = if (isOneList) linedUp.songs.indexOfFirst(song.uris::contains) else -1
        val behind = if (lined >= 0) Next(linedUp.songs.drop(lined + 1), linedUp.queued) else null
        val at = playing.indexOfFirst { it.uris.any(song.uris::contains) || isSamePlace(it) }
        if (at < 0) return behind
        val rest = playing.drop(at + 1).map { it.uri }
        val queuedJustNow = behind != null && behind.queued && readAt - linedUp.at < lengthMs
        return if (rest.isEmpty() && queuedJustNow) behind else Next(rest, queued = false)
    }

    /** An album, or a list this app gave it. A playlist may hold a song of either. */
    private val isOneList: Boolean get() = from.isEmpty() || from.startsWith(SpotifyAlbums.ALBUM)

    private fun isSamePlace(other: Song): Boolean =
        album == from && other.disc == song.disc && other.number == song.number

    companion object {
        /** Null for anything that is not a song: an advertisement, a podcast, or nothing at all. */
        fun of(json: JSONObject?, readAt: Long): NowOn? {
            val item = json?.optJSONObject("item") ?: return null
            val song = Song.of(item) ?: return null
            if (!song.uri.startsWith("spotify:track:")) return null
            return NowOn(
                song, item.str("name"),
                from = json.optJSONObject("context")?.str("uri").orEmpty(),
                album = item.optJSONObject("album")?.str("uri").orEmpty(),
                playing = json.bool("is_playing"),
                shuffled = json.bool("shuffle_state") || json.bool("smart_shuffle"),
                atMs = json.optLong("progress_ms"), lengthMs = item.optLong("duration_ms"), readAt = readAt,
                repeats = json.str("repeat_state") == "context"
            )
        }
    }
}
